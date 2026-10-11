package com.nexus.assistant.android

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.nexus.assistant.MainActivity
import com.nexus.assistant.R

/**
 * Phase Arrière-plan — notifications centralisées.
 *
 * Canaux : rappels (haute), minuteurs (haute), agent (défaut), service
 * actif (faible, persistant). Chaque notification rouvre Nexus
 * ([MainActivity]). Les envois sont silencieusement ignorés si la
 * permission POST_NOTIFICATIONS n'a pas été accordée (honnêteté : pas de
 * crash, pas de prétention).
 */
object NotificationHelper {

    const val CHANNEL_REMINDERS = "nexus_reminders"
    const val CHANNEL_TIMERS = "nexus_timers"
    const val CHANNEL_AGENT = "nexus_agent"
    const val CHANNEL_SERVICE = "nexus_service"

    const val ID_SERVICE = 1
    const val ID_TIMER_BASE = 100

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(CHANNEL_REMINDERS, "Rappels", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_TIMERS, "Minuteurs", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_AGENT, "Agent Nexus", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CHANNEL_SERVICE, "Assistant actif", NotificationManager.IMPORTANCE_LOW),
        )
        channels.forEach { manager.createNotificationChannel(it) }
    }

    private fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** Intent d'ouverture de l'application (public : utilisé hors-app). */
    fun contentIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun notifyReminder(context: Context, id: Int, title: String, body: String) {
        if (!canPost(context)) return
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(contentIntent(context))
            .setAutoCancel(true)
            .build()
        notify(context, id, notification)
    }

    /** Notification du service d'activation vocale (wake word). */
    fun wakeWordNotification(context: Context): Notification {
        ensureChannels(context)
        return NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Nexus à l'écoute")
            .setContentText("Dis « Nexus » depuis n'importe quelle application.")
            .setContentIntent(contentIntent(context))
            .setOngoing(true)
            .build()
    }

    fun notifyTimerDone(context: Context, label: String) {
        if (!canPost(context)) return
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_TIMERS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Nexus")
            .setContentText("Minuteur terminé : $label")
            .setContentIntent(contentIntent(context))
            .setAutoCancel(true)
            .build()
        notify(context, ID_TIMER_BASE + label.hashCode().mod(100), notification)
    }

    fun notifyAgentProgress(context: Context, progress: String) {
        if (!canPost(context)) return
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_AGENT)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Agent Nexus")
            .setContentText(progress)
            .setContentIntent(contentIntent(context))
            .setOnlyAlertOnce(true)
            .build()
        notify(context, ID_TIMER_BASE + 50, notification)
    }

    /** Notification persistante du service « assistant actif ». */
    fun serviceNotification(context: Context): Notification {
        ensureChannels(context)
        return NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Nexus actif")
            .setContentText("Rappels, minuteurs et agent restent disponibles en arrière-plan.")
            .setContentIntent(contentIntent(context))
            .setOngoing(true)
            .addAction(NexusReplyReceiver.replyAction(context))
            .build()
    }

    private fun notify(context: Context, id: Int, notification: Notification) {
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(id, notification)
        } catch (_: Exception) {
            // Notification impossible (canal supprimé par l'utilisateur...) : silence.
        }
    }
}
