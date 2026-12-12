package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.AdminSettings
import com.example.data.model.CartItem
import com.example.data.model.Order
import com.example.data.model.OrderItem
import com.example.data.model.OrderStatus
import com.example.data.model.PattukkottaiConstants
import com.example.data.model.Product
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlin.random.Random

class PktRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        createConfiguredFirestore(context.applicationContext)
    )

    companion object {
        fun createConfiguredFirestore(context: Context): FirebaseFirestore {
            val dbId = context.getString(R.string.firestore_database_id)
            val firestore = FirebaseFirestore.getInstance(dbId)
            runCatching {
                firestore.firestoreSettings = firestoreSettings {
                    setLocalCacheSettings(PersistentCacheSettings.newBuilder().build())
                }
            }
            return firestore
        }
    }

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google to continue.")
    }

    fun isCurrentUserBootstrapAdmin(): Boolean {
        val user = auth.currentUser ?: return false
        return user.isEmailVerified &&
            user.email.equals(PattukkottaiConstants.BOOTSTRAP_ADMIN_EMAIL, ignoreCase = true)
    }

    suspend fun checkAdminEligibility(): Boolean {
        val user = auth.currentUser ?: return false
        if (isCurrentUserBootstrapAdmin()) return true
        return try {
            val snap = db.collection("admins").document(user.uid).get().await()
            snap.exists()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    fun observeProducts(): Flow<List<Product>> = flow {
        val uid = requireUserId()
        val path = "products"
        emitAll(
            db.collection("products")
                .whereEqualTo("storeId", PattukkottaiConstants.STORE_ID)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Product::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeMyOrders(userId: String): Flow<List<Order>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "orders"
        emitAll(
            db.collection("orders")
                .whereEqualTo("userId", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Order::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAllOrdersForAdmin(): Flow<List<Order>> = flow {
        val uid = requireUserId()
        val path = "orders"
        emitAll(
            db.collection("orders")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Order::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun placeOrder(
        customerName: String,
        mobileNumber: String,
        streetAddress: String,
        area: String,
        pincode: String,
        landmark: String,
        cartItems: List<CartItem>
    ): Result<Order> {
        var docPath = "orders"
        return try {
            val uid = requireUserId()
            val cleanName = customerName.trim()
            val cleanMobile = mobileNumber.trim()
            val cleanStreet = streetAddress.trim()
            val cleanArea = area.trim()
            val cleanPincode = pincode.trim()
            val cleanLandmark = landmark.trim()

            require(cleanName.length in 2..80) { "Enter a valid customer name (2–80 characters)." }
            require(cleanMobile.matches(Regex("^[0-9]{10}$"))) { "Enter a valid 10-digit mobile number." }
            require(cleanStreet.length in 5..200) { "Enter your full Pattukkottai street address." }
            require(cleanArea.length in 2..80) { "Select a valid Pattukkottai delivery area." }
            require(PattukkottaiConstants.isDeliverablePincode(cleanPincode)) {
                "Delivery is available only in Pattukkottai (pincodes 614601 & 614602)."
            }
            require(cleanLandmark.length <= 120) { "Landmark is too long." }
            require(cartItems.isNotEmpty() && cartItems.size <= 50) {
                "Cart must contain between 1 and 50 unique items."
            }

            val orderItems = cartItems.map { cartItem ->
                val unitPrice = cartItem.product.effectivePrice
                val lineTotal = unitPrice * cartItem.quantity
                OrderItem(
                    productId = cartItem.product.id,
                    nameEn = cartItem.product.nameEn,
                    nameTa = cartItem.product.nameTa,
                    unit = cartItem.product.unit,
                    unitPrice = unitPrice,
                    quantity = cartItem.quantity,
                    lineTotal = lineTotal
                )
            }
            val totalAmount = orderItems.sumOf { it.lineTotal }
            require(totalAmount > 0.0) { "Order total must be greater than ₹0." }

            val orderNumber = "PKT-${Random.nextInt(1000, 9999)}"
            val docRef = db.collection("orders").document()
            docPath = docRef.path

            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "orderNumber" to orderNumber,
                "customerName" to cleanName,
                "mobileNumber" to cleanMobile,
                "streetAddress" to cleanStreet,
                "area" to cleanArea,
                "pincode" to cleanPincode,
                "paymentMethod" to PattukkottaiConstants.PAYMENT_COD,
                "items" to orderItems.map { it.toMap() },
                "totalAmount" to totalAmount,
                "status" to OrderStatus.ORDER_PLACED.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cleanLandmark.isNotEmpty()) {
                payload["landmark"] = cleanLandmark
            }

            docRef.set(payload).await()

            Result.success(
                Order(
                    id = docRef.id,
                    userId = uid,
                    orderNumber = orderNumber,
                    customerName = cleanName,
                    mobileNumber = cleanMobile,
                    streetAddress = cleanStreet,
                    area = cleanArea,
                    pincode = cleanPincode,
                    landmark = cleanLandmark,
                    paymentMethod = PattukkottaiConstants.PAYMENT_COD,
                    items = orderItems,
                    totalAmount = totalAmount,
                    status = OrderStatus.ORDER_PLACED.name
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun cancelMyOrder(orderId: String): Result<Unit> {
        val docPath = "orders/$orderId"
        return try {
            requireUserId()
            require(orderId.isNotBlank()) { "Order ID is required." }
            db.collection("orders").document(orderId)
                .update(
                    mapOf(
                        "status" to OrderStatus.CANCELLED.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateOrderStatus(orderId: String, newStatus: OrderStatus): Result<Unit> {
        val docPath = "orders/$orderId"
        return try {
            requireUserId()
            require(orderId.isNotBlank()) { "Order ID is required." }
            db.collection("orders").document(orderId)
                .update(
                    mapOf(
                        "status" to newStatus.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveProduct(
        existingProductId: String?,
        nameEn: String,
        nameTa: String,
        category: String,
        unit: String,
        price: Double,
        offerPrice: Double,
        inStock: Boolean,
        imageUrl: String
    ): Result<String> {
        var docPath = "products"
        return try {
            val uid = requireUserId()
            val cleanEn = nameEn.trim()
            val cleanTa = nameTa.trim()
            val cleanCategory = category.trim()
            val cleanUnit = unit.trim()
            val cleanImageUrl = imageUrl.trim()

            require(cleanEn.length in 1..100) { "Product English name is required (1–100 chars)." }
            require(cleanTa.length <= 100) { "Tamil name must be 100 characters or fewer." }
            require(cleanCategory.length in 1..40) { "Category is required." }
            require(cleanUnit.length in 1..30) { "Quantity / weight unit is required." }
            require(price > 0.0 && price <= 1_000_000.0) { "Price must be greater than ₹0." }
            val resolvedOffer = if (offerPrice > 0.0) offerPrice else price
            require(resolvedOffer > 0.0 && resolvedOffer <= price) {
                "Offer price must be greater than ₹0 and at most ₹${price.toInt()}."
            }
            require(cleanImageUrl.length <= 250_000) { "Product image data exceeds maximum limit." }

            if (existingProductId.isNullOrBlank()) {
                val docRef = db.collection("products").document()
                docPath = docRef.path
                val payload = mutableMapOf<String, Any>(
                    "storeId" to PattukkottaiConstants.STORE_ID,
                    "nameEn" to cleanEn,
                    "nameTa" to cleanTa,
                    "category" to cleanCategory,
                    "unit" to cleanUnit,
                    "price" to price,
                    "offerPrice" to resolvedOffer,
                    "inStock" to inStock,
                    "createdBy" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (cleanImageUrl.isNotEmpty()) {
                    payload["imageUrl"] = cleanImageUrl
                }
                docRef.set(payload).await()
                Result.success(docRef.id)
            } else {
                val docRef = db.collection("products").document(existingProductId)
                docPath = docRef.path
                val updateMap = mutableMapOf<String, Any>(
                    "nameEn" to cleanEn,
                    "nameTa" to cleanTa,
                    "category" to cleanCategory,
                    "unit" to cleanUnit,
                    "price" to price,
                    "offerPrice" to resolvedOffer,
                    "inStock" to inStock,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (cleanImageUrl.isNotEmpty()) {
                    updateMap["imageUrl"] = cleanImageUrl
                }
                docRef.update(updateMap).await()
                Result.success(existingProductId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                if (existingProductId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE,
                docPath
            )
            Result.failure(e)
        }
    }

    suspend fun toggleProductStock(productId: String, inStock: Boolean): Result<Unit> {
        val docPath = "products/$productId"
        return try {
            requireUserId()
            require(productId.isNotBlank()) { "Product ID is required." }
            db.collection("products").document(productId)
                .update(
                    mapOf(
                        "inStock" to inStock,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteProduct(productId: String): Result<Unit> {
        val docPath = "products/$productId"
        return try {
            requireUserId()
            require(productId.isNotBlank()) { "Product ID is required." }
            db.collection("products").document(productId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun verifyAdminPin(enteredPin: String): Result<Boolean> {
        val docPath = "settings/admin"
        return try {
            val uid = requireUserId()
            if (!checkAdminEligibility()) {
                return Result.failure(
                    SecurityException("Sign in with an authorized Admin Google account (${PattukkottaiConstants.BOOTSTRAP_ADMIN_EMAIL}) to access Admin Panel.")
                )
            }
            val cleanPin = enteredPin.trim()
            if (!cleanPin.matches(Regex("^[0-9]{4}$"))) {
                return Result.success(false)
            }
            val enteredHash = PattukkottaiConstants.sha256Hex(cleanPin)
            val docRef = db.collection("settings").document("admin")
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val defaultHash = PattukkottaiConstants.sha256Hex(PattukkottaiConstants.DEFAULT_ADMIN_PIN)
                docRef.set(
                    mapOf(
                        "pinHash" to defaultHash,
                        "storeName" to PattukkottaiConstants.STORE_ID,
                        "updatedBy" to uid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(enteredHash == defaultHash)
            } else {
                val settings = snap.toObject(AdminSettings::class.java)
                val storedHash = settings?.pinHash.orEmpty()
                    .ifBlank { PattukkottaiConstants.sha256Hex(PattukkottaiConstants.DEFAULT_ADMIN_PIN) }
                Result.success(enteredHash == storedHash)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateAdminPin(newPin: String): Result<Unit> {
        val docPath = "settings/admin"
        return try {
            val uid = requireUserId()
            val cleanPin = newPin.trim()
            require(cleanPin.matches(Regex("^[0-9]{4}$"))) { "Admin PIN must be exactly 4 digits." }
            val newHash = PattukkottaiConstants.sha256Hex(cleanPin)
            db.collection("settings").document("admin")
                .set(
                    mapOf(
                        "pinHash" to newHash,
                        "storeName" to PattukkottaiConstants.STORE_ID,
                        "updatedBy" to uid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun seedStarterCatalog(): Result<Int> {
        return try {
            val uid = requireUserId()
            val starterItems = listOf(
                StarterProduct("Idhayam Gingelly Oil", "இதயம் நல்லெண்ணெய்", "Oils", "1 L", 440.0, 395.0),
                StarterProduct("Cold Pressed Coconut Oil", "மரச்செக்கு தேங்காய் எண்ணெய்", "Oils", "500 ml", 220.0, 189.0),
                StarterProduct("Thanjavur Ponni Boiled Rice", "தஞ்சாவூர் பொன்னி புழுங்கல் அரிசி", "Rice & Grains", "5 kg", 390.0, 345.0),
                StarterProduct("Aachi Kulambu Chilli Masala", "ஆச்சி குழம்பு மிளகாய் தூள்", "Masala", "500 g", 185.0, 158.0),
                StarterProduct("Erode Turmeric Powder", "ஈரோடு மஞ்சள் தூள்", "Masala", "250 g", 95.0, 78.0),
                StarterProduct("Premium Toor Dal", "துவரம் பருப்பு", "Groceries", "1 kg", 195.0, 168.0),
                StarterProduct("Pattukkottai Filter Coffee", "பட்டுக்கோட்டை ஃபில்டர் காபி", "Snacks & Beverages", "250 g", 165.0, 145.0),
                StarterProduct("Organic Crystal Rock Salt", "இயற்கை கல் உப்பு", "Essentials", "1 kg", 35.0, 28.0)
            )
            val batch = db.batch()
            starterItems.forEach { item ->
                val ref = db.collection("products").document()
                batch.set(
                    ref,
                    mapOf(
                        "storeId" to PattukkottaiConstants.STORE_ID,
                        "nameEn" to item.nameEn,
                        "nameTa" to item.nameTa,
                        "category" to item.category,
                        "unit" to item.unit,
                        "price" to item.price,
                        "offerPrice" to item.offerPrice,
                        "inStock" to true,
                        "createdBy" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(starterItems.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "products")
            Result.failure(e)
        }
    }

    private data class StarterProduct(
        val nameEn: String,
        val nameTa: String,
        val category: String,
        val unit: String,
        val price: Double,
        val offerPrice: Double
    )
}
