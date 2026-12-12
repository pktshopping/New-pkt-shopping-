package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.CartItem
import com.example.data.model.Order
import com.example.data.model.OrderStatus
import com.example.data.model.PattukkottaiAreaOption
import com.example.data.model.PattukkottaiConstants
import com.example.data.model.Product
import com.example.data.remote.ImageStorageHelper
import com.example.data.remote.UiState
import com.example.data.repository.PktRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CheckoutFormState(
    val customerName: String = "",
    val mobileNumber: String = "",
    val streetAddress: String = "",
    val selectedArea: PattukkottaiAreaOption = PattukkottaiConstants.DELIVERY_AREAS.first(),
    val pincode: String = PattukkottaiConstants.DELIVERY_AREAS.first().defaultPincode,
    val landmark: String = ""
) {
    val isPattukkottaiDeliverable: Boolean
        get() = selectedArea.isDeliverable && PattukkottaiConstants.isDeliverablePincode(pincode)

    val deliveryRestrictionError: String?
        get() = when {
            !selectedArea.isDeliverable ->
                "Delivery is available ONLY in Pattukkottai town & nearby areas (614601, 614602). Orders outside Pattukkottai are blocked."
            pincode.isNotBlank() && !PattukkottaiConstants.isDeliverablePincode(pincode) ->
                "Pincode $pincode is outside Pattukkottai delivery zone. Only 614601 and 614602 are serviceable."
            else -> null
        }
}

class PktShopViewModel(
    private val repository: PktRepository,
    val currentUserId: String,
    val currentUserDisplayName: String,
    val currentUserEmail: String
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedCategory = MutableStateFlow("All")
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    private val _cart = MutableStateFlow<Map<String, CartItem>>(emptyMap())
    val cart: StateFlow<Map<String, CartItem>> = _cart.asStateFlow()

    private val _checkoutForm = MutableStateFlow(
        CheckoutFormState(customerName = currentUserDisplayName)
    )
    val checkoutForm: StateFlow<CheckoutFormState> = _checkoutForm.asStateFlow()

    private val _isAdminUnlocked = MutableStateFlow(false)
    val isAdminUnlocked: StateFlow<Boolean> = _isAdminUnlocked.asStateFlow()

    private val _showPinDialog = MutableStateFlow(false)
    val showPinDialog: StateFlow<Boolean> = _showPinDialog.asStateFlow()

    private val _pinError = MutableStateFlow<String?>(null)
    val pinError: StateFlow<String?> = _pinError.asStateFlow()

    private val _isVerifyingPin = MutableStateFlow(false)
    val isVerifyingPin: StateFlow<Boolean> = _isVerifyingPin.asStateFlow()

    private val _isPlacingOrder = MutableStateFlow(false)
    val isPlacingOrder: StateFlow<Boolean> = _isPlacingOrder.asStateFlow()

    private val _isSavingProduct = MutableStateFlow(false)
    val isSavingProduct: StateFlow<Boolean> = _isSavingProduct.asStateFlow()

    private val _lastPlacedOrder = MutableStateFlow<Order?>(null)
    val lastPlacedOrder: StateFlow<Order?> = _lastPlacedOrder.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    val productsState: StateFlow<UiState<List<Product>>> = repository.observeProducts()
        .map<List<Product>, UiState<List<Product>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing products", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load products"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val filteredProductsState: StateFlow<UiState<List<Product>>> = combine(
        productsState,
        _searchQuery,
        _selectedCategory
    ) { state, query, category ->
        when (state) {
            is UiState.Loading -> UiState.Loading
            is UiState.Error -> state
            is UiState.Success -> {
                val q = query.trim().lowercase()
                val filtered = state.data.filter { product ->
                    val matchesCategory = category == "All" ||
                        product.category.equals(category, ignoreCase = true)
                    val matchesQuery = q.isEmpty() ||
                        product.nameEn.lowercase().contains(q) ||
                        product.nameTa.lowercase().contains(q) ||
                        product.category.lowercase().contains(q) ||
                        product.unit.lowercase().contains(q)
                    matchesCategory && matchesQuery
                }
                UiState.Success(filtered)
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = UiState.Loading
    )

    val myOrdersState: StateFlow<UiState<List<Order>>> = repository.observeMyOrders(currentUserId)
        .map<List<Order>, UiState<List<Order>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing customer orders", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load orders"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    @OptIn(ExperimentalCoroutinesApi::class)
    val adminOrdersState: StateFlow<UiState<List<Order>>> = _isAdminUnlocked
        .flatMapLatest { unlocked ->
            if (!unlocked) {
                flowOf<UiState<List<Order>>>(UiState.Success(emptyList()))
            } else {
                repository.observeAllOrdersForAdmin()
                    .map<List<Order>, UiState<List<Order>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing admin orders", rootError)
                        emit(UiState.Error(rootError.message ?: "Failed to load admin orders"))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val totalCartItems: StateFlow<Int> = _cart
        .map { map -> map.values.sumOf { it.quantity } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 0)

    val cartSubtotal: StateFlow<Double> = _cart
        .map { map -> map.values.sumOf { it.lineTotal } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 0.0)

    val cartSavings: StateFlow<Double> = _cart
        .map { map ->
            map.values.sumOf { (it.product.price - it.product.effectivePrice).coerceAtLeast(0.0) * it.quantity }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 0.0)

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectCategory(category: String) {
        _selectedCategory.value = category
    }

    fun addToCart(product: Product) {
        if (!product.inStock) {
            _statusMessage.value = "${product.nameEn} is currently out of stock."
            return
        }
        val current = _cart.value.toMutableMap()
        val existing = current[product.id]
        if (existing == null) {
            current[product.id] = CartItem(product, 1)
        } else {
            current[product.id] = existing.copy(quantity = (existing.quantity + 1).coerceAtMost(50))
        }
        _cart.value = current
    }

    fun decrementCartItem(productId: String) {
        val current = _cart.value.toMutableMap()
        val existing = current[productId] ?: return
        if (existing.quantity <= 1) {
            current.remove(productId)
        } else {
            current[productId] = existing.copy(quantity = existing.quantity - 1)
        }
        _cart.value = current
    }

    fun removeFromCart(productId: String) {
        val current = _cart.value.toMutableMap()
        current.remove(productId)
        _cart.value = current
    }

    fun updateCheckoutCustomerName(value: String) {
        _checkoutForm.value = _checkoutForm.value.copy(customerName = value)
    }

    fun updateCheckoutMobile(value: String) {
        val digitsOnly = value.filter { it.isDigit() }.take(10)
        _checkoutForm.value = _checkoutForm.value.copy(mobileNumber = digitsOnly)
    }

    fun updateCheckoutStreet(value: String) {
        _checkoutForm.value = _checkoutForm.value.copy(streetAddress = value)
    }

    fun updateCheckoutLandmark(value: String) {
        _checkoutForm.value = _checkoutForm.value.copy(landmark = value)
    }

    fun selectDeliveryArea(area: PattukkottaiAreaOption) {
        _checkoutForm.value = _checkoutForm.value.copy(
            selectedArea = area,
            pincode = if (area.isDeliverable) area.defaultPincode else ""
        )
    }

    fun updateCheckoutPincode(value: String) {
        val digitsOnly = value.filter { it.isDigit() }.take(6)
        _checkoutForm.value = _checkoutForm.value.copy(pincode = digitsOnly)
    }

    fun placeInAppOrder() {
        val form = _checkoutForm.value
        val cartItems = _cart.value.values.toList()
        if (cartItems.isEmpty()) {
            _statusMessage.value = "Your cart is empty."
            return
        }
        val restrictionError = form.deliveryRestrictionError
        if (restrictionError != null) {
            _statusMessage.value = restrictionError
            return
        }
        if (form.customerName.trim().length < 2) {
            _statusMessage.value = "Please enter your full name."
            return
        }
        if (form.mobileNumber.length != 10) {
            _statusMessage.value = "Please enter a valid 10-digit mobile number."
            return
        }
        if (form.streetAddress.trim().length < 5) {
            _statusMessage.value = "Please enter your full Pattukkottai street address."
            return
        }
        if (!PattukkottaiConstants.isDeliverablePincode(form.pincode)) {
            _statusMessage.value = "Delivery is strictly restricted to Pattukkottai (614601, 614602)."
            return
        }

        viewModelScope.launch {
            _isPlacingOrder.value = true
            val result = repository.placeOrder(
                customerName = form.customerName,
                mobileNumber = form.mobileNumber,
                streetAddress = form.streetAddress,
                area = form.selectedArea.name,
                pincode = form.pincode,
                landmark = form.landmark,
                cartItems = cartItems
            )
            _isPlacingOrder.value = false
            result.onSuccess { createdOrder ->
                _cart.value = emptyMap()
                _lastPlacedOrder.value = createdOrder
                _statusMessage.value = "Order ${createdOrder.orderNumber} placed!"
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Failed to place order."
            }
        }
    }

    fun dismissLastPlacedOrder() {
        _lastPlacedOrder.value = null
    }

    fun cancelOrder(orderId: String) {
        viewModelScope.launch {
            repository.cancelMyOrder(orderId)
                .onSuccess { _statusMessage.value = "Order cancelled." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Could not cancel order." }
        }
    }

    fun openAdminPinDialog() {
        _pinError.value = null
        _showPinDialog.value = true
    }

    fun dismissAdminPinDialog() {
        _showPinDialog.value = false
        _pinError.value = null
    }

    fun submitAdminPin(pin: String, onUnlocked: () -> Unit) {
        if (pin.length != 4) {
            _pinError.value = "Enter your 4-digit Admin PIN."
            return
        }
        viewModelScope.launch {
            _isVerifyingPin.value = true
            _pinError.value = null
            val result = repository.verifyAdminPin(pin)
            _isVerifyingPin.value = false
            result.onSuccess { valid ->
                if (valid) {
                    _isAdminUnlocked.value = true
                    _showPinDialog.value = false
                    onUnlocked()
                } else {
                    _pinError.value = "Incorrect PIN. Try again."
                }
            }.onFailure { err ->
                _pinError.value = err.localizedMessage ?: "Unable to verify admin PIN."
            }
        }
    }

    fun lockAdminPanel() {
        _isAdminUnlocked.value = false
    }

    fun saveAdminProduct(
        context: Context,
        existingProductId: String?,
        nameEn: String,
        nameTa: String,
        category: String,
        unit: String,
        priceText: String,
        offerPriceText: String,
        inStock: Boolean,
        selectedImageUri: Uri?,
        existingImageUrl: String,
        onSaved: () -> Unit
    ) {
        val price = priceText.trim().toDoubleOrNull()
        val offer = if (offerPriceText.isBlank()) price else offerPriceText.trim().toDoubleOrNull()
        if (nameEn.trim().isEmpty()) {
            _statusMessage.value = "Product English name is required."
            return
        }
        if (unit.trim().isEmpty()) {
            _statusMessage.value = "Quantity / weight unit is required (e.g., 500 g)."
            return
        }
        if (price == null || price <= 0.0) {
            _statusMessage.value = "Enter a valid price in ₹."
            return
        }
        if (offer == null || offer <= 0.0 || offer > price) {
            _statusMessage.value = "Offer price must be positive and not exceed ₹${price.toInt()}."
            return
        }

        viewModelScope.launch {
            _isSavingProduct.value = true
            var finalImageUrl = existingImageUrl
            if (selectedImageUri != null) {
                val tempId = existingProductId ?: "new_${System.currentTimeMillis()}"
                val uploadResult = ImageStorageHelper.uploadProductImage(
                    context = context.applicationContext,
                    imageUri = selectedImageUri,
                    productId = tempId
                )
                uploadResult.onSuccess { url ->
                    finalImageUrl = url
                }.onFailure { err ->
                    _isSavingProduct.value = false
                    _statusMessage.value = err.localizedMessage ?: "Failed to process product photo."
                    return@launch
                }
            }

            val result = repository.saveProduct(
                existingProductId = existingProductId,
                nameEn = nameEn,
                nameTa = nameTa,
                category = category,
                unit = unit,
                price = price,
                offerPrice = offer,
                inStock = inStock,
                imageUrl = finalImageUrl
            )
            _isSavingProduct.value = false
            result.onSuccess {
                _statusMessage.value = if (existingProductId == null) "Product added!" else "Product updated!"
                onSaved()
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Failed to save product."
            }
        }
    }

    fun toggleProductStock(product: Product) {
        viewModelScope.launch {
            repository.toggleProductStock(product.id, !product.inStock)
                .onSuccess {
                    _statusMessage.value = if (!product.inStock) {
                        "${product.nameEn} marked In Stock"
                    } else {
                        "${product.nameEn} marked Out of Stock"
                    }
                }
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Failed to update stock status."
                }
        }
    }

    fun deleteProduct(product: Product) {
        viewModelScope.launch {
            repository.deleteProduct(product.id)
                .onSuccess { _statusMessage.value = "${product.nameEn} deleted." }
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Failed to delete product."
                }
        }
    }

    fun updateAdminOrderStatus(orderId: String, status: OrderStatus) {
        viewModelScope.launch {
            repository.updateOrderStatus(orderId, status)
                .onSuccess { _statusMessage.value = "Order updated to ${status.labelEn}" }
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Failed to update order status."
                }
        }
    }

    fun changeAdminPin(newPin: String) {
        viewModelScope.launch {
            repository.updateAdminPin(newPin)
                .onSuccess { _statusMessage.value = "Admin PIN updated successfully." }
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Failed to update Admin PIN."
                }
        }
    }

    fun seedStarterCatalog() {
        viewModelScope.launch {
            _isSavingProduct.value = true
            repository.seedStarterCatalog()
                .onSuccess { count ->
                    _statusMessage.value = "Added $count Pattukkottai starter items."
                }
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Could not add starter items."
                }
            _isSavingProduct.value = false
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    private companion object {
        const val TAG = "PktShopVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
