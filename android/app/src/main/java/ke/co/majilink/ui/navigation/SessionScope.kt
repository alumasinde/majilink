package ke.co.majilink.ui.navigation

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner

/**
 * View models scoped to one signed-in session. Wrapped in key(epoch) by the
 * activity, so signing out (or in as someone else) disposes every view model and
 * the next user starts with empty state instead of the last user's orders.
 */
@Composable
fun SessionScope(content: @Composable () -> Unit) {
    val application = LocalContext.current.applicationContext as Application
    val owner = remember {
        object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore = ViewModelStore()
            override val defaultViewModelProviderFactory: ViewModelProvider.Factory =
                ViewModelProvider.AndroidViewModelFactory.getInstance(application)
        }
    }
    DisposableEffect(owner) {
        onDispose { owner.viewModelStore.clear() }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner, content = content)
}

/** An order a tapped notification asked to open. */
data class OrderLink(val orderId: Long, val asVendor: Boolean)

/** Hand-off from MainActivity (notification taps) to the nav graph. */
object DeepLinks {
    var pending by mutableStateOf<OrderLink?>(null)

    fun consume(): OrderLink? = pending.also { pending = null }
}
