package com.nexus.assistant.android

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.view.KeyEvent
import com.nexus.assistant.AndroidReminderReceiver
import com.nexus.assistant.core.ToolResult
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

    /**
     * Ouvre une app depuis le contexte hors-application, avec le même moteur
     * de recherche que dans l'app (nettoyage des mots de remplissage, tolérance
     * aux fautes, demande de précision si plusieurs apps sont proches).
     */
    fun openApp(context: Context, name: String): String {
        val launcher = AndroidGateways.AndroidAppLauncher(context)
        return when (val resolved = launcher.resolve(name)) {
            is com.nexus.assistant.core.tools.AppLauncher.Resolved.Found ->
                when (val result = launcher.launch(resolved.packageName)) {
                    is ToolResult.Success -> "J'ai ouvert ${resolved.label}."
                    is ToolResult.Unavailable -> result.reason
                    is ToolResult.PermissionRequired -> result.message
                    is ToolResult.NotFound -> result.message
                    is ToolResult.InvalidInput -> result.message
                    is ToolResult.Cancelled -> result.message
                    is ToolResult.Failure -> result.message
                }
            is com.nexus.assistant.core.tools.AppLauncher.Resolved.Ambiguous ->
                com.nexus.assistant.core.tools.AppSearch.clarificationMessage(resolved.candidates)
            is com.nexus.assistant.core.tools.AppLauncher.Resolved.NotFound ->
                "Aucune application « $name » trouvée sur ce téléphone."
            is com.nexus.assistant.core.tools.AppLauncher.Resolved.Error ->
                "Je n'ai pas pu chercher cette application."
        }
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

    /** Ouvre un panneau de réglages Android (Wi-Fi, Bluetooth, son...). */
    fun openSettings(context: Context, key: String): String = when (
        val result = AndroidGateways.AndroidSettingsLauncher(context).open(key)
    ) {
        is ToolResult.Success -> result.message
        is ToolResult.Unavailable -> result.reason
        is ToolResult.PermissionRequired -> result.message
        is ToolResult.NotFound -> result.message
        is ToolResult.InvalidInput -> result.message
        is ToolResult.Cancelled -> result.message
        is ToolResult.Failure -> result.message
    }

    /** Alarme système pré-remplie depuis la notification (même règle : visible). */
    fun alarm(context: Context, hour: Int, minute: Int): String = try {
        val intent = Intent(android.provider.AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(android.provider.AlarmClock.EXTRA_HOUR, hour)
            putExtra(android.provider.AlarmClock.EXTRA_MINUTES, minute)
            putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, "Nexus")
            putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        "Alarme préparée — valide-la dans l'application Horloge."
    } catch (_: Exception) {
        "Horloge indisponible sur cet appareil."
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
            // Même règle que le programmateur de rappels : exact si Android
            // l'autorise (API 31+ ne l'accorde plus d'office), sinon tolérant.
            if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
            }
        } catch (_: Exception) {
        }
    }

    fun scheduleTimer(context: Context, label: String, seconds: Long) {
        scheduleReminder(context, label.ifBlank { "Minuteur terminé" }, System.currentTimeMillis() + seconds * 1000L)
    }
}
