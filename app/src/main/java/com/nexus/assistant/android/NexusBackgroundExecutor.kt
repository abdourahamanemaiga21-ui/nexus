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
                // Rappel : alarme Horloge si l'instant est dans les 24 h, sinon
                // événement de calendrier avec rappel Android, sinon notification.
                is ClientAction.Reminder -> reminder(context, action.text, action.whenMillis)
                // Minuteur : minuteur natif de l'application Horloge.
                is ClientAction.Timer -> timer(context, action.seconds.toLong(), action.label)
                else -> Unit
            }
        }
    }

    /** Rappel hors-application, avec le même choix natif que dans l'application. */
    private fun reminder(context: Context, text: String, whenMillis: Long) {
        val plan = com.nexus.assistant.core.tools.ReminderPlanner.plan(
            whenMillis,
            text,
            System.currentTimeMillis(),
        )
        when (plan) {
            is com.nexus.assistant.core.tools.ReminderPlanner.Plan.ClockAlarm -> {
                val clock = AndroidGateways.AndroidNativeClockGateway(context)
                if (clock.setAlarm(plan.hour, plan.minute, plan.label) !is ToolResult.Success) {
                    scheduleReminder(context, plan.label, whenMillis)
                }
            }
            is com.nexus.assistant.core.tools.ReminderPlanner.Plan.CalendarEvent -> {
                val store = AndroidGateways.AndroidCalendarStore(context)
                val created = if (store.canWrite()) {
                    store.create(
                        plan.startMillis,
                        plan.endMillis,
                        plan.title,
                        description = "Rappel demandé à Nexus.",
                        reminderMinutes = 0,
                    )
                } else {
                    null
                }
                if (created !is ToolResult.Success) scheduleReminder(context, plan.title, whenMillis)
            }
            is com.nexus.assistant.core.tools.ReminderPlanner.Plan.AppNotification ->
                scheduleReminder(context, plan.title, plan.atMillis)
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
    fun openSettings(context: Context, key: String): String =
        describe(AndroidGateways.AndroidSettingsLauncher(context).open(key))

    /** Phrase lisible pour n'importe quel résultat d'action. */
    private fun describe(result: ToolResult): String = when (result) {
        is ToolResult.Success -> result.message
        is ToolResult.Unavailable -> result.reason
        is ToolResult.PermissionRequired -> result.message
        is ToolResult.NotFound -> result.message
        is ToolResult.InvalidInput -> result.message
        is ToolResult.Cancelled -> result.message
        is ToolResult.Failure -> result.message
    }

    /** Même exécuteur que l'application (gateways Phase H complètes). */
    private fun executor(context: Context): AndroidActionExecutor = AndroidActionExecutor(
        context = context,
        browser = AndroidGateways.AndroidBrowserLauncher(context),
        dialer = AndroidGateways.AndroidDialerLauncher(context),
        sms = AndroidGateways.AndroidSmsLauncher(context),
        scheduler = AndroidGateways.AndroidReminderScheduler(context),
        appLauncher = AndroidGateways.AndroidAppLauncher(context),
        settingsLauncher = AndroidGateways.AndroidSettingsLauncher(context),
        calendarLauncher = AndroidGateways.AndroidCalendarLauncher(context),
        mediaGateway = AndroidGateways.AndroidMediaControllerGateway(context),
        emailLauncher = AndroidGateways.AndroidEmailLauncher(context),
        contacts = AndroidGateways.AndroidContactResolver(context),
        multiWindow = AndroidGateways.AndroidMultiWindowGateway(context),
        nativeClock = AndroidGateways.AndroidNativeClockGateway(context),
        calendar = AndroidGateways.AndroidCalendarStore(context),
    )

    /**
     * Contrôle réel du téléphone depuis la notification (volume, luminosité,
     * batterie, stockage) — même exécuteur que dans l'app, messages relus
     * après l'appel système.
     */
    fun device(context: Context, local: LocalIntent, french: Boolean): String {
        val ex = executor(context)
        return describe(
            when (local) {
                is LocalIntent.SetVolume -> ex.setVolume(local.stream, local.percent, french)
                is LocalIntent.AdjustVolume ->
                    ex.adjustVolume(local.stream, local.step, local.clicks, french)
                is LocalIntent.MuteVolume -> ex.muteVolume(local.stream, local.muted, french)
                is LocalIntent.SetBrightness -> ex.setBrightness(local.percent, french)
                is LocalIntent.AdjustBrightness -> ex.adjustBrightness(local.step, french)
                is LocalIntent.BatteryStatus -> ex.batteryStatus(french)
                is LocalIntent.StorageStatus -> ex.storageStatus(french)
                else -> ToolResult.Unavailable(
                    if (french) "Ouvre Nexus pour cette action." else "Open Nexus for this.",
                )
            },
        )
    }

    /**
     * Alarme posée dans l'application Horloge (vraie sonnerie), depuis
     * hors-application comme depuis l'écran : même intention, même honnêteté.
     */
    fun alarm(context: Context, hour: Int, minute: Int): String = describe(
        AndroidGateways.AndroidNativeClockGateway(context).setAlarm(hour, minute, "Nexus"),
    )

    /** Minuteur natif dans Horloge (ACTION_SET_TIMER), depuis hors-application. */
    fun timer(context: Context, seconds: Long, label: String): String = describe(
        AndroidGateways.AndroidNativeClockGateway(context).setTimer(seconds, label.ifBlank { null }),
    )

    /** Écran partagé depuis la notification (mêmes gateways que dans l'app). */
    fun splitScreen(context: Context, first: String, second: String?, fr: Boolean): String =
        describe(executor(context).splitScreen(first, second))
            .ifBlank { if (fr) "Écran partagé indisponible." else "Split screen unavailable." }

    /** Fenêtre flottante depuis la notification. */
    fun floatingWindow(context: Context, name: String, fr: Boolean): String =
        describe(executor(context).floatingWindow(name))
            .ifBlank { if (fr) "Fenêtre flottante indisponible." else "Floating window unavailable." }

    /**
     * Événement de calendrier depuis hors-application : écrit directement par
     * CalendarContract quand un agenda inscriptible existe, sinon formulaire.
     */
    fun calendar(context: Context, event: LocalIntent.CalendarEvent): String =
        describe(executor(context).calendarEvent(event.startMillis, event.endMillis, event.title))

    /** Lecture de l'agenda réel depuis hors-application. */
    fun agenda(context: Context, question: String): String =
        describe(executor(context).agenda(question))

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
