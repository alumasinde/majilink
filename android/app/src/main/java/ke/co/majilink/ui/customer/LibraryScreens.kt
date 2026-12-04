package ke.co.majilink.ui.customer

import androidx.biometric.BiometricManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ke.co.majilink.data.SessionStore
import ke.co.majilink.data.api.LocationDto
import ke.co.majilink.ui.components.ActionButton
import ke.co.majilink.ui.components.ConfirmDialog
import ke.co.majilink.ui.components.EmptyState
import ke.co.majilink.ui.components.Formats
import ke.co.majilink.ui.components.InfoNote
import ke.co.majilink.ui.components.JerrycanStepper
import ke.co.majilink.ui.components.LabeledField
import ke.co.majilink.ui.components.ListSkeleton
import ke.co.majilink.ui.components.MessageBanner
import ke.co.majilink.ui.components.OutlineAction
import ke.co.majilink.ui.components.PinPicker
import ke.co.majilink.ui.components.PrimaryButton
import ke.co.majilink.ui.components.ScreenTopBar
import ke.co.majilink.ui.components.SectionCard
import ke.co.majilink.ui.components.SelectChip
import ke.co.majilink.ui.components.StatusChip

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerOrdersScreen(
    viewModel: CustomerViewModel,
    onOpenOrder: (Long) -> Unit,
    onReorder: (Long) -> Unit,
    onBrowse: () -> Unit
) {
    var filter by remember { mutableStateOf("all") }
    LaunchedEffect(Unit) { viewModel.loadOrders() }
    val orders = viewModel.orders.filter {
        when (filter) {
            "active" -> !it.status.isFinal
            "history" -> it.status.isFinal
            else -> true
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar("My orders", trailing = {
                IconButton(onClick = { viewModel.loadOrders() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh orders")
                }
            })
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Box(Modifier.padding(horizontal = 16.dp)) {
                MessageBanner(viewModel.message) { viewModel.clearMessage() }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val activeCount = viewModel.orders.count { !it.status.isFinal }
                listOf(
                    "all" to "All",
                    "active" to if (activeCount > 0) "Active ($activeCount)" else "Active",
                    "history" to "Past"
                ).forEach { (key, label) ->
                    SelectChip(label, selected = filter == key, onClick = { filter = key })
                }
            }

            PullToRefreshBox(
                isRefreshing = viewModel.ordersLoading && viewModel.orders.isNotEmpty(),
                onRefresh = { viewModel.loadOrders() },
                modifier = Modifier.fillMaxSize()
            ) {
                when {
                    viewModel.ordersLoading && viewModel.orders.isEmpty() -> ListSkeleton(rows = 4)
                    orders.isEmpty() -> EmptyState(
                        if (filter == "active") "Nothing on the way" else "No orders yet",
                        "Your water deliveries will appear here.",
                        icon = Icons.Rounded.Assignment
                    ) {
                        PrimaryButton("Find a vendor", icon = Icons.Rounded.ShoppingCart, onClick = onBrowse)
                    }
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(orders, key = { it.id }) { order ->
                            SectionCard(
                                Modifier
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .clickable { onOpenOrder(order.id) }
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(order.vendor.businessName, fontWeight = FontWeight.Bold)
                                        Text(
                                            "${order.quantity} × 20L · ${order.orderNo}",
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            Formats.time(order.requestedAt),
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        StatusChip(order.status.name)
                                        Spacer(Modifier.height(6.dp))
                                        Text(Formats.kes(order.total), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                    }
                                }
                                if (order.status.name == "Delivered") {
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        ActionButton("Order again", onClick = { onReorder(order.vendor.id) })
                                        if (order.actions.rate) {
                                            OutlineAction("Rate", onClick = { onOpenOrder(order.id) })
                                        }
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
fun ScheduleScreen(viewModel: CustomerViewModel, onBrowse: () -> Unit) {
    var addOpen by remember { mutableStateOf(false) }
    var deleteId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(Unit) {
        viewModel.loadSchedules()
        if (viewModel.home.vendors.isEmpty()) viewModel.loadLocations()
    }

    Scaffold(
        topBar = { ScreenTopBar("Repeat deliveries") }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(vertical = 8.dp)
        ) {
            Box(Modifier.padding(horizontal = 16.dp)) {
                MessageBanner(viewModel.message) { viewModel.clearMessage() }
            }
            if (viewModel.schedulesLoading && viewModel.schedules.isEmpty()) {
                ListSkeleton(rows = 3)
            } else if (viewModel.schedules.isEmpty()) {
                EmptyState(
                    "No repeat deliveries",
                    "Set a weekly or monthly delivery and the order is placed for you automatically.",
                    icon = Icons.Rounded.CalendarMonth
                ) {
                    PrimaryButton("Add a schedule", icon = Icons.Rounded.Add, onClick = { addOpen = true })
                }
            } else {
                LazyColumn(Modifier.weight(1f)) {
                    items(viewModel.schedules, key = { it.id }) { schedule ->
                        SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(schedule.businessName, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${schedule.quantity} × 20L · ${schedule.frequency}" +
                                            (schedule.locationAlias?.let { " · $it" } ?: ""),
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "Next order: ${Formats.time(schedule.nextRunAt)}" +
                                            (schedule.estimatedTotal?.let { " · about ${Formats.kes(it)}" } ?: ""),
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { deleteId = schedule.id }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Stop this repeat delivery")
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
                PrimaryButton(
                    "Add another schedule",
                    icon = Icons.Rounded.Add,
                    onClick = { addOpen = true },
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
    }

    if (addOpen) {
        NewScheduleDialog(viewModel, onBrowse = onBrowse, onDismiss = { addOpen = false })
    }
    deleteId?.let { id ->
        ConfirmDialog(
            title = "Stop this repeat delivery?",
            body = "No more orders will be placed automatically. Orders already placed are not affected.",
            confirmLabel = "Stop",
            danger = true,
            onConfirm = { viewModel.deleteSchedule(id) },
            onDismiss = { deleteId = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewScheduleDialog(viewModel: CustomerViewModel, onBrowse: () -> Unit, onDismiss: () -> Unit) {
    val vendors = viewModel.home.vendors
    val frequencies = viewModel.frequencies
    val location = viewModel.selectedLocation
    var vendorId by remember(vendors) { mutableStateOf(vendors.firstOrNull()?.id) }
    var frequencyId by remember(frequencies) { mutableStateOf(frequencies.firstOrNull()?.id) }
    var quantity by remember { mutableIntStateOf(2) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New repeat delivery") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (location == null || vendors.isEmpty()) {
                    InfoNote(
                        if (location == null) "Save a delivery pin first." else "No vendors deliver to ${location.alias} right now."
                    )
                    return@Column
                }
                Text("Deliver to ${location.alias}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                Text("Vendor", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                vendors.forEach { vendor ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { vendorId = vendor.id }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(18.dp)
                                .background(
                                    if (vendorId == vendor.id) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline.copy(alpha = .3f),
                                    CircleShape
                                )
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(vendor.businessName)
                            Text(
                                "${Formats.kes(vendor.pricePer20l)} per 20L",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("How often", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                if (frequencies.isEmpty()) {
                    Text("Loading options…", fontSize = 13.sp)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    frequencies.forEach { option ->
                        SelectChip(option.name, selected = frequencyId == option.id, onClick = { frequencyId = option.id })
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Jerrycans each time", fontWeight = FontWeight.SemiBold)
                JerrycanStepper(quantity = quantity, onChange = { quantity = it })
            }
        },
        confirmButton = {
            if (location == null || vendors.isEmpty()) {
                TextButton(onClick = {
                    onDismiss()
                    onBrowse()
                }) { Text(if (location == null) "Add a pin" else "Back to home") }
            } else {
                TextButton(
                    enabled = vendorId != null && frequencyId != null && !viewModel.busy,
                    onClick = {
                        viewModel.createSchedule(vendorId!!, location.id, frequencyId!!, quantity, onDone = onDismiss)
                    }
                ) { Text("Create", fontWeight = FontWeight.Bold) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun LocationsScreen(viewModel: CustomerViewModel, onBack: () -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<LocationDto?>(null) }

    LaunchedEffect(Unit) { viewModel.loadLocations(selectDefault = false) }

    Scaffold(
        topBar = { ScreenTopBar(if (adding) "New delivery pin" else "Delivery pins", onBack = { if (adding) adding = false else onBack() }) }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            MessageBanner(viewModel.message) { viewModel.clearMessage() }
            if (adding) {
                AddPinForm(viewModel, onSaved = { adding = false })
                return@Column
            }
            if (viewModel.locationsLoaded && viewModel.locations.isEmpty()) {
                EmptyState(
                    "No pins yet",
                    "Pin your home, shop or office so vendors know exactly where to deliver.",
                    icon = Icons.Rounded.MyLocation
                )
            }
            viewModel.locations.forEach { location ->
                SectionCard(Modifier.padding(vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(location.alias, fontWeight = FontWeight.Bold)
                                if (location.isDefault) {
                                    Spacer(Modifier.width(8.dp))
                                    StatusChip("Default")
                                }
                            }
                            location.landmarkNote?.let {
                                Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { deleteTarget = location }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Remove ${location.alias}")
                        }
                    }
                    if (!location.isDefault) {
                        TextButton(onClick = { viewModel.makeDefault(location.id) }) { Text("Make default") }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Add a pin", icon = Icons.Rounded.Add, onClick = { adding = true })
        }
    }

    deleteTarget?.let { target ->
        ConfirmDialog(
            title = "Remove ${target.alias}?",
            body = "You will no longer be able to order to this pin. Past orders keep their address.",
            confirmLabel = "Remove",
            danger = true,
            onConfirm = { viewModel.removeLocation(target.id) },
            onDismiss = { deleteTarget = null }
        )
    }
}

@Composable
private fun AddPinForm(viewModel: CustomerViewModel, onSaved: () -> Unit) {
    var alias by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var lat by remember { mutableStateOf<Double?>(null) }
    var lng by remember { mutableStateOf<Double?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    SectionCard {
        LabeledField("Name", alias, { alias = it.take(80) }, placeholder = "Home, Shop, Mum's place…", error = error?.takeIf { alias.isBlank() })
        Spacer(Modifier.height(12.dp))
        PinPicker(lat = lat, lng = lng, label = alias.ifBlank { "Delivery pin" }, onPick = { a, b ->
            lat = a
            lng = b
            error = null
        })
        Spacer(Modifier.height(12.dp))
        LabeledField(
            "Landmark (optional)",
            note,
            { note = it.take(255) },
            placeholder = "Blue gate opposite the church"
        )
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }
        Spacer(Modifier.height(14.dp))
        PrimaryButton(
            "Save pin",
            loading = viewModel.busy,
            onClick = {
                val pinLat = lat
                val pinLng = lng
                when {
                    alias.trim().length < 2 -> error = "Give this pin a name, for example \"Home\"."
                    pinLat == null || pinLng == null -> error = "Place the pin on the map first."
                    else -> viewModel.addLocation(alias, pinLat, pinLng, note, onSaved)
                }
            }
        )
    }
}

@Composable
fun AccountScreen(
    viewModel: CustomerViewModel,
    applicationStatus: String?,
    onOpenLocations: () -> Unit,
    onSwitchMode: () -> Unit,
    onBecomeVendor: () -> Unit
) {
    val user = SessionStore.user()
    val context = LocalContext.current
    var biometric by remember { mutableStateOf(SessionStore.biometricGate) }
    var pinOpen by remember { mutableStateOf(false) }
    var devicesOpen by remember { mutableStateOf(false) }
    var signOutOpen by remember { mutableStateOf(false) }
    val biometricAvailable = remember {
        BiometricManager.from(context).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        ) == BiometricManager.BIOMETRIC_SUCCESS
    }

    LaunchedEffect(Unit) { viewModel.loadDevices() }

    Scaffold(topBar = { ScreenTopBar("Account") }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            MessageBanner(viewModel.message) { viewModel.clearMessage() }

            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = .16f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${user?.firstName.orEmpty()} ${user?.lastName.orEmpty()}".trim().ifBlank { "MajiLink customer" },
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                        Text(user?.phone.orEmpty(), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        user?.email?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Security", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                if (biometricAvailable) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Lock with fingerprint")
                            Text(
                                "Ask for your fingerprint or screen lock each time MajiLink opens.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = biometric,
                            onCheckedChange = {
                                biometric = it
                                viewModel.setBiometricFlag(it)
                            },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }
                SettingRow(
                    icon = Icons.Rounded.Lock,
                    title = if (SessionStore.pinSet) "Change PIN" else "Set a quick sign-in PIN",
                    subtitle = "A 6-digit PIN signs you in on this phone without your password.",
                    onClick = { pinOpen = true }
                )
                Spacer(Modifier.height(6.dp))
                SettingRow(
                    icon = Icons.Rounded.Devices,
                    title = "Signed-in devices (${viewModel.devices.size})",
                    subtitle = "See and sign out phones using your account",
                    onClick = { devicesOpen = true }
                )
            }

            Spacer(Modifier.height(12.dp))
            SectionCard {
                SettingRow(
                    icon = Icons.Rounded.LocationOn,
                    title = "Delivery pins",
                    subtitle = "Places you can order to",
                    onClick = onOpenLocations
                )
            }

            Spacer(Modifier.height(12.dp))
            SectionCard {
                when {
                    SessionStore.hasVendorMode -> SettingRow(
                        icon = Icons.Rounded.Storefront,
                        title = "Switch to vendor mode",
                        subtitle = "Take orders and manage your water shop",
                        onClick = onSwitchMode
                    )
                    applicationStatus == "Pending" -> SettingRow(
                        icon = Icons.Rounded.Storefront,
                        title = "Vendor application under review",
                        subtitle = "We'll notify you when your shop is approved.",
                        onClick = onBecomeVendor
                    )
                    else -> SettingRow(
                        icon = Icons.Rounded.Storefront,
                        title = if (applicationStatus == "Rejected") "Update your vendor application" else "Sell water on MajiLink",
                        subtitle = if (applicationStatus == "Rejected") "Your last application needs changes." else "Apply to deliver water to homes near your shop.",
                        onClick = onBecomeVendor
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            SectionCard {
                SettingRow(
                    icon = Icons.Rounded.SupportAgent,
                    title = "Help",
                    subtitle = "Call +254 700 000 001 or email hello@majilink.co.ke",
                    onClick = { dial(context, "+254700000001") }
                )
            }

            Spacer(Modifier.height(16.dp))
            OutlineAction(
                "Sign out",
                danger = true,
                icon = Icons.AutoMirrored.Rounded.Logout,
                loading = viewModel.busy,
                onClick = { signOutOpen = true },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    if (pinOpen) {
        PinDialog(viewModel, onDismiss = { pinOpen = false })
    }
    if (devicesOpen) {
        DevicesDialog(viewModel, onDismiss = { devicesOpen = false })
    }
    if (signOutOpen) {
        ConfirmDialog(
            title = "Sign out?",
            body = "You will need your password to sign in again on this phone.",
            confirmLabel = "Sign out",
            danger = true,
            onConfirm = { viewModel.logout() },
            onDismiss = { signOutOpen = false }
        )
    }
}

@Composable
private fun PinDialog(viewModel: CustomerViewModel, onDismiss: () -> Unit) {
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val needsPassword = SessionStore.pinSet
    val mismatch = confirmPin.length == 6 && confirmPin != newPin
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (needsPassword) "Change your PIN" else "Set a PIN") },
        text = {
            Column {
                LabeledField(
                    "New 6-digit PIN",
                    newPin,
                    { newPin = it.filter(Char::isDigit).take(6) },
                    keyboardType = KeyboardType.NumberPassword,
                    isPassword = true
                )
                Spacer(Modifier.height(8.dp))
                LabeledField(
                    "Repeat the PIN",
                    confirmPin,
                    { confirmPin = it.filter(Char::isDigit).take(6) },
                    keyboardType = KeyboardType.NumberPassword,
                    isPassword = true,
                    error = if (mismatch) "The PINs do not match." else null
                )
                if (needsPassword) {
                    Spacer(Modifier.height(8.dp))
                    LabeledField("Current password", password, { password = it }, isPassword = true)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = newPin.length == 6 && confirmPin == newPin && (!needsPassword || password.isNotBlank()) && !viewModel.busy,
                onClick = { viewModel.setPin(newPin, password.ifBlank { null }, onDone = onDismiss) }
            ) { Text("Save", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun DevicesDialog(viewModel: CustomerViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Signed-in devices") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (viewModel.devices.isEmpty()) Text("No devices on record.")
                viewModel.devices.forEach { device ->
                    val thisPhone = device.deviceUid == SessionStore.deviceUid
                    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Fingerprint.takeIf { device.pinSet } ?: Icons.Rounded.Devices, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                (device.deviceName ?: "Unknown device") + if (thisPhone) " (this phone)" else "",
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                device.lastUsedAt?.let { "Last used ${Formats.time(it)}" } ?: "Not used yet",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!thisPhone) {
                            TextButton(onClick = { viewModel.revokeDevice(device.id) }) { Text("Sign out") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

/** Icon-in-a-tile row used by the account screens' setting cards. */
@Composable
fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 6.dp)
    ) {
        Box(
            Modifier
                .size(40.dp)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = .12f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onClick != null) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
