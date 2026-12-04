package ke.co.majilink

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import ke.co.majilink.data.AppGate
import ke.co.majilink.data.Gate
import ke.co.majilink.data.ServerStore
import ke.co.majilink.data.SessionStore
import ke.co.majilink.ui.gate.MaintenanceScreen
import ke.co.majilink.ui.gate.ServerSettingsScreen
import ke.co.majilink.ui.gate.UpdateScreen
import ke.co.majilink.ui.navigation.DeepLinks
import ke.co.majilink.ui.navigation.MajiNav
import ke.co.majilink.ui.navigation.OrderLink
import ke.co.majilink.ui.navigation.SessionScope
import ke.co.majilink.ui.theme.MajiRole
import ke.co.majilink.ui.theme.MajiTheme

/**
 * FragmentActivity (not just ComponentActivity) so BiometricPrompt can attach.
 * The whole app is one Compose tree whose theme follows the active mode.
 */
class MainActivity : FragmentActivity() {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SessionStore.init(applicationContext)
        askForNotificationPermission()
        readOrderLink(intent)

        setContent {
            val epoch = SessionStore.signedOutEpoch
            var role by remember(epoch) {
                mutableStateOf(
                    if (SessionStore.mode == "vendor" && SessionStore.hasVendorMode) {
                        MajiRole.Vendor
                    } else {
                        MajiRole.Customer
                    }
                )
            }
            var showServer by remember { mutableStateOf(false) }

            MajiTheme(role = role) {
                val gate = AppGate.state
                Box(Modifier.fillMaxSize()) {
                    when (gate) {
                        is Gate.Maintenance -> MaintenanceScreen(gate.message) { showServer = true }
                        is Gate.Update -> UpdateScreen(gate) { showServer = true }
                        Gate.Ready -> key(epoch) {
                            SessionScope {
                                MajiNav(role = role, onRoleChanged = { role = it })
                            }
                        }
                    }

                    if (gate == Gate.Ready && !showServer && ServerStore.canOverrideBase) {
                        TextButton(
                            onClick = { showServer = true },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp)
                        ) {
                            Text("Server: ${ServerStore.hostLabel}", fontSize = 11.sp)
                        }
                    }

                    if (showServer) {
                        ServerSettingsScreen(onClose = { showServer = false })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readOrderLink(intent)
    }

    /** A tapped order notification carries the order id; the nav graph opens it. */
    private fun readOrderLink(intent: Intent?) {
        val orderId = intent?.getStringExtra(EXTRA_ORDER_ID)?.toLongOrNull() ?: return
        val type = intent.getStringExtra(EXTRA_TYPE).orEmpty()
        val asVendor = type == "order_created" ||
            (SessionStore.mode == "vendor" && SessionStore.hasVendorMode && type != "order_accepted")
        DeepLinks.pending = OrderLink(orderId, asVendor && SessionStore.hasVendorMode)
        intent.removeExtra(EXTRA_ORDER_ID)
    }

    /**
     * Android 13+ blocks notifications until the user allows them; without this a
     * vendor never hears a new order.
     */
    private fun askForNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    companion object {
        const val EXTRA_ORDER_ID = "order_id"
        const val EXTRA_TYPE = "type"
    }
}
