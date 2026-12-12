package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalGroceryStore
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.remote.ImageStorageHelper
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ProductImage(
    imageUrl: String,
    contentDescription: String,
    category: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val decodedBytes = remember(imageUrl) {
        if (imageUrl.startsWith("data:image")) ImageStorageHelper.decodeDataUriBytes(imageUrl) else null
    }
    val modelData: Any? = when {
        decodedBytes != null -> decodedBytes
        imageUrl.isNotBlank() -> imageUrl
        else -> null
    }

    if (modelData != null) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(modelData)
                .crossfade(true)
                .build(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        val icon = when (category.lowercase()) {
            "oils" -> Icons.Rounded.WaterDrop
            "masala" -> Icons.Rounded.Spa
            "rice & grains" -> Icons.Rounded.Grain
            "snacks & beverages" -> Icons.Rounded.Coffee
            "essentials" -> Icons.Rounded.Inventory2
            else -> Icons.Rounded.LocalGroceryStore
        }
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                modifier = Modifier
                    .fillMaxSize(0.45f)
                    .size(36.dp)
            )
        }
    }
}

fun formatRupees(amount: Double): String {
    val rounded = (amount * 100.0).roundToInt() / 100.0
    val format = NumberFormat.getNumberInstance(Locale("en", "IN"))
    return if (rounded % 1.0 == 0.0) {
        "₹${format.format(rounded.toLong())}"
    } else {
        format.minimumFractionDigits = 2
        format.maximumFractionDigits = 2
        "₹${format.format(rounded)}"
    }
}
