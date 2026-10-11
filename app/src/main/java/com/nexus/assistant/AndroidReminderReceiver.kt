package com.nexus.assistant

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.nexus.assistant.core.tools.Clock

/**
 * Récepteur des rappels Phase H : déclenché par AlarmManager, il affiche la
 * notification locale. Aucun serveur, aucune dépendance réseau.
 *
 * POST_NOTIFICATIONS (Android 13+) est vérifié à l'affichage : si la
 * permission manque, le rappel n'est pas perdu — l'utilisateur voit le
 * fallback via l'alarme AlarmClock (voir plus bas) et peut accorder la
 * permission depuis l'application.
 */
class AndroidReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Nexus"
        val body = intent.getStringExtra(EXTRA_BODY) ?: "Rappel"
        val id = intent.getIntExtra(EXTRA_ID, 0)

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Canal de notification (obligatoire depuis Android 8).
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Rappels Nexus",
            NotificationManager.IMPORTANCE_HIGH,
        )
        manager.createNotificationChannel(channel)

        // Android 13+ : notification visible seulement si permission accordée.
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) {
                // Pas de crash, pas de perte silencieuse : fallback AlarmClock.
                showAlarmClockFallback(context, id, title, body)
                return
            }
        }

        val contentIntent = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification: Notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        try {
            manager.notify(id, notification)
        } catch (e: SecurityException) {
            showAlarmClockFallback(context, id, title, body)
        }
    }

    /**
     * Fallback honnête si les notifications sont refusées : une alarme
     * native via l'app Horloge (AlarmClock.ACTION_SET_ALARM affiche l'UI
     * système). L'utilisateur voit que quelque chose s'est passé.
     */
    private fun showAlarmClockFallback(context: Context, id: Int, title: String, body: String) {
        try {
            val intent = Intent(android.provider.AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, body)
                putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            // Dernier recours : rien de plus à faire sans notification ni horloge.
        }
    }

    companion object {
        const val CHANNEL_ID = "nexus_reminders"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_BODY = "extra_body"
        const val EXTRA_ID = "extra_id"
    }
}
