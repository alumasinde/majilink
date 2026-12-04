package ke.co.majilink.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/**
 * Runs [tick] now and then every [intervalMs] while the screen is on and the app
 * is in the foreground. Leaving the screen or backgrounding the app stops it;
 * coming back runs a tick immediately, so the data is fresh on return.
 * Return false from [tick] to stop polling (for example once an order is final).
 */
@Composable
fun PollWhileResumed(key: Any?, intervalMs: () -> Long, tick: suspend () -> Boolean) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentTick by rememberUpdatedState(tick)
    val currentInterval by rememberUpdatedState(intervalMs)
    LaunchedEffect(key, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                if (!currentTick()) break
                delay(currentInterval())
            }
        }
    }
}
