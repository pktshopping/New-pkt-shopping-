package com.example

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.data.repository.PktRepository
import com.example.ui.components.AdminPinDialog
import com.example.ui.screens.AdminScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CartCheckoutScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MyOrdersScreen
import com.example.ui.theme.PktShoppingTheme
import com.example.viewmodel.PktShopViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

object Routes {
    const val HOME = "home"
    const val CART = "cart"
    const val ORDERS = "orders"
    const val ADMIN = "admin"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PktShoppingTheme {
                AppContent()
            }
        }
    }
}

@Composable
fun AppContent() {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            AuthenticatedPktShoppingShell(
                currentUserId = user.uid,
                currentUserDisplayName = user.displayName.orEmpty(),
                currentUserEmail = user.email.orEmpty()
            )
        }
    }
}

@Composable
private fun AuthenticatedPktShoppingShell(
    currentUserId: String,
    currentUserDisplayName: String,
    currentUserEmail: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: PktShopViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) as Application
                val db = PktRepository.createConfiguredFirestore(app)
                PktShopViewModel(
                    repository = PktRepository(db),
                    currentUserId = currentUserId,
                    currentUserDisplayName = currentUserDisplayName,
                    currentUserEmail = currentUserEmail
                )
            }
        }
    )

    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val filteredProductsState by viewModel.filteredProductsState.collectAsStateWithLifecycle()
    val allProductsState by viewModel.productsState.collectAsStateWithLifecycle()
    val myOrdersState by viewModel.myOrdersState.collectAsStateWithLifecycle()
    val adminOrdersState by viewModel.adminOrdersState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val cart by viewModel.cart.collectAsStateWithLifecycle()
    val totalCartItems by viewModel.totalCartItems.collectAsStateWithLifecycle()
    val cartSubtotal by viewModel.cartSubtotal.collectAsStateWithLifecycle()
    val cartSavings by viewModel.cartSavings.collectAsStateWithLifecycle()
    val checkoutForm by viewModel.checkoutForm.collectAsStateWithLifecycle()
    val isPlacingOrder by viewModel.isPlacingOrder.collectAsStateWithLifecycle()
    val isSavingProduct by viewModel.isSavingProduct.collectAsStateWithLifecycle()
    val lastPlacedOrder by viewModel.lastPlacedOrder.collectAsStateWithLifecycle()
    val showPinDialog by viewModel.showPinDialog.collectAsStateWithLifecycle()
    val isVerifyingPin by viewModel.isVerifyingPin.collectAsStateWithLifecycle()
    val pinError by viewModel.pinError.collectAsStateWithLifecycle()
    val isAdminUnlocked by viewModel.isAdminUnlocked.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    if (showPinDialog) {
        AdminPinDialog(
            isLoading = isVerifyingPin,
            errorMessage = pinError,
            onDismiss = viewModel::dismissAdminPinDialog,
            onSubmitPin = { pin ->
                viewModel.submitAdminPin(pin) {
                    navController.navigate(Routes.ADMIN) {
                        launchSingleTop = true
                    }
                }
            }
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val isAdminRoute = currentDestination?.route == Routes.ADMIN

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail && !isAdminRoute) {
                    NavigationBar(
                        modifier = Modifier.navigationBarsPadding()
                    ) {
                        val navItems = listOf(
                            Triple(Routes.HOME, "Shop", Pair(Icons.Rounded.Storefront, Icons.Outlined.Storefront)),
                            Triple(Routes.CART, "Cart", Pair(Icons.Rounded.ShoppingCart, Icons.Outlined.ShoppingCart)),
                            Triple(Routes.ORDERS, "My Orders", Pair(Icons.Rounded.ReceiptLong, Icons.Outlined.ReceiptLong))
                        )
                        navItems.forEach { (route, label, icons) ->
                            val selected = currentDestination?.hierarchy?.any { it.route == route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    val iconVec = if (selected) icons.first else icons.second
                                    if (route == Routes.CART && totalCartItems > 0) {
                                        BadgedBox(
                                            badge = { Badge { Text("$totalCartItems") } }
                                        ) {
                                            Icon(iconVec, contentDescription = label)
                                        }
                                    } else {
                                        Icon(iconVec, contentDescription = label)
                                    }
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("nav_tab_$route")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail && !isAdminRoute) {
                    NavigationRail {
                        val navItems = listOf(
                            Triple(Routes.HOME, "Shop", Pair(Icons.Rounded.Storefront, Icons.Outlined.Storefront)),
                            Triple(Routes.CART, "Cart", Pair(Icons.Rounded.ShoppingCart, Icons.Outlined.ShoppingCart)),
                            Triple(Routes.ORDERS, "Orders", Pair(Icons.Rounded.ReceiptLong, Icons.Outlined.ReceiptLong))
                        )
                        navItems.forEach { (route, label, icons) ->
                            val selected = currentDestination?.hierarchy?.any { it.route == route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    val iconVec = if (selected) icons.first else icons.second
                                    if (route == Routes.CART && totalCartItems > 0) {
                                        BadgedBox(
                                            badge = { Badge { Text("$totalCartItems") } }
                                        ) {
                                            Icon(iconVec, contentDescription = label)
                                        }
                                    } else {
                                        Icon(iconVec, contentDescription = label)
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.HOME
                    ) {
                        composable(Routes.HOME) {
                            HomeScreen(
                                productsState = filteredProductsState,
                                searchQuery = searchQuery,
                                selectedCategory = selectedCategory,
                                cart = cart,
                                onSearchQueryChange = viewModel::updateSearchQuery,
                                onSelectCategory = viewModel::selectCategory,
                                onAddToCart = viewModel::addToCart,
                                onDecrementCart = viewModel::decrementCartItem,
                                onOpenAdminPin = {
                                    if (isAdminUnlocked) {
                                        navController.navigate(Routes.ADMIN) { launchSingleTop = true }
                                    } else {
                                        viewModel.openAdminPinDialog()
                                    }
                                },
                                onSignOutClick = {
                                    signOut(credentialManager, scope)
                                }
                            )
                        }

                        composable(Routes.CART) {
                            CartCheckoutScreen(
                                cart = cart,
                                subtotal = cartSubtotal,
                                savings = cartSavings,
                                checkoutForm = checkoutForm,
                                isPlacingOrder = isPlacingOrder,
                                lastPlacedOrder = lastPlacedOrder,
                                onAddItem = viewModel::addToCart,
                                onDecrementItem = viewModel::decrementCartItem,
                                onRemoveItem = viewModel::removeFromCart,
                                onCustomerNameChange = viewModel::updateCheckoutCustomerName,
                                onMobileChange = viewModel::updateCheckoutMobile,
                                onAreaSelected = viewModel::selectDeliveryArea,
                                onPincodeChange = viewModel::updateCheckoutPincode,
                                onStreetChange = viewModel::updateCheckoutStreet,
                                onLandmarkChange = viewModel::updateCheckoutLandmark,
                                onPlaceOrder = viewModel::placeInAppOrder,
                                onBrowseProducts = {
                                    navController.navigate(Routes.HOME) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                onOrderSuccessTrackOrders = {
                                    viewModel.dismissLastPlacedOrder()
                                    navController.navigate(Routes.ORDERS) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                onDismissOrderSuccess = viewModel::dismissLastPlacedOrder
                            )
                        }

                        composable(Routes.ORDERS) {
                            MyOrdersScreen(
                                ordersState = myOrdersState,
                                onCancelOrder = viewModel::cancelOrder
                            )
                        }

                        composable(Routes.ADMIN) {
                            AdminScreen(
                                productsState = allProductsState,
                                adminOrdersState = adminOrdersState,
                                isSavingProduct = isSavingProduct,
                                onBackToStore = {
                                    navController.popBackStack()
                                },
                                onLockAdmin = viewModel::lockAdminPanel,
                                onSaveProduct = { existingId, nameEn, nameTa, cat, unit, price, offer, inStock, uri, existingUrl, onDone ->
                                    viewModel.saveAdminProduct(
                                        context = context,
                                        existingProductId = existingId,
                                        nameEn = nameEn,
                                        nameTa = nameTa,
                                        category = cat,
                                        unit = unit,
                                        priceText = price,
                                        offerPriceText = offer,
                                        inStock = inStock,
                                        selectedImageUri = uri,
                                        existingImageUrl = existingUrl,
                                        onSaved = onDone
                                    )
                                },
                                onToggleStock = viewModel::toggleProductStock,
                                onDeleteProduct = viewModel::deleteProduct,
                                onUpdateOrderStatus = viewModel::updateAdminOrderStatus,
                                onChangeAdminPin = viewModel::changeAdminPin,
                                onSeedStarterCatalog = viewModel::seedStarterCatalog
                            )
                        }
                    }
                }
            }
        }
    }
}
