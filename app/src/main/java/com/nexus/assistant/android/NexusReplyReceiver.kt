package com.nexus.assistant.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.nexus.assistant.R
import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.core.local.LocalIntentEngine
import com.nexus.assistant.core.local.NexusStore

/**
 * Conversation hors application — réponse directe depuis la notification.
 *
 * La notification « Nexus actif » embarque un champ de saisie (RemoteInput) :
 * l'utilisateur écrit depuis n'importe quelle application, ce receiver
 * exécute l'intent local (apps, rappels, minuteur, calcul, écran…) et met
 * à jour la notification avec la réponse. Le fil complet est persisté dans
 * le store et visible dans l'application.
 */
class NexusReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val bundle = RemoteInput.getResultsFromIntent(intent) ?: return
        val text = bundle.getCharSequence(KEY_REPLY)?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return

        val store = NexusStore(PrefsKeyValueStore(context))
        val locale = store.snapshot.settings.locale
        val fr = locale == Locale.FR

        // Persistance : le message hors-app rejoint le fil de l'application.
        val userLine = com.nexus.assistant.core.local.ChatLine(
            id = NexusStore.uuid(),
            fromUser = true,
            text = text,
        )
        store.addMessage(userLine)

        // Exécution locale (apps, minuteur, rappel, calcul, média, écran…).
        val answer: String = when (val local = LocalIntentEngine.match(text, locale)) {
            is com.nexus.assistant.core.local.LocalIntent.Stop -> if (fr) "J'arrête." else "Stopped."
            is com.nexus.assistant.core.local.LocalIntent.Reply -> {
                // Les actions (rappel, minuteur, mémoire) passent par le service.
                NexusBackgroundExecutor.apply(context, local.actions)
                local.text
            }
            is com.nexus.assistant.core.local.LocalIntent.OpenApp ->
                NexusBackgroundExecutor.openApp(context, local.name)
            is com.nexus.assistant.core.local.LocalIntent.MediaControl ->
                NexusBackgroundExecutor.media(context, local.command)
            is com.nexus.assistant.core.local.LocalIntent.ReadScreen ->
                NexusAccessibilityService.Bridge.service?.readScreenText(600)
                    ?.let { t -> if (t.length > 400) t.take(400) + "…" else t }
                    ?: (if (fr) "Accessibilité inactive : active-la pour la lecture d'écran." else "Accessibility is off.")
            is com.nexus.assistant.core.local.LocalIntent.AgentRun ->
                if (fr) "Ouvre Nexus pour lancer cette mission (agent autonome)." else "Open Nexus to run this mission (autonomous agent)."
            is com.nexus.assistant.core.local.LocalIntent.Weather ->
                if (fr) "Ouvre Nexus pour la météo (connexion requise)." else "Open Nexus for weather (needs network)."
            is com.nexus.assistant.core.local.LocalIntent.Alarm ->
                NexusBackgroundExecutor.alarm(context, local.hour, local.minute)
            is com.nexus.assistant.core.local.LocalIntent.DeviceSettings ->
                NexusBackgroundExecutor.openSettings(context, local.key)
            is com.nexus.assistant.core.local.LocalIntent.SetVolume,
            is com.nexus.assistant.core.local.LocalIntent.AdjustVolume,
            is com.nexus.assistant.core.local.LocalIntent.MuteVolume,
            is com.nexus.assistant.core.local.LocalIntent.SetBrightness,
            is com.nexus.assistant.core.local.LocalIntent.AdjustBrightness,
            is com.nexus.assistant.core.local.LocalIntent.BatteryStatus,
            is com.nexus.assistant.core.local.LocalIntent.StorageStatus,
            ->
                NexusBackgroundExecutor.device(context, local, fr)
            is com.nexus.assistant.core.local.LocalIntent.CalendarEvent ->
                NexusBackgroundExecutor.calendar(context, local)
            is com.nexus.assistant.core.local.LocalIntent.Agenda ->
                NexusBackgroundExecutor.agenda(context, local.question)
            is com.nexus.assistant.core.local.LocalIntent.Messages ->
                if (fr) {
                    "Ouvre Nexus pour la lecture des messages ${local.channel.label(true)} : " +
                        "tu y valideras les réponses avant tout envoi."
                } else {
                    "Open Nexus to read ${local.channel.label(false)} messages: " +
                        "you confirm the replies there before anything is sent."
                }
            is com.nexus.assistant.core.local.LocalIntent.SplitScreen ->
                NexusBackgroundExecutor.splitScreen(context, local.first, local.second, fr)
            is com.nexus.assistant.core.local.LocalIntent.FloatingWindow ->
                NexusBackgroundExecutor.floatingWindow(context, local.name, fr)
            is com.nexus.assistant.core.local.LocalIntent.TapOn ->
                if (fr) "Ouvre Nexus pour cette action (accessibilité)." else "Open Nexus for this (accessibility)."
            is com.nexus.assistant.core.local.LocalIntent.GlobalAction ->
                if (fr) "Ouvre Nexus pour cette action (accessibilité)." else "Open Nexus for this (accessibility)."
            is com.nexus.assistant.core.local.LocalIntent.Quick ->
                if (fr) "Ouvre Nexus pour cette commande : elle a besoin de l'écran ou de l'IA."
                else "Open Nexus for this command: it needs the screen or the AI."
            null ->
                if (fr) "Ouvre Nexus pour cette question (IA complète)." else "Open Nexus for that (full AI)."
        }

        store.addMessage(
            com.nexus.assistant.core.local.ChatLine(
                id = NexusStore.uuid(),
                fromUser = false,
                text = answer,
            ),
        )

        // Mise à jour de la notification (obligatoire après RemoteInput).
        NotificationHelper.ensureChannels(context)
        val replied = NotificationCompat.Builder(context, NotificationHelper.CHANNEL_SERVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Nexus")
            .setContentText(answer)
            .setContentIntent(NotificationHelper.contentIntent(context))
            .setOngoing(true)
            .addAction(NexusReplyReceiver.replyAction(context))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(1002, replied)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        const val KEY_REPLY = "key_nexus_reply"

        /** Action de réponse (RemoteInput) réutilisable. */
        fun replyAction(context: Context): NotificationCompat.Action {
            val remoteInput = androidx.core.app.RemoteInput.Builder(KEY_REPLY)
                .setLabel("Écris à Nexus…")
                .build()
            val intent = android.content.Intent(context, NexusReplyReceiver::class.java)
            val pending = android.app.PendingIntent.getBroadcast(
                context,
                1001,
                intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE,
            )
            return NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_send,
                "Répondre",
                pending,
            ).addRemoteInput(remoteInput).build()
        }
    }
}
