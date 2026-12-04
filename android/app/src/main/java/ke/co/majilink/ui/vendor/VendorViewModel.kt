package ke.co.majilink.ui.vendor

import android.app.Application
import android.media.RingtoneManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ke.co.majilink.data.MajiRepository
import ke.co.majilink.data.ServerStore
import ke.co.majilink.data.SessionStore
import ke.co.majilink.data.api.ApiException
import ke.co.majilink.data.api.LookupItem
import ke.co.majilink.data.api.OrderDto
import ke.co.majilink.data.api.PayoutDto
import ke.co.majilink.data.api.VendorApplicationDto
import ke.co.majilink.data.api.VendorApplicationRequest
import ke.co.majilink.data.api.WalletDto
import ke.co.majilink.data.api.WalletTransactionDto
import ke.co.majilink.data.local.MajiDatabase
import ke.co.majilink.ui.components.UiMessage
import kotlinx.coroutines.launch

data class VendorState(
    val loading: Boolean = true,
    val online: Boolean = false,
    val orders: List<OrderDto> = emptyList(),
    val ordersLoaded: Boolean = false,
    val history: List<OrderDto> = emptyList(),
    val application: VendorApplicationDto? = null,
    val wallet: WalletDto? = null,
    val transactions: List<WalletTransactionDto> = emptyList(),
    val payouts: List<PayoutDto> = emptyList(),
    val walletLoading: Boolean = false
)

class VendorViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = MajiRepository(dao = MajiDatabase.get(app).dao())
    private var lastHeartbeat = 0L
    private var knownPending: Set<Long>? = null

    var state by mutableStateOf(VendorState())
        private set

    var selectedOrder by mutableStateOf<OrderDto?>(null)
        private set

    var message by mutableStateOf<UiMessage?>(null)
        private set

    var busy by mutableStateOf(false)
        private set

    val approved: Boolean get() = state.application?.status == "Approved"

    val waterSources: List<LookupItem>
        get() = ServerStore.config?.lookups?.waterSources.orEmpty()

    init {
        if (SessionStore.isLoggedIn) refresh() else state = state.copy(loading = false)
    }

    fun clearMessage() {
        message = null
    }

    /** Reloads the shop record; the screens load orders and the wallet themselves. */
    fun refresh() {
        viewModelScope.launch {
            repo.vendorApplication().fold(
                onSuccess = { payload ->
                    val application = payload.application
                    state = state.copy(
                        application = application,
                        loading = false,
                        online = application?.isOnline == true
                    )
                },
                onFailure = {
                    state = state.copy(loading = false)
                    fail(it)
                }
            )
            if (waterSources.isEmpty()) ServerStore.refresh()
        }
    }

    fun setOnline(online: Boolean) {
        viewModelScope.launch {
            busy = true
            repo.setOnline(online).fold(
                onSuccess = {
                    state = state.copy(online = online)
                    if (online) lastHeartbeat = System.currentTimeMillis()
                    message = UiMessage(
                        if (online) "You're online. New orders will ring on this phone." else "You're offline. Customers can't order from you.",
                        isError = false
                    )
                },
                onFailure = { fail(it) }
            )
            busy = false
        }
    }

    /**
     * One polling tick, driven by the screen while it is visible: fetches active
     * orders, rings for new ones and keeps the online heartbeat alive.
     */
    suspend fun pollOnce(): Boolean {
        if (state.application == null) return true
        repo.vendorOrders("active").onSuccess { payload ->
            applyOrders(payload.orders)
        }
        val now = System.currentTimeMillis()
        if (state.online && approved && now - lastHeartbeat > HEARTBEAT_MS) {
            repo.heartbeat().onSuccess { lastHeartbeat = now }
        }
        return true
    }

    fun loadOrders() {
        viewModelScope.launch {
            repo.vendorOrders("active").fold(
                onSuccess = { applyOrders(it.orders) },
                onFailure = {
                    state = state.copy(ordersLoaded = true)
                    fail(it)
                }
            )
        }
    }

    fun loadHistory() {
        viewModelScope.launch {
            // The vendor feed has no "history" filter; the last 7 days is what the home screen shows.
            repo.vendorOrders("week").onSuccess { payload ->
                state = state.copy(history = payload.orders.filter { it.status.isFinal })
            }
        }
    }

    private fun applyOrders(orders: List<OrderDto>) {
        val pending = orders.filter { it.status.name == "Pending" }.map { it.id }.toSet()
        val previous = knownPending
        if (previous != null && (pending - previous).isNotEmpty()) ring()
        knownPending = pending
        state = state.copy(orders = orders, ordersLoaded = true)
        selectedOrder?.let { current ->
            orders.firstOrNull { it.id == current.id }?.let { fresh ->
                if (fresh.status.name != current.status.name) loadOrder(current.id)
            }
        }
    }

    private fun ring() {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(getApplication(), uri)?.play()
        }
    }

    fun loadOrder(id: Long) {
        if (selectedOrder?.id != id) selectedOrder = null
        viewModelScope.launch {
            repo.vendorOrder(id).fold(
                onSuccess = { selectedOrder = it },
                onFailure = { fail(it) }
            )
        }
    }

    fun accept(id: Long) = transition("Order accepted. The customer has been told.") { repo.acceptOrder(id) }

    fun decline(id: Long, reason: String) = transition("Order declined.") { repo.declineOrder(id, reason) }

    fun cancel(id: Long, reason: String) = transition("Order cancelled. The customer has been told.") {
        repo.vendorCancelOrder(id, reason)
    }

    fun markOnTheWay(id: Long) = transition("Marked on the way.") { repo.markOnTheWay(id) }

    fun markDelivered(id: Long) = transition("Delivered. Nice work!") {
        repo.markDelivered(id).onSuccess { loadWallet() }
    }

    fun loadWallet() {
        viewModelScope.launch {
            state = state.copy(walletLoading = true)
            repo.wallet().fold(
                onSuccess = { state = state.copy(wallet = it) },
                onFailure = { fail(it) }
            )
            repo.transactions().onSuccess { state = state.copy(transactions = it.transactions) }
            repo.payouts().onSuccess { state = state.copy(payouts = it.payouts) }
            state = state.copy(walletLoading = false)
        }
    }

    fun requestPayout(amount: String, onDone: () -> Unit) {
        viewModelScope.launch {
            busy = true
            repo.requestPayout(amount).fold(
                onSuccess = {
                    message = UiMessage("Payout of KES $amount requested. It is paid to your M-Pesa once approved.", isError = false)
                    onDone()
                    loadWallet()
                },
                onFailure = { fail(it) }
            )
            busy = false
        }
    }

    fun updateShop(body: Map<String, Any?>, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            busy = true
            repo.updateVendorProfile(body).fold(
                onSuccess = { application ->
                    state = state.copy(application = application, online = application.isOnline)
                    message = UiMessage(
                        if (application.status == "Pending") "Saved. Your new pin is under review; you'll be back online once it's approved."
                        else "Shop details saved.",
                        isError = false
                    )
                    onDone()
                },
                onFailure = { fail(it) }
            )
            busy = false
        }
    }

    fun applyAsVendor(request: VendorApplicationRequest, onDone: () -> Unit) {
        viewModelScope.launch {
            busy = true
            repo.applyAsVendor(request).fold(
                onSuccess = {
                    message = UiMessage("Application sent. We'll notify you when your shop is approved.", isError = false)
                    refresh()
                    onDone()
                },
                onFailure = { fail(it) }
            )
            busy = false
        }
    }

    fun logout() {
        viewModelScope.launch {
            busy = true
            runCatching { if (state.online) repo.setOnline(false) }
            runCatching { repo.logout() }
            SessionStore.clear()
        }
    }

    private fun transition(success: String, block: suspend () -> Result<OrderDto>) {
        viewModelScope.launch {
            busy = true
            block().fold(
                onSuccess = {
                    selectedOrder = it
                    message = UiMessage(success, isError = false)
                    loadOrders()
                },
                onFailure = {
                    fail(it)
                    // The order may have moved on (expired, cancelled by the customer): show its real state.
                    selectedOrder?.let { current -> loadOrder(current.id) }
                    loadOrders()
                }
            )
            busy = false
        }
    }

    private fun fail(error: Throwable) {
        val api = error as? ApiException
        val text = api?.fields?.values?.firstOrNull()?.takeIf { api.status == 422 }
            ?: api?.message ?: error.message ?: "Something went wrong."
        message = UiMessage(text)
    }

    private companion object {
        const val HEARTBEAT_MS = 4 * 60 * 1000L
    }
}
