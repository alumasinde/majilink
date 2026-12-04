package ke.co.majilink.push

import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import ke.co.majilink.data.MajiRepository
import ke.co.majilink.data.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Sends this device's FCM token to the server. The token endpoint needs a
 * session, so this runs after every sign-in and on each cold start while signed
 * in; [MajiMessagingService.onNewToken] covers token rotation in between.
 */
object PushRegistrar {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun register() {
        if (!SessionStore.isLoggedIn) return
        try {
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { token -> send(token) }
                .addOnFailureListener { Log.w(TAG, "Could not read the FCM token", it) }
        } catch (e: IllegalStateException) {
            // Firebase is not configured in this build (no google-services.json).
            Log.w(TAG, "Firebase is not initialised; push notifications are off.")
        }
    }

    fun send(token: String) {
        if (!SessionStore.isLoggedIn || token.isBlank()) return
        scope.launch {
            MajiRepository().savePushToken(token)
                .onFailure { Log.w(TAG, "Could not register the push token", it) }
        }
    }

    private const val TAG = "PushRegistrar"
}
