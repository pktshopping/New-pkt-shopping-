package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.security.MessageDigest

@Keep
@IgnoreExtraProperties
data class Product(
    @DocumentId val id: String = "",
    val storeId: String = PattukkottaiConstants.STORE_ID,
    val nameEn: String = "",
    val nameTa: String = "",
    val category: String = "Groceries",
    val unit: String = "1 Pack",
    val price: Double = 0.0,
    val offerPrice: Double = 0.0,
    val inStock: Boolean = true,
    val imageUrl: String = "",
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val effectivePrice: Double
        get() = if (offerPrice > 0.0 && offerPrice <= price) offerPrice else price

    val hasDiscount: Boolean
        get() = offerPrice > 0.0 && offerPrice < price

    val discountPercent: Int
        get() = if (hasDiscount && price > 0.0) {
            (((price - offerPrice) / price) * 100.0).toInt().coerceIn(1, 99)
        } else 0
}

@Keep
@IgnoreExtraProperties
data class OrderItem(
    val productId: String = "",
    val nameEn: String = "",
    val nameTa: String = "",
    val unit: String = "",
    val unitPrice: Double = 0.0,
    val quantity: Int = 1,
    val lineTotal: Double = 0.0
) {
    fun toMap(): Map<String, Any> = mapOf(
        "productId" to productId,
        "nameEn" to nameEn,
        "nameTa" to nameTa,
        "unit" to unit,
        "unitPrice" to unitPrice,
        "quantity" to quantity,
        "lineTotal" to lineTotal
    )
}

enum class OrderStatus(
    val labelEn: String,
    val labelTa: String
) {
    ORDER_PLACED("Order Placed", "ஆர்டர் பெறப்பட்டது"),
    ACCEPTED("Accepted", "ஏற்றுக்கொள்ளப்பட்டது"),
    PACKED("Packed", "பேக் செய்யப்பட்டது"),
    OUT_FOR_DELIVERY("Out for Delivery", "டெலிவரிக்கு புறப்பட்டது"),
    DELIVERED("Delivered", "டெலிவரி செய்யப்பட்டது"),
    CANCELLED("Cancelled", "ரத்து செய்யப்பட்டது");

    companion object {
        fun fromRaw(raw: String): OrderStatus =
            entries.firstOrNull { it.name == raw } ?: ORDER_PLACED
    }
}

@Keep
@IgnoreExtraProperties
data class Order(
    @DocumentId val id: String = "",
    val userId: String = "",
    val orderNumber: String = "",
    val customerName: String = "",
    val mobileNumber: String = "",
    val streetAddress: String = "",
    val area: String = "",
    val pincode: String = "",
    val landmark: String = "",
    val paymentMethod: String = PattukkottaiConstants.PAYMENT_COD,
    val items: List<OrderItem> = emptyList(),
    val totalAmount: Double = 0.0,
    val status: String = OrderStatus.ORDER_PLACED.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val orderStatus: OrderStatus
        get() = OrderStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class AdminSettings(
    val pinHash: String = "",
    val storeName: String = PattukkottaiConstants.STORE_ID,
    val updatedBy: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class CartItem(
    val product: Product,
    val quantity: Int
) {
    val lineTotal: Double
        get() = product.effectivePrice * quantity
}

data class PattukkottaiAreaOption(
    val name: String,
    val defaultPincode: String,
    val isDeliverable: Boolean = true
)

object PattukkottaiConstants {
    const val STORE_ID = "pktshopping"
    const val BOOTSTRAP_ADMIN_EMAIL = "vinoth92.08@gmail.com"
    const val DEFAULT_ADMIN_PIN = "1234"
    const val PAYMENT_COD = "Cash on Delivery"

    val ALLOWED_PINCODES = listOf("614601", "614602")

    val CATEGORIES = listOf(
        "All",
        "Groceries",
        "Oils",
        "Masala",
        "Rice & Grains",
        "Essentials",
        "Snacks & Beverages"
    )

    val PRODUCT_FORM_CATEGORIES = CATEGORIES.filter { it != "All" }

    val DELIVERY_AREAS = listOf(
        PattukkottaiAreaOption("Pattukkottai Town (Main)", "614601", true),
        PattukkottaiAreaOption("Big Bazaar Street", "614601", true),
        PattukkottaiAreaOption("Head Post Office Road", "614601", true),
        PattukkottaiAreaOption("Nadiamman Koil Area", "614601", true),
        PattukkottaiAreaOption("Anna Nagar (Pattukkottai)", "614601", true),
        PattukkottaiAreaOption("Railadi / Railway Station Road", "614601", true),
        PattukkottaiAreaOption("Palaniappan Nagar", "614601", true),
        PattukkottaiAreaOption("Sundaram Nagar", "614601", true),
        PattukkottaiAreaOption("Muthupet Road", "614602", true),
        PattukkottaiAreaOption("Adhirampattinam Road", "614602", true),
        PattukkottaiAreaOption("Madukkur Road", "614602", true),
        PattukkottaiAreaOption("Orathanadu Road", "614602", true),
        PattukkottaiAreaOption("Peravurani Road", "614602", true),
        PattukkottaiAreaOption("Thamarankottai", "614602", true),
        PattukkottaiAreaOption("Outside Pattukkottai / Other City", "", false)
    )

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun isDeliverablePincode(pincode: String): Boolean =
        pincode.trim() in ALLOWED_PINCODES
}
