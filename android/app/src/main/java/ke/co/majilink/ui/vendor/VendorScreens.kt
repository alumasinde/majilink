package ke.co.majilink.ui.vendor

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ke.co.majilink.data.ServerStore
import ke.co.majilink.data.SessionStore
import ke.co.majilink.data.api.OrderDto
import ke.co.majilink.data.api.VendorApplicationRequest
import ke.co.majilink.ui.components.ActionButton
import ke.co.majilink.ui.components.ConfirmDialog
import ke.co.majilink.ui.components.EmptyState
import ke.co.majilink.ui.components.Formats
import ke.co.majilink.ui.components.InfoNote
import ke.co.majilink.ui.components.LabeledField
import ke.co.majilink.ui.components.ListSkeleton
import ke.co.majilink.ui.components.LoadingPanel
import ke.co.majilink.ui.components.MajiMap
import ke.co.majilink.ui.components.MapMarker
import ke.co.majilink.ui.components.MapPoint
import ke.co.majilink.ui.components.MessageBanner
import ke.co.majilink.ui.components.OutlineAction
import ke.co.majilink.ui.components.PinPicker
import ke.co.majilink.ui.components.PollWhileResumed
import ke.co.majilink.ui.components.PrimaryButton
import ke.co.majilink.ui.components.ReasonDialog
import ke.co.majilink.ui.components.ScreenTopBar
import ke.co.majilink.ui.components.SectionCard
import ke.co.majilink.ui.components.SelectChip
import ke.co.majilink.ui.components.StatusChip
import ke.co.majilink.ui.components.formatCountdown
import ke.co.majilink.ui.components.rememberCountdown
import ke.co.majilink.ui.customer.SettingRow
import ke.co.majilink.ui.customer.dial
import ke.co.majilink.ui.customer.navigateTo
import ke.co.majilink.ui.theme.MajiPalette

private val DECLINE_REASONS = listOf(
    "Out of water right now",
    "Too far for me",
    "Closing for the day",
    "Already on another delivery"
)

private val CANCEL_REASONS = listOf(
    "Customer not reachable",
    "Customer asked me to cancel",
    "Vehicle or cart broke down",
    "Ran out of water"
)

private val TIME = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

// --- Home -------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VendorHomeScreen(
    viewModel: VendorViewModel,
    onOpenOrder: (Long) -> Unit,
    onApply: () -> Unit
) {
    val state = viewModel.state
    val application = state.application
    val approved = viewModel.approved

    LaunchedEffect(Unit) {
        viewModel.refresh()
        viewModel.loadWallet()
        viewModel.loadHistory()
    }
    // Orders are polled while this screen is visible, faster when online.
    PollWhileResumed(key = application?.id, intervalMs = { if (state.online) 8_000L else 30_000L }) {
        viewModel.pollOnce()
    }

    Scaffold(
        topBar = {
            ScreenTopBar(application?.businessName ?: "My shop", trailing = {
                if (approved) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (state.online) "Online" else "Offline",
                            fontWeight = FontWeight.SemiBold,
                            color = if (state.online) MajiPalette.Success else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = state.online,
                            enabled = !viewModel.busy,
                            onCheckedChange = { viewModel.setOnline(it) }
                        )
                    }
                }
            })
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = false,
            onRefresh = {
                viewModel.refresh()
                viewModel.loadOrders()
                viewModel.loadWallet()
                viewModel.loadHistory()
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                MessageBanner(viewModel.message) { viewModel.clearMessage() }

                if (state.loading && application == null) {
                    LoadingPanel("Loading your shop…")
                    return@Column
                }
                if (application == null) {
                    EmptyState(
                        "No shop yet",
                        "Apply to sell water on MajiLink. We review new shops within a day.",
                        icon = Icons.Rounded.Storefront
                    ) { PrimaryButton("Apply now", onClick = onApply) }
                    return@Column
                }

                ShopStatusNote(application.status, application.rejectionReason, state.online, onApply)

                if (approved) {
                    SectionCard {
                        Row {
                            Column(Modifier.weight(1f)) {
                                Text("Earned today", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(Formats.kes(state.wallet?.earnedToday), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                Text("This week", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(Formats.kes(state.wallet?.earnedWeek), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                val pending = state.orders.filter { it.status.name == "Pending" }
                val active = state.orders.filter { it.status.name != "Pending" }

                if (!state.ordersLoaded) {
                    ListSkeleton(rows = 2)
                } else if (state.orders.isEmpty()) {
                    EmptyState(
                        "No orders right now",
                        if (state.online) "Keep the app open. New orders ring on this phone."
                        else "Go online to start receiving orders.",
                        icon = Icons.Rounded.Inbox
                    )
                }

                if (pending.isNotEmpty()) {
                    SectionTitle("New requests (${pending.size})")
                    pending.forEach { order ->
                        PendingOrderCard(order, viewModel, onOpen = { onOpenOrder(order.id) })
                        Spacer(Modifier.height(10.dp))
                    }
                }
                if (active.isNotEmpty()) {
                    SectionTitle("In progress")
                    active.forEach { order ->
                        OrderRow(order, onClick = { onOpenOrder(order.id) })
                        Spacer(Modifier.height(10.dp))
                    }
                }
                if (state.history.isNotEmpty()) {
                    SectionTitle("Last 7 days")
                    state.history.take(10).forEach { order ->
                        OrderRow(order, onClick = { onOpenOrder(order.id) })
                        Spacer(Modifier.height(10.dp))
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ShopStatusNote(status: String, rejectionReason: String?, online: Boolean, onApply: () -> Unit) {
    when (status) {
        "Pending" -> InfoNote(
            "Your shop is under review. You can take orders once it is approved.",
            Modifier.padding(bottom = 12.dp),
            tone = MajiPalette.Warning
        )
        "Suspended" -> InfoNote(
            "Your shop is suspended, so customers can't find you. Finish any orders in progress and call support to resolve it.",
            Modifier.padding(bottom = 12.dp),
            tone = MajiPalette.Danger
        )
        "Rejected" -> SectionCard(Modifier.padding(bottom = 12.dp)) {
            Text("Application not approved", fontWeight = FontWeight.Bold, color = MajiPalette.Danger)
            rejectionReason?.let { Text(it, fontSize = 13.sp) }
            Spacer(Modifier.height(8.dp))
            ActionButton("Fix and resubmit", onClick = onApply)
        }
        "Approved" -> if (!online) InfoNote(
            "You're offline. Switch on at the top to receive orders.",
            Modifier.padding(bottom = 12.dp)
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
private fun PendingOrderCard(order: OrderDto, viewModel: VendorViewModel, onOpen: () -> Unit) {
    val remaining = rememberCountdown(order.expiresInSeconds)
    var declineOpen by remember { mutableStateOf(false) }
    SectionCard(Modifier.clickable(onClick = onOpen)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${order.quantity} × 20L", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    "${"%.1f".format(order.distanceKm)} km away · ${order.payment.method ?: "Cash"}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Formats.kes(order.total), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                remaining?.let {
                    Text(
                        if (it > 0) "Expires in ${formatCountdown(it)}" else "Expiring…",
                        fontSize = 12.sp,
                        color = if (it < 60) MajiPalette.Danger else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        order.note?.let {
            Spacer(Modifier.height(6.dp))
            Text("“$it”", fontSize = 13.sp)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionButton(
                "Accept",
                loading = viewModel.busy,
                enabled = remaining != 0,
                onClick = { viewModel.accept(order.id) },
                modifier = Modifier.weight(1f)
            )
            OutlineAction(
                "Decline",
                danger = true,
                enabled = !viewModel.busy,
                onClick = { declineOpen = true },
                modifier = Modifier.weight(1f)
            )
        }
    }
    if (declineOpen) {
        ReasonDialog(
            title = "Decline this order?",
            reasons = DECLINE_REASONS,
            confirmLabel = "Decline",
            onConfirm = { viewModel.decline(order.id, it) },
            onDismiss = { declineOpen = false },
            body = "The customer is told straight away so they can order elsewhere."
        )
    }
}

@Composable
private fun OrderRow(order: OrderDto, onClick: () -> Unit) {
    SectionCard(Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${order.quantity} × 20L · ${order.delivery.alias ?: order.customer.firstName}",
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "${order.orderNo} · ${Formats.time(order.requestedAt)}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                StatusChip(order.status.name)
                Spacer(Modifier.height(4.dp))
                Text(Formats.kes(order.total), fontWeight = FontWeight.Bold)
            }
        }
    }
}

// --- Order detail -------------------------------------------------------------

@Composable
fun VendorOrderScreen(viewModel: VendorViewModel, orderId: Long, onBack: () -> Unit) {
    val order = viewModel.selectedOrder?.takeIf { it.id == orderId }
    val context = LocalContext.current
    var declineOpen by remember { mutableStateOf(false) }
    var cancelOpen by remember { mutableStateOf(false) }
    var deliveredOpen by remember { mutableStateOf(false) }

    PollWhileResumed(key = orderId, intervalMs = { 10_000L }) {
        viewModel.loadOrder(orderId)
        viewModel.selectedOrder?.status?.isFinal != true
    }

    Scaffold(
        topBar = { ScreenTopBar(order?.orderNo ?: "Order", onBack = onBack) },
        bottomBar = {
            if (order != null) {
                val a = order.actions
                Column(Modifier.padding(16.dp)) {
                    when {
                        a.accept -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlineAction("Decline", danger = true, enabled = !viewModel.busy, onClick = { declineOpen = true }, modifier = Modifier.weight(1f))
                            ActionButton("Accept", loading = viewModel.busy, onClick = { viewModel.accept(order.id) }, modifier = Modifier.weight(1f))
                        }
                        a.onTheWay -> PrimaryButton("I'm on the way", icon = Icons.Rounded.Navigation, loading = viewModel.busy, onClick = { viewModel.markOnTheWay(order.id) })
                        a.delivered -> PrimaryButton("Mark delivered", loading = viewModel.busy, onClick = { deliveredOpen = true })
                    }
                    if (a.cancel) {
                        Spacer(Modifier.height(8.dp))
                        OutlineAction(
                            "Can't deliver? Cancel order",
                            danger = true,
                            enabled = !viewModel.busy,
                            onClick = { cancelOpen = true },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            MessageBanner(viewModel.message) { viewModel.clearMessage() }
            if (order == null) {
                LoadingPanel("Fetching order…")
                return@Column
            }

            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${order.quantity} × 20L jerrycans", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(
                            "For ${order.customer.firstName} · ${"%.1f".format(order.distanceKm)} km",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                    StatusChip(order.status.name)
                }
                if (order.status.name == "Pending") {
                    val remaining = rememberCountdown(order.expiresInSeconds)
                    remaining?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (it > 0) "Accept within ${formatCountdown(it)} or it expires." else "This request is expiring.",
                            color = if (it < 60) MajiPalette.Danger else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row {
                    Text("Water ${Formats.kes(order.unitPrice)} × ${order.quantity}", Modifier.weight(1f), fontSize = 13.sp)
                    Text("Delivery ${Formats.kes(order.deliveryFee)}", fontSize = 13.sp)
                }
                Text(Formats.kes(order.total), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                PaymentNote(order)
            }

            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text("Delivery", fontWeight = FontWeight.Bold)
                val lat = order.delivery.lat
                val lng = order.delivery.lng
                if (lat != null && lng != null) {
                    order.delivery.alias?.let { Text(it, fontSize = 13.sp) }
                    order.delivery.landmark?.let {
                        Text("Landmark: $it", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    MajiMap(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        cameraTarget = MapPoint(lat, lng),
                        cameraZoom = 15.0,
                        markers = listOf(
                            MapMarker(MapPoint(lat, lng), order.delivery.alias ?: "Customer"),
                            MapMarker(MapPoint(order.vendor.baseLat, order.vendor.baseLng), "Your shop")
                        )
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (order.actions.navigate) {
                            OutlineAction("Navigate", icon = Icons.Rounded.Navigation, onClick = { navigateTo(context, lat, lng) }, modifier = Modifier.weight(1f))
                        }
                        val phone = order.customer.phone
                        if (order.actions.callCustomer && phone != null) {
                            OutlineAction("Call", icon = Icons.Rounded.Call, onClick = { dial(context, phone) }, modifier = Modifier.weight(1f))
                        }
                    }
                } else {
                    Text(
                        "The exact pin and the customer's phone number appear once you accept.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                order.note?.let {
                    Spacer(Modifier.height(8.dp))
                    Text("Customer note: $it", fontSize = 13.sp)
                }
            }

            if (order.history.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                SectionCard {
                    Text("Timeline", fontWeight = FontWeight.Bold)
                    order.history.forEach { step ->
                        Row(Modifier.padding(vertical = 4.dp)) {
                            Text(step.status, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(Formats.time(step.createdAt), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        step.note?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (order != null && declineOpen) {
        ReasonDialog(
            title = "Decline this order?",
            reasons = DECLINE_REASONS,
            confirmLabel = "Decline",
            onConfirm = { viewModel.decline(order.id, it) },
            onDismiss = { declineOpen = false }
        )
    }
    if (order != null && cancelOpen) {
        ReasonDialog(
            title = "Cancel this delivery?",
            reasons = CANCEL_REASONS,
            confirmLabel = "Cancel order",
            onConfirm = { viewModel.cancel(order.id, it) },
            onDismiss = { cancelOpen = false },
            body = "Cancelling accepted orders hurts your rating. The customer is told the reason."
        )
    }
    if (order != null && deliveredOpen) {
        val cash = (order.payment.method ?: "Cash") == "Cash"
        ConfirmDialog(
            title = "Water delivered?",
            body = if (cash) "Confirm you collected ${Formats.kes(order.total)} in cash. The platform commission is taken from your wallet."
            else if (order.payment.status == "Paid") "The customer paid by M-Pesa. Your earnings go to your wallet."
            else "The M-Pesa payment hasn't come through yet. Only confirm if the customer has paid you another way.",
            confirmLabel = "Yes, delivered",
            onConfirm = { viewModel.markDelivered(order.id) },
            onDismiss = { deliveredOpen = false }
        )
    }
}

@Composable
private fun PaymentNote(order: OrderDto) {
    val method = order.payment.method ?: "Cash"
    val status = order.payment.status ?: "Unpaid"
    when {
        method == "Cash" && status != "Paid" -> InfoNote("Collect ${Formats.kes(order.total)} in cash at delivery.", tone = MajiPalette.Warning)
        status == "Paid" -> InfoNote("Paid by $method${order.payment.receipt?.let { " · $it" } ?: ""}. Don't collect cash.", tone = MajiPalette.Success)
        status == "Refund needed" || status == "Refunded" -> InfoNote("Payment $status.", tone = MajiPalette.Danger)
        else -> InfoNote("M-Pesa payment not received yet ($status). Don't hand over the water until it shows Paid.", tone = MajiPalette.Warning)
    }
}

// --- Wallet -------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VendorWalletScreen(viewModel: VendorViewModel) {
    val state = viewModel.state
    val wallet = state.wallet
    var amount by remember { mutableStateOf("") }
    var amountError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { viewModel.loadWallet() }

    Scaffold(topBar = { ScreenTopBar("Wallet") }) { padding ->
        PullToRefreshBox(
            isRefreshing = state.walletLoading && wallet != null,
            onRefresh = { viewModel.loadWallet() },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                MessageBanner(viewModel.message) { viewModel.clearMessage() }
                if (wallet == null) {
                    if (state.walletLoading) ListSkeleton(rows = 3)
                    return@Column
                }
                val negative = Formats.isNegative(wallet.balance)
                SectionCard {
                    Text("Wallet balance", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    Text(
                        Formats.kes(wallet.balance),
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (negative) MajiPalette.Danger else MaterialTheme.colorScheme.onSurface
                    )
                    if (negative) {
                        Spacer(Modifier.height(6.dp))
                        InfoNote(
                            "You owe this in commission on cash orders. It is taken from your next M-Pesa earnings; you can't request a payout until the balance is positive.",
                            tone = MajiPalette.Danger
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row {
                        Column(Modifier.weight(1f)) {
                            Text("Available to withdraw", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(Formats.kes(wallet.available), fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Payouts in review", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(Formats.kes(wallet.pendingPayouts), fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(12.dp))
                    val available = wallet.available.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO
                    LabeledField(
                        "Withdraw to M-Pesa (KES)",
                        amount,
                        {
                            amount = it.filter { ch -> ch.isDigit() || ch == '.' }.take(10)
                            amountError = null
                        },
                        keyboardType = KeyboardType.Decimal,
                        error = amountError
                    )
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton(
                        "Request payout",
                        enabled = available.signum() > 0 && amount.isNotBlank(),
                        loading = viewModel.busy,
                        icon = Icons.Rounded.AccountBalanceWallet,
                        onClick = {
                            val value = amount.toBigDecimalOrNull()
                            amountError = when {
                                value == null || value.signum() <= 0 -> "Enter an amount."
                                value > available -> "You can withdraw up to ${Formats.kes(wallet.available)}."
                                else -> null
                            }
                            if (amountError == null) {
                                viewModel.requestPayout(value!!.setScale(2, java.math.RoundingMode.DOWN).toPlainString(), onDone = { amount = "" })
                            }
                        }
                    )
                }

                Spacer(Modifier.height(12.dp))
                SectionCard {
                    Text("Payouts", fontWeight = FontWeight.Bold)
                    if (state.payouts.isEmpty()) {
                        Text("No payouts requested yet.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    state.payouts.forEach { payout ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(Formats.kes(payout.amount), fontWeight = FontWeight.SemiBold)
                                Text(
                                    Formats.time(payout.requestedAt) + (payout.mpesaReceipt?.let { " · $it" } ?: ""),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusChip(payout.status)
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                SectionCard {
                    Text("Transactions", fontWeight = FontWeight.Bold)
                    if (state.transactions.isEmpty()) {
                        Text("No transactions yet.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    state.transactions.take(30).forEach { tx ->
                        val debit = Formats.isNegative(tx.amount)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(tx.note ?: tx.type, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(
                                    "${tx.type} · ${Formats.time(tx.createdAt)}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                (if (debit) "" else "+") + Formats.kes(tx.amount),
                                fontWeight = FontWeight.Bold,
                                color = if (debit) MajiPalette.Danger else MajiPalette.Success
                            )
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// --- Shop ---------------------------------------------------------------------

@Composable
fun VendorShopScreen(viewModel: VendorViewModel, onApply: () -> Unit) {
    val application = viewModel.state.application
    val maxRadius = ServerStore.config?.limits?.maxRadiusKm ?: 5

    if (application == null) {
        Scaffold(topBar = { ScreenTopBar("My shop") }) { padding ->
            Box(Modifier.padding(padding)) {
                if (viewModel.state.loading) LoadingPanel()
                else EmptyState("No shop yet", "Apply to start selling water.", icon = Icons.Rounded.Storefront) {
                    PrimaryButton("Apply now", onClick = onApply)
                }
            }
        }
        return
    }

    val key = application.id to application.status
    var price by remember(key) { mutableStateOf(application.pricePer20l) }
    var radius by remember(key) { mutableStateOf(application.deliveryRadiusKm) }
    var opens by remember(key) { mutableStateOf(Formats.hour(application.opensAt).orEmpty()) }
    var closes by remember(key) { mutableStateOf(Formats.hour(application.closesAt).orEmpty()) }
    var note by remember(key) { mutableStateOf(application.baseNote.orEmpty()) }
    var payoutPhone by remember(key) { mutableStateOf(application.payoutPhone.orEmpty()) }
    var lat by remember(key) { mutableStateOf(application.baseLat) }
    var lng by remember(key) { mutableStateOf(application.baseLng) }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var confirmMove by remember { mutableStateOf(false) }
    val pinMoved = kotlin.math.abs(lat - application.baseLat) > 0.00001 || kotlin.math.abs(lng - application.baseLng) > 0.00001

    fun body(): Map<String, Any?> = buildMap {
        put("price_per_20l", price.toDouble())
        put("delivery_radius_km", radius.toDouble())
        if (opens.isNotBlank()) put("opens_at", opens)
        if (closes.isNotBlank()) put("closes_at", closes)
        put("base_note", note.trim())
        if (payoutPhone.isNotBlank()) put("payout_phone", payoutPhone.trim())
        if (pinMoved) {
            put("base_lat", lat)
            put("base_lng", lng)
        }
    }

    fun validate(): Boolean {
        val e = mutableMapOf<String, String>()
        val p = price.toDoubleOrNull()
        if (p == null || p < 1 || p > 10_000) e["price"] = "Enter a price between 1 and 10,000."
        val r = radius.toDoubleOrNull()
        if (r == null || r < 0.5 || r > maxRadius) e["radius"] = "Between 0.5 and $maxRadius km."
        if (opens.isNotBlank() && !TIME.matches(opens)) e["opens"] = "Use 24-hour time, e.g. 07:00."
        if (closes.isNotBlank() && !TIME.matches(closes)) e["closes"] = "Use 24-hour time, e.g. 19:00."
        errors = e
        return e.isEmpty()
    }

    Scaffold(topBar = { ScreenTopBar("My shop") }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            MessageBanner(viewModel.message) { viewModel.clearMessage() }
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(application.businessName, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(application.waterSource, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                    StatusChip(application.status)
                }
            }
            if (application.status == "Rejected") {
                Spacer(Modifier.height(12.dp))
                ActionButton("Fix and resubmit application", onClick = onApply, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text("Prices and area", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                LabeledField("Price per 20L (KES)", price, { price = it.filter { c -> c.isDigit() || c == '.' } }, keyboardType = KeyboardType.Decimal, error = errors["price"])
                Spacer(Modifier.height(8.dp))
                LabeledField("Delivery radius (km, max $maxRadius)", radius, { radius = it.filter { c -> c.isDigit() || c == '.' } }, keyboardType = KeyboardType.Decimal, error = errors["radius"])
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabeledField("Opens", opens, { opens = it.take(5) }, Modifier.weight(1f), placeholder = "07:00", error = errors["opens"])
                    LabeledField("Closes", closes, { closes = it.take(5) }, Modifier.weight(1f), placeholder = "19:00", error = errors["closes"])
                }
                Spacer(Modifier.height(8.dp))
                LabeledField("M-Pesa number for payouts", payoutPhone, { payoutPhone = it.take(15) }, keyboardType = KeyboardType.Phone)
            }
            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text("Shop location", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                PinPicker(lat = lat, lng = lng, label = application.businessName, onPick = { a, b ->
                    lat = a
                    lng = b
                })
                if (pinMoved) {
                    Spacer(Modifier.height(8.dp))
                    InfoNote("Moving your shop pin sends the shop back for review and takes you offline until it's approved.", tone = MajiPalette.Warning)
                }
                Spacer(Modifier.height(8.dp))
                LabeledField("Landmark", note, { note = it.take(255) }, placeholder = "Next to the stage")
            }
            Spacer(Modifier.height(16.dp))
            PrimaryButton(
                "Save changes",
                loading = viewModel.busy,
                onClick = {
                    if (validate()) {
                        if (pinMoved) confirmMove = true else viewModel.updateShop(body())
                    }
                }
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmMove) {
        ConfirmDialog(
            title = "Move your shop pin?",
            body = "Your shop goes back for review and you'll be offline until it's approved again. Price and hour changes are saved straight away.",
            confirmLabel = "Move and save",
            onConfirm = { viewModel.updateShop(body()) },
            onDismiss = { confirmMove = false }
        )
    }
}

// --- Account ------------------------------------------------------------------

@Composable
fun VendorAccountScreen(viewModel: VendorViewModel, onSwitchMode: () -> Unit) {
    val user = SessionStore.user()
    val application = viewModel.state.application
    val context = LocalContext.current
    var signOutOpen by remember { mutableStateOf(false) }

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
                SettingRow(
                    icon = Icons.Rounded.Person,
                    title = "${user?.firstName.orEmpty()} ${user?.lastName.orEmpty()}".trim().ifBlank { "Vendor" },
                    subtitle = listOfNotNull(user?.phone, application?.let { "${it.businessName} · ${it.status}" }).joinToString(" · ")
                )
            }
            Spacer(Modifier.height(12.dp))
            SectionCard {
                SettingRow(
                    icon = Icons.Rounded.SwapHoriz,
                    title = "Switch to customer mode",
                    subtitle = if (viewModel.state.online) "You'll go offline first, so you don't miss orders." else "Order water for yourself",
                    onClick = {
                        if (viewModel.state.online) viewModel.setOnline(false)
                        onSwitchMode()
                    }
                )
                Spacer(Modifier.height(6.dp))
                SettingRow(
                    icon = Icons.Rounded.SupportAgent,
                    title = "Vendor support",
                    subtitle = "Call +254 700 000 001",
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
        }
    }

    if (signOutOpen) {
        ConfirmDialog(
            title = "Sign out?",
            body = if (viewModel.state.online) "You'll be set offline and stop receiving orders." else "You will need your password to sign in again.",
            confirmLabel = "Sign out",
            danger = true,
            onConfirm = { viewModel.logout() },
            onDismiss = { signOutOpen = false }
        )
    }
}

// --- Application form ---------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VendorApplyScreen(viewModel: VendorViewModel, onBack: () -> Unit) {
    val existing = viewModel.state.application
    val sources = viewModel.waterSources
    val maxRadius = ServerStore.config?.limits?.maxRadiusKm ?: 5

    var name by remember(existing?.id) { mutableStateOf(existing?.businessName.orEmpty()) }
    var sourceId by remember(sources) { mutableStateOf(sources.firstOrNull { it.name == existing?.waterSource }?.id) }
    var price by remember(existing?.id) { mutableStateOf(existing?.pricePer20l?.takeIf { existing.id > 0 } ?: "") }
    var radius by remember(existing?.id) { mutableStateOf(existing?.deliveryRadiusKm?.takeIf { existing.id > 0 } ?: "3") }
    var lat by remember(existing?.id) { mutableStateOf(existing?.baseLat?.takeIf { it != 0.0 }) }
    var lng by remember(existing?.id) { mutableStateOf(existing?.baseLng?.takeIf { it != 0.0 }) }
    var note by remember(existing?.id) { mutableStateOf(existing?.baseNote.orEmpty()) }
    var opens by remember(existing?.id) { mutableStateOf(Formats.hour(existing?.opensAt) ?: "07:00") }
    var closes by remember(existing?.id) { mutableStateOf(Formats.hour(existing?.closesAt) ?: "19:00") }
    var phone by remember(existing?.id) { mutableStateOf(existing?.payoutPhone ?: SessionStore.user()?.phone.orEmpty()) }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    Scaffold(topBar = { ScreenTopBar("Sell water on MajiLink", onBack = onBack) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            MessageBanner(viewModel.message) { viewModel.clearMessage() }

            when (existing?.status) {
                "Pending", "Approved", "Suspended" -> {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(existing.businessName, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                            StatusChip(existing.status)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            when (existing.status) {
                                "Pending" -> "We're reviewing your shop. You'll get a notification when it's approved; vendor mode then appears in your account."
                                "Approved" -> "Your shop is approved. Switch to vendor mode from your account."
                                else -> "Your shop is suspended. Call support on +254 700 000 001."
                            },
                            fontSize = 14.sp
                        )
                    }
                    return@Column
                }
                "Rejected" -> InfoNote(
                    "Your last application was not approved" + (existing.rejectionReason?.let { ": $it" } ?: ".") + " Update the details and send it again.",
                    Modifier.padding(bottom = 12.dp),
                    tone = MajiPalette.Danger
                )
            }

            SectionCard {
                Text("Your shop", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                LabeledField("Business name", name, { name = it.take(120) }, error = errors["name"])
                Spacer(Modifier.height(10.dp))
                Text("Water source", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                if (sources.isEmpty()) Text("Loading options…", fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sources.forEach { source ->
                        SelectChip(source.name, selected = sourceId == source.id, onClick = { sourceId = source.id })
                    }
                }
                errors["source"]?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabeledField("Price per 20L", price, { price = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.weight(1f), keyboardType = KeyboardType.Decimal, placeholder = "50", error = errors["price"])
                    LabeledField("Radius (km)", radius, { radius = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.weight(1f), keyboardType = KeyboardType.Decimal, error = errors["radius"])
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabeledField("Opens", opens, { opens = it.take(5) }, Modifier.weight(1f), error = errors["opens"])
                    LabeledField("Closes", closes, { closes = it.take(5) }, Modifier.weight(1f), error = errors["closes"])
                }
                Spacer(Modifier.height(8.dp))
                LabeledField("M-Pesa number for payouts", phone, { phone = it.take(15) }, keyboardType = KeyboardType.Phone, error = errors["phone"])
            }
            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text("Where is your shop?", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                PinPicker(lat = lat, lng = lng, label = name.ifBlank { "My shop" }, onPick = { a, b ->
                    lat = a
                    lng = b
                })
                errors["pin"]?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                Spacer(Modifier.height(8.dp))
                LabeledField("Landmark (optional)", note, { note = it.take(255) }, placeholder = "Behind Total petrol station")
            }
            Spacer(Modifier.height(16.dp))
            PrimaryButton(
                if (existing?.status == "Rejected") "Resubmit application" else "Send application",
                loading = viewModel.busy,
                onClick = {
                    val e = mutableMapOf<String, String>()
                    if (name.trim().length < 3) e["name"] = "At least 3 characters."
                    if (sourceId == null) e["source"] = "Choose where your water comes from."
                    val p = price.toDoubleOrNull()
                    if (p == null || p < 1 || p > 10_000) e["price"] = "1 – 10,000"
                    val r = radius.toDoubleOrNull()
                    if (r == null || r < 0.5 || r > maxRadius) e["radius"] = "0.5 – $maxRadius"
                    if (opens.isNotBlank() && !TIME.matches(opens)) e["opens"] = "e.g. 07:00"
                    if (closes.isNotBlank() && !TIME.matches(closes)) e["closes"] = "e.g. 19:00"
                    if (phone.filter(Char::isDigit).length < 9) e["phone"] = "Enter your M-Pesa number."
                    if (lat == null || lng == null) e["pin"] = "Drop a pin on your shop."
                    errors = e
                    if (e.isEmpty()) {
                        viewModel.applyAsVendor(
                            VendorApplicationRequest(
                                businessName = name.trim(),
                                waterSourceId = sourceId!!,
                                pricePer20l = p!!,
                                deliveryRadiusKm = r!!,
                                baseLat = lat!!,
                                baseLng = lng!!,
                                baseNote = note.trim().ifBlank { null },
                                opensAt = opens.ifBlank { null },
                                closesAt = closes.ifBlank { null },
                                payoutPhone = phone.trim()
                            ),
                            onDone = {}
                        )
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "After approval you can switch between ordering water and running your shop from the Account tab.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
