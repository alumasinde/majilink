package ke.co.majilink.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ke.co.majilink.data.SessionStore
import ke.co.majilink.ui.auth.AuthViewModel
import ke.co.majilink.ui.auth.LoginScreen
import ke.co.majilink.ui.auth.PinLoginScreen
import ke.co.majilink.ui.auth.RegisterScreen
import ke.co.majilink.ui.auth.WelcomeScreen
import ke.co.majilink.ui.customer.AccountScreen
import ke.co.majilink.ui.customer.CustomerHomeScreen
import ke.co.majilink.ui.customer.CustomerOrdersScreen
import ke.co.majilink.ui.customer.CustomerViewModel
import ke.co.majilink.ui.customer.LocationsScreen
import ke.co.majilink.ui.customer.ScheduleScreen
import ke.co.majilink.ui.customer.TrackingScreen
import ke.co.majilink.ui.customer.VendorOrderScreen
import ke.co.majilink.ui.theme.MajiRole
import ke.co.majilink.ui.vendor.VendorAccountScreen
import ke.co.majilink.ui.vendor.VendorApplyScreen
import ke.co.majilink.ui.vendor.VendorHomeScreen
import ke.co.majilink.ui.vendor.VendorShopScreen
import ke.co.majilink.ui.vendor.VendorViewModel
import ke.co.majilink.ui.vendor.VendorWalletScreen
import ke.co.majilink.ui.vendor.VendorOrderScreen as VendorJobScreen

private data class TabItem(val route: String, val label: String, val icon: ImageVector)

private val customerTabs = listOf(
    TabItem("home", "Home", Icons.Rounded.Home),
    TabItem("orders", "Orders", Icons.AutoMirrored.Rounded.ReceiptLong),
    TabItem("schedule", "Repeat", Icons.Rounded.EventRepeat),
    TabItem("account", "Account", Icons.Rounded.Person)
)

private val vendorTabs = listOf(
    TabItem("vendorHome", "Orders", Icons.Rounded.Assignment),
    TabItem("vendorWallet", "Wallet", Icons.Rounded.AccountBalanceWallet),
    TabItem("vendorShop", "Shop", Icons.Rounded.Storefront),
    TabItem("vendorAccount", "Account", Icons.Rounded.Person)
)

/**
 * The whole signed-in (or signed-out) app. MainActivity rebuilds this tree each
 * time the session changes, so sign-in and sign-out need no navigation here: the
 * new tree simply starts on the right screen.
 */
@Composable
fun MajiNav(
    role: MajiRole,
    onRoleChanged: (MajiRole) -> Unit
) {
    val navController = rememberNavController()
    val authViewModel: AuthViewModel = viewModel()
    val customerViewModel: CustomerViewModel = viewModel()
    val vendorViewModel: VendorViewModel = viewModel()

    val start = remember {
        when {
            SessionStore.isLoggedIn && SessionStore.biometricGate && !SessionStore.unlocked -> "unlock"
            !SessionStore.isLoggedIn && !SessionStore.identifier.isNullOrBlank() && SessionStore.pinSet -> "pin"
            !SessionStore.isLoggedIn -> "welcome"
            SessionStore.mode == "vendor" && SessionStore.hasVendorMode -> "vendorHome"
            else -> "home"
        }
    }
    val signedIn = start != "welcome" && start != "pin" && start != "unlock"

    val tabs = if (role == MajiRole.Vendor) vendorTabs else customerTabs
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBar = tabs.any { it.route == currentRoute }

    fun switchTo(vendor: Boolean) {
        SessionStore.mode = if (vendor) "vendor" else "customer"
        onRoleChanged(if (vendor) MajiRole.Vendor else MajiRole.Customer)
        navController.navigate(if (vendor) "vendorHome" else "home") {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }

    // Notification taps: open the order, switching mode first when it belongs to the other side.
    val pendingLink = DeepLinks.pending
    LaunchedEffect(pendingLink, signedIn) {
        if (!signedIn || pendingLink == null) return@LaunchedEffect
        val link = DeepLinks.consume() ?: return@LaunchedEffect
        val asVendor = link.asVendor && SessionStore.hasVendorMode
        if (asVendor != (role == MajiRole.Vendor)) switchTo(asVendor)
        navController.navigate(if (asVendor) "vendorOrder/${link.orderId}" else "tracking/${link.orderId}") {
            launchSingleTop = true
        }
    }

    Scaffold(
        bottomBar = {
            AnimatedVisibility(
                visible = showBar,
                enter = slideInVertically(tween(240)) { it } + fadeIn(tween(180)),
                exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(140))
            ) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    tabs.forEach { tab ->
                        val badge = when (tab.route) {
                            "orders" -> customerViewModel.home.activeCount
                            "vendorHome" -> vendorViewModel.state.orders.count { it.status.name == "Pending" }
                            else -> 0
                        }
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = { navController.openTab(tab.route, tabs.first().route) },
                            icon = {
                                BadgedBox(badge = { if (badge > 0) Badge { Text("$badge") } }) {
                                    Icon(tab.icon, contentDescription = tab.label)
                                }
                            },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = start,
            modifier = Modifier.padding(padding),
            enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 14 } },
            exitTransition = { fadeOut(tween(150)) + slideOutHorizontally(tween(220)) { -it / 20 } },
            popEnterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(260)) { -it / 14 } },
            popExitTransition = { fadeOut(tween(150)) + slideOutHorizontally(tween(220)) { it / 20 } }
        ) {
            // --- Signed out. A successful sign-in rebuilds the tree, so the callbacks only tidy up.
            composable("welcome") {
                WelcomeScreen(
                    onRegister = { navController.navigate("register") },
                    onLogin = { navController.navigate("login") }
                )
            }
            composable("login") {
                LoginScreen(
                    viewModel = authViewModel,
                    onSignedIn = { authViewModel.acknowledgeSignedIn() },
                    onRegister = { navController.navigate("register") },
                    onBack = {
                        if (!navController.popBackStack()) navController.navigate("welcome")
                    }
                )
            }
            composable("pin") {
                PinLoginScreen(
                    viewModel = authViewModel,
                    onSignedIn = { authViewModel.acknowledgeSignedIn() },
                    onUsePassword = { navController.navigate("login") }
                )
            }
            composable("unlock") {
                PinLoginScreen(
                    viewModel = authViewModel,
                    onSignedIn = { authViewModel.acknowledgeSignedIn() },
                    onUsePassword = { navController.navigate("login") }
                )
            }
            composable("register") {
                RegisterScreen(
                    viewModel = authViewModel,
                    onSignedIn = { authViewModel.acknowledgeSignedIn() },
                    onBack = { navController.popBackStack() }
                )
            }

            // --- Customer
            composable("home") {
                CustomerHomeScreen(
                    viewModel = customerViewModel,
                    onOpenVendor = { vendorId -> navController.navigate("order/$vendorId") },
                    onTrackOrder = { orderId -> navController.navigate("tracking/$orderId") },
                    onOpenLocations = { navController.navigate("locations") }
                )
            }
            composable(
                "order/{vendorId}",
                arguments = listOf(navArgument("vendorId") { type = NavType.LongType })
            ) { entry ->
                VendorOrderScreen(
                    viewModel = customerViewModel,
                    vendorId = entry.arguments?.getLong("vendorId") ?: 0L,
                    onPlaced = { orderId ->
                        navController.navigate("tracking/$orderId") {
                            popUpTo("order/{vendorId}") { inclusive = true }
                        }
                    },
                    onOpenLocations = { navController.navigate("locations") },
                    onBack = { navController.popBackStack() }
                )
            }
            composable(
                "tracking/{orderId}",
                arguments = listOf(navArgument("orderId") { type = NavType.LongType })
            ) { entry ->
                TrackingScreen(
                    viewModel = customerViewModel,
                    orderId = entry.arguments?.getLong("orderId") ?: 0L,
                    onReorder = { vendorId ->
                        navController.navigate("order/$vendorId") {
                            popUpTo("tracking/{orderId}") { inclusive = true }
                        }
                    },
                    onBack = {
                        if (!navController.popBackStack()) navController.openTab("home", "home")
                    }
                )
            }
            composable("orders") {
                CustomerOrdersScreen(
                    viewModel = customerViewModel,
                    onOpenOrder = { orderId -> navController.navigate("tracking/$orderId") },
                    onReorder = { vendorId -> navController.navigate("order/$vendorId") },
                    onBrowse = { navController.openTab("home", "home") }
                )
            }
            composable("schedule") {
                ScheduleScreen(
                    viewModel = customerViewModel,
                    onBrowse = { navController.openTab("home", "home") }
                )
            }
            composable("locations") {
                LocationsScreen(viewModel = customerViewModel, onBack = { navController.popBackStack() })
            }
            composable("account") {
                AccountScreen(
                    viewModel = customerViewModel,
                    applicationStatus = vendorViewModel.state.application?.status,
                    onOpenLocations = { navController.navigate("locations") },
                    onSwitchMode = { switchTo(vendor = true) },
                    onBecomeVendor = { navController.navigate("vendorApply") }
                )
            }
            composable("vendorApply") {
                VendorApplyScreen(viewModel = vendorViewModel, onBack = { navController.popBackStack() })
            }

            // --- Vendor
            composable("vendorHome") {
                VendorHomeScreen(
                    viewModel = vendorViewModel,
                    onOpenOrder = { orderId -> navController.navigate("vendorOrder/$orderId") },
                    onApply = { navController.navigate("vendorApply") }
                )
            }
            composable(
                "vendorOrder/{orderId}",
                arguments = listOf(navArgument("orderId") { type = NavType.LongType })
            ) { entry ->
                VendorJobScreen(
                    viewModel = vendorViewModel,
                    orderId = entry.arguments?.getLong("orderId") ?: 0L,
                    onBack = {
                        if (!navController.popBackStack()) navController.openTab("vendorHome", "vendorHome")
                    }
                )
            }
            composable("vendorWallet") {
                VendorWalletScreen(viewModel = vendorViewModel)
            }
            composable("vendorShop") {
                VendorShopScreen(viewModel = vendorViewModel, onApply = { navController.navigate("vendorApply") })
            }
            composable("vendorAccount") {
                VendorAccountScreen(viewModel = vendorViewModel, onSwitchMode = { switchTo(vendor = false) })
            }
        }
    }
}

/**
 * Bottom-tab navigation: each tab keeps its own back stack and state, and the
 * first tab is the root, so Back from any tab returns there before leaving the app.
 */
private fun NavHostController.openTab(route: String, rootRoute: String) {
    val rootOnStack = runCatching { getBackStackEntry(rootRoute) }.isSuccess
    navigate(route) {
        if (rootOnStack) {
            popUpTo(rootRoute) { saveState = true }
        } else {
            popUpTo(graph.id) { inclusive = true }
        }
        launchSingleTop = true
        restoreState = true
    }
}
