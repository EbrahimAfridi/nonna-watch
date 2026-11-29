package app.nonnawatch.family.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.nonnawatch.family.MainActivity
import app.nonnawatch.family.R

/**
 * The alert notifications. Two channels, so the person can set them apart in Android's settings:
 * "Alerts" (falls, help words, smoke alarm…) pop up with sound; "Notices" (water left running,
 * a phone working again) arrive quietly.
 *
 * Tapping a notification opens the app on the Alerts tab, where Seen and Resolved are. The call
 * buttons open the dialer with the number filled in; the person presses call. The app never calls
 * by itself, so it needs no call permission (and Android lets no app call 112 by itself anyway).
 */
object AlertNotifications {
    const val ALERTS = "alerts"
    const val NOTICES = "notices"

    /** Extras of the Intent that opens the app; also the keys of the push message. */
    const val EXTRA_HOME_ID = "homeId"
    const val EXTRA_ALERT_ID = "alertId"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(ALERTS, "Alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Help words, falls, screaming, breaking glass, smoke alarm, a phone or the hub offline"
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(NOTICES, "Notices", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Water left running, a phone working again"
            },
        )
    }

    /** Shows [push]; a second push about the same alert replaces it instead of adding one. */
    fun show(context: Context, push: PushAlert, buttons: List<CallButton>) {
        if (!allowed(context)) return
        val id = push.alertId.hashCode()
        val builder = NotificationCompat.Builder(context, if (push.urgent) ALERTS else NOTICES)
            .setSmallIcon(R.drawable.ic_alert)
            .setContentTitle(push.title)
            .setContentText(push.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(push.text))
            .setPriority(if (push.urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (push.urgent) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openAlerts(context, push.homeId, push.alertId, id))
            .setAutoCancel(true)
        push.timeMs?.let { builder.setWhen(it).setShowWhen(true) }
        buttons.forEachIndexed { index, button ->
            builder.addAction(0, button.label, dial(context, button.number, requestCode = id * 4 + index + 1))
        }
        notify(context, id, builder)
    }

    /**
     * A message that names no alert, such as a test from the Firebase console: its own text,
     * with only the 112 button.
     */
    fun showPlain(context: Context, title: String, text: String) {
        if (!allowed(context)) return
        val id = (title + text).hashCode()
        val builder = NotificationCompat.Builder(context, ALERTS)
            .setSmallIcon(R.drawable.ic_alert)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openAlerts(context, homeId = null, alertId = null, requestCode = id))
            .addAction(0, "Call 112", dial(context, EMERGENCY, requestCode = id + 1))
            .setAutoCancel(true)
        notify(context, id, builder)
    }

    private fun notify(context: Context, id: Int, builder: NotificationCompat.Builder) {
        // Checked here again, where the notification goes out, as Android asks.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        context.getSystemService(NotificationManager::class.java).notify(id, builder.build())
    }

    /** Android 13+ asks the person first; without it the alert is still in the app and on Telegram. */
    private fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun openAlerts(context: Context, homeId: String?, alertId: String?, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_HOME_ID, homeId.orEmpty())
            .putExtra(EXTRA_ALERT_ID, alertId.orEmpty())
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun dial(context: Context, number: String, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            requestCode,
            Intent(Intent.ACTION_DIAL, "tel:$number".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
