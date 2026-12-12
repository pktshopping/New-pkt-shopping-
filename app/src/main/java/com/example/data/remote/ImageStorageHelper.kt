package com.example.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

object ImageStorageHelper {
    private const val TAG = "ImageStorageHelper"
    private const val MAX_STORAGE_DIM = 900
    private const val MAX_INLINE_DIM = 360
    private const val MAX_BASE64_LENGTH = 230_000

    /**
     * Uploads a picked/captured product image to Firebase Storage when a Storage bucket is active,
     * and gracefully falls back to a compact JPEG data URI if Storage has not been enabled yet
     * in the Firebase Console.
     */
    suspend fun uploadProductImage(
        context: Context,
        imageUri: Uri,
        productId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val storageBytes = compressUriToJpeg(context, imageUri, MAX_STORAGE_DIM, quality = 80)
                ?: return@withContext Result.failure(IllegalArgumentException("Unable to read selected image"))

            val hasBucket = runCatching {
                !FirebaseApp.getInstance().options.storageBucket.isNullOrBlank()
            }.getOrDefault(false)

            if (hasBucket) {
                try {
                    val ref = FirebaseStorage.getInstance().reference
                        .child("products/${productId}_${System.currentTimeMillis()}.jpg")
                    ref.putBytes(storageBytes).await()
                    val downloadUrl = ref.downloadUrl.await().toString()
                    return@withContext Result.success(downloadUrl)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Firebase Storage upload unavailable, using compact inline image fallback: ${e.message}")
                }
            }

            // Compact inline JPEG fallback so product photos still work seamlessly in Firestore
            val inlineBytes = compressUriToJpeg(context, imageUri, MAX_INLINE_DIM, quality = 60)
                ?: storageBytes
            val base64 = Base64.encodeToString(inlineBytes, Base64.NO_WRAP)
            val dataUri = "data:image/jpeg;base64,$base64"
            if (dataUri.length > MAX_BASE64_LENGTH) {
                val smallerBytes = compressUriToJpeg(context, imageUri, 260, quality = 48) ?: inlineBytes
                val smallerUri = "data:image/jpeg;base64,${Base64.encodeToString(smallerBytes, Base64.NO_WRAP)}"
                if (smallerUri.length > MAX_BASE64_LENGTH) {
                    return@withContext Result.failure(IllegalStateException("Image is too large even after compression"))
                }
                return@withContext Result.success(smallerUri)
            }
            Result.success(dataUri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Image processing failed", e)
            Result.failure(e)
        }
    }

    fun decodeDataUriBytes(imageUrl: String): ByteArray? {
        if (!imageUrl.startsWith("data:image")) return null
        val commaIndex = imageUrl.indexOf(',')
        if (commaIndex == -1) return null
        return runCatching {
            Base64.decode(imageUrl.substring(commaIndex + 1), Base64.DEFAULT)
        }.getOrNull()
    }

    private fun compressUriToJpeg(
        context: Context,
        uri: Uri,
        maxDimension: Int,
        quality: Int
    ): ByteArray? {
        val original = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: return null

        val width = original.width
        val height = original.height
        val scale = if (width > maxDimension || height > maxDimension) {
            minOf(maxDimension.toFloat() / width, maxDimension.toFloat() / height)
        } else 1f

        val targetBitmap = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                original,
                (width * scale).toInt().coerceAtLeast(1),
                (height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            original
        }

        val out = ByteArrayOutputStream()
        targetBitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (targetBitmap !== original) {
            targetBitmap.recycle()
        }
        original.recycle()
        return out.toByteArray()
    }
}
