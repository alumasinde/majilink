package ke.co.majilink.ui.customer

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ke.co.majilink.data.MajiRepository
import ke.co.majilink.data.ServerStore
import ke.co.majilink.data.SessionStore
import ke.co.majilink.data.api.ApiException
import ke.co.majilink.data.api.DeviceDto
import ke.co.majilink.data.api.LocationDto
import ke.co.majilink.data.api.LookupItem
import ke.co.majilink.data.api.OrderDto
import ke.co.majilink.data.api.QuoteDto
import ke.co.majilink.data.api.RecurringDto
import ke.co.majilink.data.api.VendorDetailDto
import ke.co.majilink.data.api.VendorSummaryDto
import ke.co.majilink.data.local.MajiDatabase
import ke.co.majilink.ui.components.UiMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class HomeState(
    val loading: Boolean = true,
    val vendors: List<VendorSummaryDto> = emptyList(),
    val activeOrder: OrderDto? = null,
    val activeCount: Int = 0,
    val offline: Boolean = false,
    val radiusKm: Double = 3.0,
    val maxRadiusKm: Double = 5.0
)

class CustomerViewModel(app: Application) : AndroidViewModel(app) {

    private val db = MajiDatabase.get(app)
    private val repo = MajiRepository(dao = db.dao())

    var home by mutableStateOf(
        HomeState(
            radiusKm = (ServerStore.config?.limits?.defaultRadiusKm ?: 3).toDouble(),
            maxRadiusKm = (ServerStore.config?.limits?.maxRadiusKm ?: 5).toDouble()
        )
    )
        private set
    var locations by mutableStateOf<List<LocationDto>>(emptyList())
        private set
    var locationsLoaded by mutableStateOf(false)
        private set
    var selectedLocation by mutableStateOf<LocationDto?>(null)
        private set
    var orders by mutableStateOf<List<OrderDto>>(emptyList())
        private set
    var ordersLoading by mutableStateOf(false)
        private set
    var schedules by mutableStateOf<List<RecurringDto>>(emptyList())
        private set
    var schedulesLoading by mutableStateOf(false)
        private set
    var tracking by mutableStateOf<OrderDto?>(null)
        private set
    var trackingLoading by mutableStateOf(false)
        private set
    var quote by mutableStateOf<QuoteDto?>(null)
        private set
    var quoteLoading by mutableStateOf(false)
        private set
    var vendorDetail by mutableStateOf<VendorDetailDto?>(null)
        private set
    var devices by mutableStateOf<List<DeviceDto>>(emptyList())
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<UiMessage?>(null)
        private set

    /** Order whose M-Pesa prompt was just sent; the tracking screen polls faster until it settles. */
    var awaitingPaymentFor by mutableStateOf<Long?>(null)
        private set
    private var awaitingSince = 0L

    private var quoteJob: Job? = null

    init {
        // The view models outlive nothing but the session; with no session there is nothing to load.
        if (SessionStore.isLoggedIn) {
            loadLocations()
            refreshUser()
        }
    }

    val frequencies: List<LookupItem>
        get() = ServerStore.config?.lookups?.frequencies.orEmpty()

    fun clearMessage() {
        message = null
    }

    /** Picks up vendor-mode changes (an approval) without signing out and in again. */
    fun refreshUser() {
        viewModelScope.launch {
            repo.me().onSuccess { SessionStore.saveUser(it) }
        }
    }

    // --- Pins and vendors ---------------------------------------------------

    fun loadLocations(selectDefault: Boolean = true) {
        if (locations.isEmpty()) home = home.copy(loading = true)
        viewModelScope.launch {
            repo.locations().fold(
                onSuccess = { payload ->
                    locations = payload["locations"].orEmpty()
                    locationsLoaded = true
                    val keep = selectedLocation?.let { current -> locations.firstOrNull { it.id == current.id } }
                    selectedLocation = if (selectDefault || keep == null) {
                        keep ?: locations.firstOrNull { it.isDefault } ?: locations.firstOrNull()
                    } else {
                        keep
                    }
                    val current = selectedLocation
                    if (current == null) {
                        // No pin means there is nothing to search around: stop the
                        // skeleton so the screen can ask for a location instead.
                        home = home.copy(loading = false, vendors = emptyList(), offline = false)
                        loadActiveOrder()
                    } else {
                        loadVendors(current.id, home.radiusKm)
                    }
                },
                onFailure = { failure ->
                    locationsLoaded = true
                    home = home.copy(loading = false, offline = failure.isOffline())
                    if (!failure.isOffline()) fail(failure)
                }
            )
        }
    }

    fun selectLocation(id: Long) {
        selectedLocation = locations.firstOrNull { it.id == id }
        loadVendors(id, home.radiusKm)
        quote = null
    }

    private fun loadVendors(locationId: Long, radiusKm: Double? = null) {
        home = home.copy(loading = true)
        viewModelScope.launch {
            repo.nearbyVendors(locationId, radiusKm).fold(
                onSuccess = { payload ->
                    home = home.copy(loading = false, vendors = payload.vendors, offline = false)
                },
                onFailure = { failure ->
                    // Keep the last list on screen; only a network failure is an offline state.
                    home = home.copy(loading = false, offline = failure.isOffline())
                    if (!failure.isOffline()) fail(failure)
                }
            )
        }
        loadActiveOrder()
    }

    fun reloadVendors() {
        val location = selectedLocation ?: return loadLocations()
        loadVendors(location.id, home.radiusKm)
    }

    fun widenRadius() = setRadius(home.radiusKm + 2.0)

    fun setRadius(km: Double) {
        val clamped = km.coerceIn(0.5, home.maxRadiusKm)
        home = home.copy(radiusKm = clamped)
        selectedLocation?.let { loadVendors(it.id, clamped) }
    }

    fun loadActiveOrder() {
        viewModelScope.launch {
            repo.orders("active").onSuccess {
                home = home.copy(activeOrder = it.orders.firstOrNull(), activeCount = it.orders.size)
            }
        }
    }

    // --- Ordering -----------------------------------------------------------

    /** Clears the last vendor's details so the order sheet never shows them for another vendor. */
    fun openVendor(id: Long) {
        if (vendorDetail?.id != id) {
            vendorDetail = null
            quote = null
        }
        viewModelScope.launch {
            repo.vendor(id).fold(onSuccess = { vendorDetail = it }, onFailure = { fail(it) })
        }
    }

    fun requestQuote(vendorId: Long, locationId: Long, quantity: Int) {
        quoteJob?.cancel()
        quoteJob = viewModelScope.launch {
            quoteLoading = true
            repo.quote(vendorId, locationId, quantity).fold(
                onSuccess = { quote = it },
                onFailure = {
                    quote = null
                    fail(it)
                }
            )
            quoteLoading = false
        }
    }

    /**
     * Places the order. For M-Pesa the payment prompt is sent straight away, so the
     * customer does not have to find a "Pay" button on the next screen.
     */
    fun placeOrder(
        vendorId: Long,
        locationId: Long,
        quantity: Int,
        note: String,
        paymentMethod: String,
        mpesaPhone: String?,
        onPlaced: (OrderDto) -> Unit
    ) {
        if (busy) return
        viewModelScope.launch {
            busy = true
            repo.createOrder(vendorId, locationId, quantity, note.ifBlank { null }, paymentMethod).fold(
                onSuccess = { order ->
                    home = home.copy(activeOrder = order)
                    tracking = order
                    busy = false
                    onPlaced(order)
                    if (paymentMethod == "M-Pesa") payWithMpesa(order.id, mpesaPhone)
                },
                onFailure = {
                    busy = false
                    fail(it)
                }
            )
        }
    }

    // --- Tracking -----------------------------------------------------------

    fun openOrder(id: Long) {
        if (tracking?.id != id) tracking = null
        refreshOrder(id, showSpinner = tracking == null)
    }

    /** Silent refresh used by polling; reports payment results as they land. */
    fun refreshOrder(id: Long, showSpinner: Boolean = false) {
        viewModelScope.launch {
            if (showSpinner) trackingLoading = true
            repo.order(id).fold(
                onSuccess = { order ->
                    val before = tracking?.takeIf { it.id == id }
                    tracking = order
                    settlePayment(before, order)
                },
                onFailure = { if (showSpinner) fail(it) }
            )
            trackingLoading = false
        }
    }

    private fun settlePayment(before: OrderDto?, after: OrderDto) {
        if (awaitingPaymentFor != after.id) return
        val status = after.payment.status
        val waited = System.currentTimeMillis() - awaitingSince
        when {
            status == "Paid" -> {
                awaitingPaymentFor = null
                message = UiMessage("M-Pesa payment received. Thank you!", isError = false)
            }
            status == "Failed" && before?.payment?.status != "Failed" -> {
                awaitingPaymentFor = null
                message = UiMessage("The M-Pesa payment did not go through. Try again or pay cash on delivery.")
            }
            waited > 150_000 -> awaitingPaymentFor = null
        }
    }

    val isAwaitingPayment: Boolean
        get() = awaitingPaymentFor != null

    fun payWithMpesa(id: Long, phone: String?) {
        viewModelScope.launch {
            busy = true
            repo.payWithMpesa(id, phone?.ifBlank { null }).fold(
                onSuccess = {
                    awaitingPaymentFor = id
                    awaitingSince = System.currentTimeMillis()
                    message = UiMessage(
                        it.message.ifBlank { "Check your phone and enter your M-Pesa PIN." },
                        isError = false
                    )
                    refreshOrder(id)
                },
                onFailure = { fail(it) }
            )
            busy = false
        }
    }

    fun cancelOrder(id: Long, reason: String) {
        viewModelScope.launch {
            busy = true
            repo.cancelOrder(id, reason).fold(
                onSuccess = {
                    tracking = it
                    awaitingPaymentFor = null
                    message = UiMessage("Order cancelled.", isError = false)
                    loadActiveOrder()
                },
                onFailure = { fail(it) }
            )
            busy = false
        }
    }

    fun rateOrder(id: Long, stars: Int, comment: String) {
        viewModelScope.launch {
            repo.rateOrder(id, stars, comment.ifBlank { null }).fold(
                onSuccess = {
                    message = UiMessage("Thanks for rating your delivery.", isError = false)
                    refreshOrder(id)
                },
                onFailure = { fail(it) }
            )
        }
    }

    fun loadOrders() {
        viewModelScope.launch {
            ordersLoading = true
            repo.orders().fold(onSuccess = { orders = it.orders }, onFailure = { fail(it) })
            ordersLoading = false
        }
    }

    // --- Pins ---------------------------------------------------------------

    fun addLocation(alias: String, lat: Double, lng: Double, note: String, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            busy = true
            repo.createLocation(alias.trim(), lat, lng, note.ifBlank { null }, locations.isEmpty()).fold(
                onSuccess = {
                    message = UiMessage("Pin \"${alias.trim()}\" saved.", isError = false)
                    onSaved()
                    loadLocations(selectDefault = locations.isEmpty())
                },
                onFailure = { fail(it) }
            )
            busy = false
        }
    }

    fun makeDefault(id: Long) {
        viewModelScope.launch {
            repo.makeDefaultLocation(id).fold(
                onSuccess = {
                    message = UiMessage("Default pin updated.", isError = false)
                    selectedLocation = locations.firstOrNull { it.id == id }
                    loadLocations(selectDefault = false)
                },
                onFailure = { fail(it) }
            )
        }
    }

    fun removeLocation(id: Long) {
        viewModelScope.launch {
            repo.deleteLocation(id).fold(
                onSuccess = {
                    message = UiMessage("Pin removed.", isError = false)
                    if (selectedLocation?.id == id) selectedLocation = null
                    loadLocations()
                },
                onFailure = { fail(it) }
            )
        }
    }

    // --- Schedules ----------------------------------------------------------

    fun loadSchedules() {
        viewModelScope.launch {
            schedulesLoading = true
            repo.recurringOrders().fold(onSuccess = { schedules = it.schedules }, onFailure = { fail(it) })
            schedulesLoading = false
        }
        if (frequencies.isEmpty()) viewModelScope.launch { ServerStore.refresh() }
    }

    fun createSchedule(vendorId: Long, locationId: Long, frequencyId: Long, quantity: Int, onDone: () -> Unit) {
        viewModelScope.launch {
            busy = true
            repo.createRecurring(vendorId, locationId, frequencyId, quantity).fold(
                onSuccess = {
                    message = UiMessage("Repeat delivery scheduled.", isError = false)
                    onDone()
                    loadSchedules()
                },
                onFailure = { fail(it) }
            )
            busy = false
        }
    }

    fun deleteSchedule(id: Long) {
        viewModelScope.launch {
            repo.deleteRecurring(id).fold(
                onSuccess = {
                    message = UiMessage("Repeat delivery stopped.", isError = false)
                    loadSchedules()
                },
                onFailure = { fail(it) }
            )
        }
    }

    // --- Account ------------------------------------------------------------

    fun loadDevices() {
        viewModelScope.launch {
            repo.devices().onSuccess { devices = it["devices"].orEmpty().filterNot { d -> d.revoked } }
        }
    }

    fun revokeDevice(id: Long) {
        viewModelScope.launch {
            repo.revokeDevice(id).fold(
                onSuccess = {
                    message = UiMessage("Device signed out.", isError = false)
                    loadDevices()
                },
                onFailure = { fail(it) }
            )
        }
    }

    /** The server asks for the password only when the device already has a PIN. */
    fun setPin(pin: String, password: String?, onDone: () -> Unit) {
        viewModelScope.launch {
            busy = true
            repo.setPin(pin, password).fold(
                onSuccess = {
                    SessionStore.pinSet = true
                    message = UiMessage("PIN saved. Use it to sign in quickly on this phone.", isError = false)
                    onDone()
                },
                onFailure = { fail(it) }
            )
            busy = false
        }
    }

    fun setBiometricFlag(enabled: Boolean) {
        SessionStore.biometricGate = enabled
        viewModelScope.launch { repo.setBiometric(enabled) }
    }

    fun logout() {
        viewModelScope.launch {
            busy = true
            runCatching { repo.logout() }
            SessionStore.clear()
        }
    }

    private fun Throwable.isOffline() = (this as? ApiException)?.status == 0

    private fun fail(error: Throwable) {
        val api = error as? ApiException
        val text = api?.fields?.values?.firstOrNull()?.takeIf { api.status == 422 }
            ?: api?.message ?: error.message ?: "Something went wrong."
        message = UiMessage(text)
    }
}
