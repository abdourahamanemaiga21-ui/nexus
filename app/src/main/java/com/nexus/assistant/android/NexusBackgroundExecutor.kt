package com.nexus.assistant.android

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.view.KeyEvent
import com.nexus.assistant.AndroidReminderReceiver
import com.nexus.assistant.core.local.ClientAction
import com.nexus.assistant.core.local.LocalIntent
import com.nexus.assistant.core.local.MediaCommand

/**
 * Exécution d'actions locales depuis le contexte hors-application
 * (notification, tuile rapide) : même sémantique que l'exécuteur de
 * l'application, sans dépendre d'une Activity visible.
 */
object NexusBackgroundExecutor {

    fun apply(context: Context, actions: List<ClientAction>) {
        actions.forEach { action ->
            when (action) {
                is ClientAction.Reminder -> scheduleReminder(context, action.text, action.whenMillis)
                is ClientAction.Timer -> scheduleTimer(context, action.label, action.seconds.toLong())
                else -> Unit
            }
        }
    }

    fun openApp(context: Context, name: String): String {
        val pm = context.packageManager
        val wanted = name.trim().lowercase()
        var partial: String? = null
        for (app in pm.getInstalledApplications(0)) {
            val label = try { pm.getApplicationLabel(app).toString() } catch (_: Exception) { continue }
            val normalized = label.lowercase()
            when {
                normalized == wanted -> {
                    return launch(context, app.packageName, label)
                }
                partial == null && normalized.contains(wanted) -> partial = app.packageName
            }
        }
        partial?.let { return launch(context, it, it) }
        return "Aucune application « $name » trouvée sur ce téléphone."
    }

    private fun launch(context: Context, packageName: String, label: String): String = try {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return "« $label » n'a pas d'écran lançable."
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        "J'ai ouvert $label."
    } catch (_: Exception) {
        "Je n'ai pas pu ouvrir $label."
    }

    fun media(context: Context, command: MediaCommand): String = try {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val code = when (command) {
            MediaCommand.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaCommand.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaCommand.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaCommand.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        "Commande média envoyée."
    } catch (_: Exception) {
        "Contrôle média indisponible."
    }

    fun calendar(context: Context, event: LocalIntent.CalendarEvent): String = try {
        val intent = Intent(Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
            .putExtra(android.provider.CalendarContract.Events.TITLE, event.title)
            .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.startMillis)
            .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, event.endMillis)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        "Événement « ${event.title} » préparé dans le calendrier."
    } catch (_: Exception) {
        "Calendrier indisponible."
    }

    fun scheduleReminder(context: Context, label: String, atMillis: Long) {
        try {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, AndroidReminderReceiver::class.java)
                .putExtra(AndroidReminderReceiver.EXTRA_TITLE, "Nexus")
                .putExtra(AndroidReminderReceiver.EXTRA_BODY, label)
                .putExtra(AndroidReminderReceiver.EXTRA_ID, label.hashCode())
            val pending = PendingIntent.getBroadcast(
                context, label.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
        } catch (_: Exception) {
        }
    }

    fun scheduleTimer(context: Context, label: String, seconds: Long) {
        scheduleReminder(context, label.ifBlank { "Minuteur terminé" }, System.currentTimeMillis() + seconds * 1000L)
    }
}
