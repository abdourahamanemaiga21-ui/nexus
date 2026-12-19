package com.nexus.assistant.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.nexus.assistant.MainActivity

/**
 * Partie 6 — commande différée (« fais ça dans dix minutes »).
 *
 * AlarmManager réveille ce récepteur. Il tente d'ouvrir l'application avec la
 * commande : si Android bloque le démarrage en arrière-plan (cas fréquent
 * depuis Android 10), une notification « Commande prête » propose de
 * l'exécuter d'un geste — la commande n'est jamais perdue ni prétendue
 * exécutée.
 */
class NexusDeferredReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val command = intent.getStringExtra(EXTRA_COMMAND)?.trim().orEmpty()
        if (command.isEmpty()) return

        val open = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_DEFERRED_COMMAND, command)
        }
        val launched = runCatching { context.startActivity(open) }.isSuccess
        if (launched) return

        NotificationHelper.ensureChannels(context)
        val pending = PendingIntent.getActivity(
            context,
            command.hashCode(),
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, NotificationHelper.CHANNEL_REMINDERS)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Commande différée prête")
            .setContentText(command)
            .setStyle(NotificationCompat.BigTextStyle().bigText(command))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(command.hashCode(), notification)
        }
    }

    companion object {
        const val EXTRA_COMMAND = "deferred_command"
    }
}
