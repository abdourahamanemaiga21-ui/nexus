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
    const val CHANNEL_CONFIRM = "nexus_confirm"
    /** Mode appel continu : le micro est ouvert, la notification le dit. */
    const val CHANNEL_CALL = "nexus_call"

    const val ID_SERVICE = 1
    const val ID_TIMER_BASE = 100
    const val ID_CONFIRM = 3

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(CHANNEL_REMINDERS, "Rappels", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_TIMERS, "Minuteurs", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_AGENT, "Agent Nexus", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CHANNEL_CONFIRM, "Confirmations Nexus", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_SERVICE, "Assistant actif", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(CHANNEL_CALL, "Conversation vocale", NotificationManager.IMPORTANCE_LOW),
        )
        channels.forEach { manager.createNotificationChannel(it) }
    }

    /**
     * Les notifications sont-elles autorisées ? Sert à l'honnêteté de
     * l'interface : si l'utilisateur les a refusées, la demande de
     * confirmation ne pourra pas lui arriver hors-app, et Nexus le dit au
     * lieu de prétendre « tu recevras une demande ».
     */
    fun notificationsAllowed(context: Context): Boolean = canPost(context)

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

    /**
     * Notification du mode appel continu : persistante, elle explique que le
     * micro reste ouvert (donc pourquoi l'appareil consomme) et offre le seul
     * geste qui arrête la conversation.
     */
    fun callNotification(context: Context): Notification =
        NotificationCompat.Builder(context, CHANNEL_CALL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Nexus écoute en continu")
            .setContentText("Conversation en mode appel : dis « stop » ou touche Terminer pour arrêter.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Le micro reste ouvert pendant que Nexus parle, pour que tu puisses " +
                        "l'interrompre. Dis « stop » ou touche Terminer pour arrêter la conversation.",
                ),
            )
            .setContentIntent(contentIntent(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                0,
                "Terminer",
                callStopIntent(context),
            )
            .build()

    /** Intent « Terminer » : revient au service appel, qui arrête la session. */
    private fun callStopIntent(context: Context): PendingIntent = PendingIntent.getService(
        context,
        2,
        android.content.Intent(context, com.nexus.assistant.voice.VoiceCallService::class.java)
            .setAction(com.nexus.assistant.voice.VoiceCallService.ACTION_STOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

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

    /**
     * Demande de confirmation d'une action sensible (appel, SMS, écran...).
     * Une seule notification pour une demande en cours : elle est remplacée,
     * jamais empilée, et retirée dès que la réponse est donnée.
     */
    fun notifyConfirmation(context: Context, text: String) {
        if (!canPost(context)) return
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_CONFIRM)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Nexus demande ta confirmation")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent(context))
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(
                0,
                "Confirmer",
                NexusConfirmReceiver.answerIntent(context, accepted = true),
            )
            .addAction(
                0,
                "Annuler",
                NexusConfirmReceiver.answerIntent(context, accepted = false),
            )
            .build()
        notify(context, ID_CONFIRM, notification)
    }

    /** Retire la demande de confirmation (répondue ou plus d'actualité). */
    fun cancelConfirmation(context: Context) {
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(ID_CONFIRM)
        } catch (_: Exception) {
        }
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
