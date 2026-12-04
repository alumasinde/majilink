package ke.co.majilink.push

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import ke.co.majilink.MainActivity
import ke.co.majilink.MajiLinkApp
import ke.co.majilink.R

/**
 * Push receiver. The device token is registered after sign-in and on each start
 * (PushRegistrar); a rotated token is sent here. The server keeps it on
 * user_devices and pushes on order events.
 */
class MajiMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        // Before sign-in there is no session to attach it to; PushRegistrar sends
        // the current token right after the user signs in.
        PushRegistrar.send(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val title = message.notification?.title ?: message.data["title"] ?: "MajiLink"
        val body = message.notification?.body ?: message.data["body"] ?: "You have an update."
        val channel = if (message.data["type"]?.startsWith("order") == true || message.data["type"]?.startsWith("payment") == true) {
            MajiLinkApp.CHANNEL_ORDERS
        } else {
            MajiLinkApp.CHANNEL_DEFAULT
        }

        // Tapping opens the order the notification is about, not just the app.
        val orderId = message.data["order_id"]
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (orderId != null) {
                putExtra(MainActivity.EXTRA_ORDER_ID, orderId)
                putExtra(MainActivity.EXTRA_TYPE, message.data["type"].orEmpty())
            }
        }
        val requestCode = orderId?.toIntOrNull() ?: 0
        val pending = PendingIntent.getActivity(
            this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        getSystemService(NotificationManager::class.java)
            // One notification per order: a newer update replaces the older one.
            .notify(orderId?.toIntOrNull() ?: System.currentTimeMillis().toInt(), notification)
    }
}
