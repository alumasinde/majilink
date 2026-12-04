package ke.co.majilink.ui.customer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ke.co.majilink.data.api.OrderDto
import ke.co.majilink.data.api.VendorSummaryDto
import ke.co.majilink.ui.components.ActionButton
import ke.co.majilink.ui.components.EmptyState
import ke.co.majilink.ui.components.Formats
import ke.co.majilink.ui.components.MessageBanner
import ke.co.majilink.ui.components.PollWhileResumed
import ke.co.majilink.ui.components.ListSkeleton
import ke.co.majilink.ui.components.OfflineBanner
import ke.co.majilink.ui.components.OutlineAction
import ke.co.majilink.ui.components.PrimaryButton
import ke.co.majilink.ui.components.SectionCard
import ke.co.majilink.ui.components.SkeletonBlock
import ke.co.majilink.ui.components.StatusChip
import ke.co.majilink.ui.theme.MajiPalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerHomeScreen(
    viewModel: CustomerViewModel,
    onOpenVendor: (Long) -> Unit,
    onTrackOrder: (Long) -> Unit,
    onOpenLocations: () -> Unit
) {
    val home = viewModel.home
    val locations = viewModel.locations
    var pinMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.loadLocations(selectDefault = false) }
    // Keeps the active-order card current while the customer browses.
    PollWhileResumed(key = Unit, intervalMs = { 20_000L }) {
        viewModel.loadActiveOrder()
        true
    }

    Scaffold { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            HomeHeader(
                alias = viewModel.selectedLocation?.alias,
                hasPins = locations.isNotEmpty(),
                menuOpen = pinMenuOpen,
                onMenuChange = { pinMenuOpen = it },
                onOpenLocations = onOpenLocations,
                locations = locations,
                onSelect = { viewModel.selectLocation(it) }
            )
            OfflineBanner(home.offline)
            Box(Modifier.padding(horizontal = 16.dp)) {
                MessageBanner(viewModel.message) { viewModel.clearMessage() }
            }
            AnimatedVisibility(
                visible = home.loading && home.vendors.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            }

            PullToRefreshBox(
                isRefreshing = home.loading && home.vendors.isNotEmpty(),
                onRefresh = { viewModel.reloadVendors() },
                modifier = Modifier.fillMaxSize()
            ) {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    MeterCard(
                        order = home.activeOrder,
                        activeCount = home.activeCount,
                        loading = home.loading && home.activeOrder == null,
                        onTrack = { home.activeOrder?.let { onTrackOrder(it.id) } }
                    )
                }
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Vendors near you", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        RadiusPicker(
                            radiusKm = home.radiusKm,
                            maxRadiusKm = home.maxRadiusKm,
                            onPick = { viewModel.setRadius(it) }
                        )
                    }
                }
                if (home.loading && home.vendors.isEmpty()) {
                    item { ListSkeleton(rows = 3) }
                }
                if (!home.loading && viewModel.locationsLoaded && locations.isEmpty()) {
                    item {
                        EmptyState(
                            title = "Pin your delivery spot",
                            body = "Vendors are matched around a saved pin. Add one to see who delivers to your area.",
                            icon = Icons.Rounded.MyLocation
                        ) {
                            PrimaryButton(
                                "Add a pin",
                                icon = Icons.Rounded.MyLocation,
                                onClick = onOpenLocations
                            )
                        }
                    }
                }
                if (!home.loading && locations.isNotEmpty() && home.vendors.isEmpty()) {
                    item {
                        EmptyState(
                            title = "No vendors within ${home.radiusKm.toInt()} km",
                            body = "New vendors join often. Widen the radius or refresh the list.",
                            icon = Icons.Rounded.LocationOn
                        ) {
                            Column(
                                Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (home.radiusKm < home.maxRadiusKm) {
                                    PrimaryButton(
                                        "Search within ${minOf(home.radiusKm + 2.0, home.maxRadiusKm).toInt()} km",
                                        icon = Icons.Rounded.MyLocation,
                                        onClick = { viewModel.widenRadius() }
                                    )
                                }
                                OutlineAction(
                                    text = "Refresh vendors",
                                    icon = Icons.Rounded.Refresh,
                                    onClick = { viewModel.reloadVendors() }
                                )
                            }
                        }
                    }
                }
                items(home.vendors, key = { it.id }) { vendor ->
                    VendorCard(
                        vendor = vendor,
                        onOpen = { onOpenVendor(vendor.id) },
                        onOrder = { onOpenVendor(vendor.id) }
                    )
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
            }
        }
    }
}

/** Green gradient card header: current pin on the left, brand chip on the right. */
@Composable
private fun HomeHeader(
    alias: String?,
    hasPins: Boolean,
    menuOpen: Boolean,
    onMenuChange: (Boolean) -> Unit,
    onOpenLocations: () -> Unit,
    locations: List<ke.co.majilink.data.api.LocationDto>,
    onSelect: (Long) -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFF1F7FD1), Color(0xFF0D3F73))
                )
            )
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.LocationOn,
                contentDescription = null,
                tint = Color.White.copy(alpha = .95f)
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Delivering to",
                    color = Color.White.copy(alpha = .8f),
                    fontSize = 12.sp
                )
                Box {
                    Row(
                        // With no pin saved there is nothing to switch to, so send
                        // the customer straight to the pin screen instead of an empty menu.
                        Modifier.clickable {
                            if (!hasPins) onOpenLocations() else onMenuChange(true)
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            alias ?: "Add a home pin",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Choose a pin",
                            tint = Color.White
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { onMenuChange(false) }) {
                        locations.forEach { location ->
                            DropdownMenuItem(
                                text = { Text(location.alias) },
                                onClick = {
                                    onMenuChange(false)
                                    onSelect(location.id)
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Manage pins") },
                            onClick = {
                                onMenuChange(false)
                                onOpenLocations()
                            }
                        )
                    }
                }
            }
            Surface(
                color = Color.White.copy(alpha = .18f),
                shape = RoundedCornerShape(999.dp)
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Map,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("MajiLink", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun RadiusPicker(radiusKm: Double, maxRadiusKm: Double, onPick: (Double) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val options = listOf(1.0, 2.0, 3.0, 5.0).filter { it <= maxRadiusKm }
    Box {
        Row(
            Modifier.clickable { open = true },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Within ${radiusKm.toInt()} km",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Change radius",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { km ->
                DropdownMenuItem(
                    text = { Text("${km.toInt()} km") },
                    onClick = {
                        open = false
                        onPick(km)
                    }
                )
            }
        }
    }
}

@Composable
private fun MeterCard(order: OrderDto?, activeCount: Int, loading: Boolean, onTrack: () -> Unit) {
    SectionCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(46.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = .14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.WaterDrop,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (activeCount > 1) "$activeCount active orders" else "Your delivery",
                    fontWeight = FontWeight.Bold
                )
                if (loading) {
                    Spacer(Modifier.height(5.dp))
                    SkeletonBlock(Modifier.fillMaxWidth(0.75f).height(12.dp))
                } else {
                    Text(
                        order?.let { "${it.quantity} × 20L · ${it.vendor.businessName}" }
                            ?: "No active order. Pick a vendor below to order water.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!loading && order != null) {
                StatusChip(order.status.name)
            }
        }
        if (!loading && order != null) {
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(Formats.kes(order.total), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                ActionButton(text = "Track order", onClick = onTrack)
            }
        }
    }
}

@Composable
private fun VendorCard(vendor: VendorSummaryDto, onOpen: () -> Unit, onOrder: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(vendor.businessName, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(
                        vendor.waterSource.name,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                RatingBadge(vendor.avgRating, vendor.ratingCount)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                buildString {
                    append("${"%.1f".format(vendor.roadDistanceKm ?: vendor.distanceKm)} km away")
                    vendor.etaMinutes?.let { append(" · about $it min") }
                    val opens = Formats.hour(vendor.opensAt)
                    val closes = Formats.hour(vendor.closesAt)
                    if (opens != null && closes != null) append(" · $opens–$closes")
                },
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Formats.kes(vendor.pricePer20l), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(" / 20L", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                ActionButton(text = "Order", onClick = onOrder)
            }
        }
    }
}
