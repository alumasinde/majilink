package ke.co.majilink.ui.customer

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import ke.co.majilink.data.ServerStore
import ke.co.majilink.data.SessionStore
import ke.co.majilink.data.api.OrderDto
import ke.co.majilink.ui.components.Formats
import ke.co.majilink.ui.components.InfoNote
import ke.co.majilink.ui.components.JerrycanStepper
import ke.co.majilink.ui.components.LabeledField
import ke.co.majilink.ui.components.LoadingPanel
import ke.co.majilink.ui.components.MajiMap
import ke.co.majilink.ui.components.MapMarker
import ke.co.majilink.ui.components.MapPoint
import ke.co.majilink.ui.components.MessageBanner
import ke.co.majilink.ui.components.OutlineAction
import ke.co.majilink.ui.components.PollWhileResumed
import ke.co.majilink.ui.components.PriceLine
import ke.co.majilink.ui.components.PrimaryButton
import ke.co.majilink.ui.components.ReasonDialog
import ke.co.majilink.ui.components.ScreenTopBar
import ke.co.majilink.ui.components.SectionCard
import ke.co.majilink.ui.components.SelectChip
import ke.co.majilink.ui.components.SkeletonBlock
import ke.co.majilink.ui.components.StarRatingInput
import ke.co.majilink.ui.components.StatusChip
import ke.co.majilink.ui.components.formatCountdown
import ke.co.majilink.ui.components.rememberCountdown
import ke.co.majilink.ui.theme.MajiPalette

/** Order sheet for one vendor: pin, quantity, payment, then a single confirm. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VendorOrderScreen(
    viewModel: CustomerViewModel,
    vendorId: Long,
    onPlaced: (Long) -> Unit,
    onOpenLocations: () -> Unit,
    onBack: () -> Unit
) {
    val limits = ServerStore.config?.limits
    val minQty = limits?.minQuantity ?: 1
    val maxQty = limits?.maxQuantity ?: 20
    var quantity by remember { mutableIntStateOf(2.coerceIn(minQty, maxQty)) }
    var note by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("Cash") }
    var mpesaPhone by remember { mutableStateOf(SessionStore.user()?.phone.orEmpty()) }
    val vendor = viewModel.vendorDetail?.takeIf { it.id == vendorId }
    val quote = viewModel.quote
    val location = viewModel.selectedLocation

    LaunchedEffect(vendorId) { viewModel.openVendor(vendorId) }
    LaunchedEffect(vendorId, location?.id, quantity) {
        if (location != null) viewModel.requestQuote(vendorId, location.id, quantity)
    }

    Scaffold(
        topBar = { ScreenTopBar(vendor?.businessName ?: "Order water", onBack = onBack) },
        bottomBar = {
            Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Total", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (quote == null || viewModel.quoteLoading) {
                            SkeletonBlock(Modifier.width(90.dp).height(22.dp))
                        } else {
                            Text(Formats.kes(quote.total), fontWeight = FontWeight.Bold, fontSize = 22.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton(
                        text = when {
                            viewModel.busy -> "Placing order…"
                            method == "M-Pesa" -> "Order and pay with M-Pesa"
                            else -> "Order, pay cash on delivery"
                        },
                        enabled = location != null && quote != null && !viewModel.quoteLoading &&
                            (method == "Cash" || mpesaPhone.isNotBlank()),
                        loading = viewModel.busy,
                        onClick = {
                            location?.let { pin ->
                                viewModel.placeOrder(vendorId, pin.id, quantity, note, method, mpesaPhone) { order ->
                                    onPlaced(order.id)
                                }
                            }
                        }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            MessageBanner(viewModel.message) { viewModel.clearMessage() }

            SectionCard {
                if (vendor == null) {
                    SkeletonBlock(Modifier.fillMaxWidth(0.6f).height(18.dp))
                    Spacer(Modifier.height(8.dp))
                    SkeletonBlock(Modifier.fillMaxWidth(0.8f).height(12.dp))
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(vendor.businessName, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text(
                                vendor.waterSource,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        RatingBadge(vendor.avgRating, vendor.ratingCount)
                    }
                    Spacer(Modifier.height(6.dp))
                    val hours = listOfNotNull(Formats.hour(vendor.opensAt), Formats.hour(vendor.closesAt))
                    Text(
                        buildString {
                            append("${Formats.kes(vendor.pricePer20l)} per 20L")
                            if (hours.size == 2) append(" · Open ${hours[0]}–${hours[1]}")
                        },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!vendor.isOnline) {
                        Spacer(Modifier.height(8.dp))
                        InfoNote(
                            "This vendor just went offline. Your order may not be accepted; pick another vendor if it expires.",
                            tone = MajiPalette.Warning
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            SectionCard {
                SectionTitle("Deliver to", Icons.Rounded.LocationOn)
                Spacer(Modifier.height(8.dp))
                if (viewModel.locations.isEmpty()) {
                    InfoNote("Save a delivery pin first so the vendor knows where to bring the water.")
                    Spacer(Modifier.height(10.dp))
                    OutlineAction("Add a pin", onClick = onOpenLocations)
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        viewModel.locations.forEach { pin ->
                            SelectChip(pin.alias, selected = pin.id == location?.id, onClick = { viewModel.selectLocation(pin.id) })
                        }
                    }
                    location?.landmarkNote?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            SectionCard {
                Text("How many 20L jerrycans?", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    JerrycanStepper(quantity = quantity, onChange = { quantity = it }, min = minQty, max = maxQty)
                }
            }

            Spacer(Modifier.height(14.dp))
            SectionCard {
                SectionTitle("Payment", Icons.Rounded.Payments)
                Spacer(Modifier.height(8.dp))
                PaymentOption(
                    title = "Cash on delivery",
                    body = "Pay the vendor at your gate.",
                    selected = method == "Cash",
                    onClick = { method = "Cash" }
                )
                Spacer(Modifier.height(8.dp))
                PaymentOption(
                    title = "M-Pesa",
                    body = "We send a prompt to your phone right after you order.",
                    selected = method == "M-Pesa",
                    onClick = { method = "M-Pesa" }
                )
                if (method == "M-Pesa") {
                    Spacer(Modifier.height(10.dp))
                    LabeledField(
                        "M-Pesa number",
                        mpesaPhone,
                        { mpesaPhone = it.filter { ch -> ch.isDigit() || ch == '+' }.take(13) },
                        keyboardType = KeyboardType.Phone,
                        leadingIcon = Icons.Rounded.PhoneAndroid,
                        placeholder = "07XX XXX XXX"
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            SectionCard {
                LabeledField(
                    "Note for the vendor (optional)",
                    note,
                    { note = it.take(255) },
                    placeholder = "Gate code, which floor, call when outside…",
                    singleLine = false
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                if (quote != null) {
                    PriceLine("Water (${quote.quantity} × ${Formats.kes(quote.unitPrice)})", Formats.kes(quote.subtotal))
                    PriceLine("Delivery (${"%.1f".format(quote.distanceKm)} km)", Formats.kes(quote.deliveryFee))
                    PriceLine("Total", Formats.kes(quote.total), emphasise = true)
                } else if (location != null) {
                    SkeletonBlock(Modifier.fillMaxWidth().height(14.dp))
                    Spacer(Modifier.height(8.dp))
                    SkeletonBlock(Modifier.fillMaxWidth(0.7f).height(14.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PaymentOption(title: String, body: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = .4f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(20.dp)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        CircleShape
                    )
            ) {
                if (selected) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, fontWeight = FontWeight.Bold)
                Text(body, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, icon: ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun RatingBadge(avg: Double, count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Star, contentDescription = null, tint = MajiPalette.Warning, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(3.dp))
        Text(
            if (count == 0) "New" else "${"%.1f".format(avg)} ($count)",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private val CANCEL_REASONS = listOf("Ordered by mistake", "Found water elsewhere", "Taking too long", "Wrong pin or quantity")

/** What each status means for the customer, in one line. */
private fun statusExplainer(order: OrderDto): String = when (order.status.name) {
    "Pending" -> "Waiting for ${order.vendor.businessName} to accept your order."
    "Accepted" -> "${order.vendor.businessName} accepted and is preparing your water."
    "On the way" -> "Your water is on the way to ${order.delivery.alias ?: "your pin"}."
    "Delivered" -> "Delivered ${Formats.time(order.deliveredAt)}. Enjoy your water!"
    "Declined" -> "The vendor could not take this order. Pick another vendor nearby."
    "Expired" -> "The vendor did not respond in time. Pick another vendor nearby."
    "Cancelled" -> "This order was cancelled."
    else -> order.status.name
}

@Composable
fun TrackingScreen(
    viewModel: CustomerViewModel,
    orderId: Long,
    onReorder: (Long) -> Unit,
    onBack: () -> Unit
) {
    val order = viewModel.tracking?.takeIf { it.id == orderId }
    val context = LocalContext.current
    var ratingOpen by remember { mutableStateOf(false) }
    var cancelOpen by remember { mutableStateOf(false) }
    var payOpen by remember { mutableStateOf(false) }

    LaunchedEffect(orderId) { viewModel.openOrder(orderId) }
    // Live updates: every 10s while the order is open, every 4s while an M-Pesa
    // prompt is out; stops once the order is final and the payment has settled.
    PollWhileResumed(
        key = orderId,
        intervalMs = { if (viewModel.isAwaitingPayment) 4_000L else 10_000L }
    ) {
        val current = viewModel.tracking?.takeIf { it.id == orderId }
        if (current != null && current.status.isFinal && !viewModel.isAwaitingPayment) return@PollWhileResumed false
        viewModel.refreshOrder(orderId)
        true
    }

    Scaffold(
        topBar = { ScreenTopBar(order?.orderNo ?: "Order", onBack = onBack) }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            MessageBanner(viewModel.message) { viewModel.clearMessage() }
            if (order == null) {
                LoadingPanel(if (viewModel.trackingLoading) "Fetching your order…" else "Order not found.")
                return@Column
            }

            StatusHero(order)

            if (!order.status.isFinal || order.status.name == "Delivered") {
                Spacer(Modifier.height(14.dp))
                ProgressCard(order)
            }

            Spacer(Modifier.height(14.dp))
            PaymentCard(
                order = order,
                awaiting = viewModel.awaitingPaymentFor == order.id,
                busy = viewModel.busy,
                onPay = { payOpen = true }
            )

            val delivery = order.delivery
            if (delivery.lat != null && delivery.lng != null) {
                Spacer(Modifier.height(14.dp))
                MajiMap(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    cameraTarget = MapPoint(delivery.lat, delivery.lng),
                    cameraZoom = 14.0,
                    markers = listOf(
                        MapMarker(MapPoint(delivery.lat, delivery.lng), delivery.alias ?: "Your gate"),
                        MapMarker(MapPoint(order.vendor.baseLat, order.vendor.baseLng), order.vendor.businessName)
                    )
                )
            }

            Spacer(Modifier.height(14.dp))
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(order.vendor.businessName, fontWeight = FontWeight.Bold)
                        Text(
                            "${order.quantity} × 20L · ${Formats.kes(order.total)}",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val phone = order.vendor.phone
                    if (phone != null && order.actions.callVendor) {
                        OutlineAction("Call", icon = Icons.Rounded.Call, onClick = { dial(context, phone) })
                    }
                }
                order.note?.let {
                    Spacer(Modifier.height(6.dp))
                    Text("Your note: $it", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (order.actions.rate) {
                    PrimaryButton("Rate this delivery", icon = Icons.Rounded.Star, onClick = { ratingOpen = true })
                }
                order.rating?.let { rating ->
                    InfoNote("You rated this delivery ${rating.stars}/5${rating.comment?.let { ": \"$it\"" } ?: "."}")
                }
                if (order.status.isFinal) {
                    OutlineAction(
                        if (order.status.name == "Delivered") "Order again from ${order.vendor.businessName}" else "Choose a vendor",
                        icon = Icons.Rounded.Replay,
                        onClick = { onReorder(order.vendor.id) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (order.actions.cancel) {
                    OutlineAction(
                        "Cancel order",
                        danger = true,
                        loading = viewModel.busy,
                        onClick = { cancelOpen = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (order.history.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                SectionCard {
                    Text("Timeline", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    order.history.forEach { step ->
                        Row(Modifier.padding(vertical = 4.dp)) {
                            Text(step.status, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(
                                Formats.time(step.createdAt),
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        step.note?.takeIf { it.isNotBlank() && it != "Order placed" }?.let {
                            Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (ratingOpen) {
        RatingDialog(
            onSubmit = { stars, comment -> viewModel.rateOrder(orderId, stars, comment) },
            onDismiss = { ratingOpen = false }
        )
    }
    if (cancelOpen) {
        ReasonDialog(
            title = "Cancel this order?",
            body = if (order?.payment?.status == "Paid") "Your M-Pesa payment will be refunded." else null,
            reasons = CANCEL_REASONS,
            confirmLabel = "Cancel order",
            onConfirm = { viewModel.cancelOrder(orderId, it) },
            onDismiss = { cancelOpen = false }
        )
    }
    if (payOpen) {
        MpesaPromptDialog(
            onSend = { phone -> viewModel.payWithMpesa(orderId, phone) },
            onDismiss = { payOpen = false }
        )
    }
}

@Composable
private fun StatusHero(order: OrderDto) {
    val countdown = rememberCountdown(order.expiresInSeconds.takeIf { order.status.name == "Pending" })
    val tone = when (order.status.name) {
        "Delivered" -> MajiPalette.Success
        "Cancelled", "Declined", "Expired" -> MajiPalette.Danger
        else -> MaterialTheme.colorScheme.primary
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = tone.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, tone.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(order.status.name, fontWeight = FontWeight.Bold, fontSize = 24.sp, modifier = Modifier.weight(1f))
                if (!order.status.isFinal) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = tone)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(statusExplainer(order), fontSize = 14.sp)
            if (countdown != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Vendor has ${formatCountdown(countdown)} to respond",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tone
                )
            }
        }
    }
}

@Composable
private fun ProgressCard(order: OrderDto) {
    val steps = listOf("Pending" to "Order placed", "Accepted" to "Accepted", "On the way" to "On the way", "Delivered" to "Delivered")
    val currentIndex = steps.indexOfFirst { it.first == order.status.name }
    SectionCard {
        steps.forEachIndexed { index, (_, label) ->
            val done = currentIndex >= 0 && index <= currentIndex
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 5.dp)) {
                Box(
                    Modifier
                        .size(22.dp)
                        .background(
                            if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = .25f),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (done) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    label,
                    fontWeight = if (index == currentIndex) FontWeight.Bold else FontWeight.Normal,
                    color = if (done) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PaymentCard(order: OrderDto, awaiting: Boolean, busy: Boolean, onPay: () -> Unit) {
    val method = order.payment.method ?: "Cash"
    val status = order.payment.status ?: "Unpaid"
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Payment · $method", Icons.Rounded.Payments)
            Spacer(Modifier.weight(1f))
            StatusChip(status)
        }
        Spacer(Modifier.height(8.dp))
        when {
            awaiting -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Waiting for you to confirm on your phone…", fontSize = 14.sp)
            }
            status == "Paid" -> Text(
                "Paid ${Formats.kes(order.total)}" + (order.payment.receipt?.let { " · Receipt $it" } ?: ""),
                fontSize = 14.sp
            )
            status == "Refunded" -> Text("Refunded to your M-Pesa.", fontSize = 14.sp)
            method == "Cash" -> Text("Pay ${Formats.kes(order.total)} in cash when the water arrives.", fontSize = 14.sp)
            status == "Failed" -> Text(
                "The last M-Pesa attempt did not go through.",
                fontSize = 14.sp,
                color = MajiPalette.Danger
            )
            else -> Text("Not paid yet.", fontSize = 14.sp)
        }
        if (order.actions.payMpesa && !awaiting) {
            Spacer(Modifier.height(10.dp))
            PrimaryButton(
                if (status == "Failed") "Try M-Pesa again" else "Pay ${Formats.kes(order.total)} with M-Pesa",
                loading = busy,
                onClick = onPay
            )
        }
    }
}

@Composable
private fun MpesaPromptDialog(onSend: (String) -> Unit, onDismiss: () -> Unit) {
    var phone by remember { mutableStateOf(SessionStore.user()?.phone.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pay with M-Pesa") },
        text = {
            Column {
                Text(
                    "We'll send a payment prompt to this number. Enter your M-Pesa PIN on the phone to finish.",
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it.filter { ch -> ch.isDigit() || ch == '+' }.take(13) },
                    label = { Text("M-Pesa number") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(enabled = phone.length >= 10, onClick = {
                onSend(phone)
                onDismiss()
            }) { Text("Send prompt", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun RatingDialog(onSubmit: (Int, String) -> Unit, onDismiss: () -> Unit) {
    var stars by remember { mutableIntStateOf(5) }
    var comment by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("How was your delivery?") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                StarRatingInput(stars) { stars = it }
                Text(
                    listOf("", "Poor", "Fair", "Good", "Great", "Excellent")[stars],
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it.take(255) },
                    label = { Text("Tell your neighbours (optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSubmit(stars, comment)
                onDismiss()
            }) { Text("Submit", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Later") } }
    )
}

internal fun dial(context: Context, phone: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
    } catch (e: ActivityNotFoundException) {
        // No dialer (tablet): nothing to open.
    }
}

/** Opens turn-by-turn navigation, falling back to any map app. */
internal fun navigateTo(context: Context, lat: Double, lng: Double) {
    val google = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$lat,$lng"))
    try {
        context.startActivity(google)
    } catch (e: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lng?q=$lat,$lng")))
        } catch (ignored: ActivityNotFoundException) {
        }
    }
}
