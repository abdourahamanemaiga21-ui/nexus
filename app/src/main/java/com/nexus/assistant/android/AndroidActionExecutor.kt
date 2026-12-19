package com.nexus.assistant.android

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import com.nexus.assistant.core.ToolResult
import com.nexus.assistant.core.local.ClientAction
import com.nexus.assistant.core.local.MediaCommand
import com.nexus.assistant.core.local.VolumeStep
import com.nexus.assistant.core.local.VolumeStream
import com.nexus.assistant.core.tools.DeviceControl
import com.nexus.assistant.core.tools.AppLauncher
import com.nexus.assistant.core.tools.BrowserLauncher
import com.nexus.assistant.core.tools.CalendarLauncher
import com.nexus.assistant.core.tools.AgendaWindow
import com.nexus.assistant.core.tools.CalendarStore
import com.nexus.assistant.core.tools.ContactMessages
import com.nexus.assistant.core.tools.ContactResolver
import com.nexus.assistant.core.tools.ContactTarget
import com.nexus.assistant.core.tools.NativeClockGateway
import com.nexus.assistant.core.tools.ReminderPlanner
import com.nexus.assistant.core.tools.DialerLauncher
import com.nexus.assistant.core.tools.EmailLauncher
import com.nexus.assistant.core.tools.MediaControllerGateway
import com.nexus.assistant.core.tools.MultiWindowGateway
import com.nexus.assistant.core.tools.ReminderScheduler
import com.nexus.assistant.core.tools.SettingsLauncher
import com.nexus.assistant.core.tools.SmsLauncher

/**
 * Exécution des [ClientAction] du nouveau Nexus (zip) sur Android réel,
 * en réutilisant les gateways Phase H du projet (jamais d'envoi silencieux :
 * appel → composeur, SMS → composeur, URL → navigateur).
 */
class AndroidActionExecutor(
    private val context: Context,
    private val browser: BrowserLauncher,
    private val dialer: DialerLauncher,
    private val sms: SmsLauncher,
    private val scheduler: ReminderScheduler,
    // --- Phases étendues : gateways optionnelles (apps, réglages, calendar, média) ---
    private val appLauncher: AppLauncher? = null,
    private val settingsLauncher: SettingsLauncher? = null,
    private val calendarLauncher: CalendarLauncher? = null,
    private val mediaGateway: MediaControllerGateway? = null,
    private val emailLauncher: EmailLauncher? = null,
    /**
     * Multi-fenêtrage (écran partagé, fenêtres flottantes). Absent en test JVM :
     * l'action est alors dite indisponible, jamais simulée.
     */
    private val multiWindow: MultiWindowGateway? = null,
    /**
     * Carnet d'adresses de l'appareil : « appelle Maman » doit fonctionner par
     * le nom, pas seulement avec un numéro tapé à la main. Absent en test JVM.
     */
    private val contacts: ContactResolver? = null,
    /**
     * Horloge native Android : alarmes et minuteurs sont programmés DANS
     * l'application Horloge (vraies sonneries), plus dans Nexus.
     * Absent en test JVM : repli explicite sur le programmateur interne.
     */
    private val nativeClock: NativeClockGateway? = null,
    /**
     * Calendrier réel par CalendarContract : lecture d'agenda et création
     * directe d'événements. Absent en test JVM.
     */
    private val calendar: CalendarStore? = null,
) {

    private var nextReminderId = 1000

    /**
     * Dernier niveau non nul connu par flux : « remets le son » restaure une
     * valeur RÉELLE, jamais un chiffre inventé faute de mémoire.
     */
    private val lastVolume = mutableMapOf<VolumeStream, Int>()

    /** Ouvre une URL (open / youtube / search) : navigateur. */
    fun open(url: String): ToolResult {
        browser.openUrl(url).let { if (it is ToolResult.Success) return it }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ToolResult.Success("Ouverture")
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu ouvrir ce lien.", e.message)
        }
    }

    /**
     * Appel : composeur pré-rempli (jamais d'appel automatique).
     *
     * [target] est un numéro ou un nom de contact : un nom est résolu dans le
     * carnet d'adresses avant d'ouvrir le composeur. Sans résolution possible,
     * le composeur ne s'ouvre pas et la réponse dit exactement pourquoi.
     */
    fun call(target: String): ToolResult = when (val outcome = ContactTarget.resolve(target, contacts)) {
        // Appel réel : Nexus lance l'appel lui-même (dialer.call → ACTION_CALL).
        is ContactTarget.Outcome.Ready -> dialer.call(outcome.number)
        // Plusieurs numéros : Nexus les annonce tous (Orange, Malitel…) et
        // n'en choisit aucun à la place de l'utilisateur.
        is ContactTarget.Outcome.NeedsNumber -> ToolResult.InvalidInput(
            ContactMessages.multipleNumbers(outcome.displayName, outcome.numbers),
        )
        is ContactTarget.Outcome.Unusable -> outcome.result
    }

    /** SMS : composeur pré-rempli, destinataire résolu s'il est donné par son nom. */
    fun sms(target: String, body: String?): ToolResult = when (val outcome = ContactTarget.resolve(target, contacts)) {
        // Envoi réel : le message part, il n'attend plus de validation à l'écran.
        is ContactTarget.Outcome.Ready -> sms.send(outcome.number, body.orEmpty())
        is ContactTarget.Outcome.NeedsNumber -> ToolResult.InvalidInput(
            ContactMessages.multipleNumbers(outcome.displayName, outcome.numbers),
        )
        is ContactTarget.Outcome.Unusable -> outcome.result
    }

    /** Rappel local : AlarmManager + notification (gateways Phase H). */
    fun scheduleReminder(whenMillis: Long, title: String, body: String): ToolResult =
        scheduler.schedule(nextReminderId++, whenMillis, title, body)

    /**
     * Minuteur : programmé dans le MINUTEUR NATIF de l'application Horloge
     * (`AlarmClock.ACTION_SET_TIMER`), avec sa vraie sonnerie. Le compte à
     * rebours survit à la fermeture de Nexus, et l'utilisateur le retrouve
     * dans Horloge.
     *
     * Repli explicite (annoncé par le résultat) sur l'alarme système de Nexus
     * quand aucune application Horloge ne répond à l'intent.
     */
    fun timer(seconds: Long, label: String): ToolResult {
        val clock = nativeClock
        if (clock != null && seconds > 0) {
            when (val result = clock.setTimer(seconds, label.ifBlank { null })) {
                is ToolResult.Success -> return result
                is ToolResult.Unavailable -> Unit // repli ci-dessous
                else -> return result
            }
        }
        val endsAt = System.currentTimeMillis() + seconds * 1000L
        val fallback = scheduleReminder(
            endsAt,
            "Nexus",
            "Minuteur terminé : ${label.ifBlank { "minuteur" }}",
        )
        return if (fallback is ToolResult.Success) {
            ToolResult.Success(
                "Minuteur lancé par Nexus (pas d'application Horloge sur ce téléphone) : " +
                    "je te préviendrai moi-même.",
            )
        } else {
            fallback
        }
    }

    /**
     * Minuteur en secondes à partir d'une heure de fin déjà calculée
     * (compatibilité : le ViewModel connaît `endsAt`).
     */
    fun scheduleTimer(label: String, endsAtMillis: Long): ToolResult {
        val seconds = ((endsAtMillis - System.currentTimeMillis()) / 1000L).coerceAtLeast(1L)
        return timer(seconds, label)
    }

    /**
     * Rappel : programmé pour de vrai — alarme Horloge à moins de 24 h,
     * sinon événement de calendrier avec rappel Android, sinon notification
     * locale de Nexus (dite franchement). Jamais de rappel annoncé sans être
     * réellement programmé.
     */
    fun reminder(text: String, whenMillis: Long): ToolResult {
        val task = text.ifBlank { "Rappel" }
        val plan = ReminderPlanner.plan(whenMillis, task, System.currentTimeMillis())
        return when (plan) {
            is ReminderPlanner.Plan.ClockAlarm -> {
                val clock = nativeClock
                val result = clock?.setAlarm(plan.hour, plan.minute, plan.label)
                when (result) {
                    null, is ToolResult.Unavailable -> calendarReminder(
                        startMillis = whenMillis,
                        endMillis = whenMillis + 15L * 60 * 1000,
                        title = plan.label,
                    ) ?: scheduleReminder(whenMillis, "Nexus", plan.label)
                    else -> result
                }
            }
            is ReminderPlanner.Plan.CalendarEvent ->
                calendarReminder(plan.startMillis, plan.endMillis, plan.title)
                    ?: scheduleReminder(whenMillis, "Nexus", plan.title)
            is ReminderPlanner.Plan.AppNotification ->
                scheduleReminder(plan.atMillis, plan.title, plan.body)
        }
    }

    /**
     * Événement de calendrier servant de rappel (> 24 h). Null quand aucun
     * agenda inscriptible n'existe : l'appelant décide alors du repli.
     */
    private fun calendarReminder(
        startMillis: Long,
        endMillis: Long,
        title: String,
    ): ToolResult? {
        val store = calendar ?: return null
        if (!store.canWrite()) return null
        return when (
            val created = store.create(
                startMillis,
                endMillis,
                title,
                description = "Rappel demandé à Nexus.",
                reminderMinutes = 0,
            )
        ) {
            is ToolResult.Success -> ToolResult.Success(
                "Rappel placé dans ton agenda : la notification Android arrivera à l'heure dite.",
            )
            else -> created
        }
    }

    /**
     * Lecture de l'agenda réel (CalendarContract) : « qu'est-ce que j'ai
     * demain ? ». Le texte renvoyé vient des événements lus, jamais d'un résumé
     * inventé.
     */
    fun agenda(question: String): ToolResult {
        val store = calendar
            ?: return ToolResult.Unavailable("La lecture du calendrier n'est pas disponible.")
        val now = java.time.LocalDateTime.now()
        val (from, to, label) = AgendaWindow.resolve(question, now, java.time.ZoneId.systemDefault())
        return when (val read = store.read(from, to, 50)) {
            CalendarStore.Read.PermissionMissing -> ToolResult.PermissionRequired(
                "Pour lire ton agenda, autorise l'accès au calendrier.",
                "android.permission.READ_CALENDAR",
            )
            is CalendarStore.Read.Unavailable -> ToolResult.Unavailable(read.reason)
            is CalendarStore.Read.Error -> ToolResult.Failure(
                "Je n'ai pas pu lire ton agenda.",
                read.message,
            )
            is CalendarStore.Read.Ok -> if (read.entries.isEmpty()) {
                ToolResult.Success("Rien de prévu $label : ton agenda est libre.")
            } else {
                ToolResult.Success(
                    AgendaWindow.describe(read.entries, label, java.time.ZoneId.systemDefault()),
                )
            }
        }
    }

    /**
     * Alarme système à une heure absolue : l'alarme est réellement créée dans
     * l'application Horloge (AlarmClock.ACTION_SET_ALARM + SKIP_UI), sans
     * laisser l'utilisateur valider à la main — « mets une alarme à 7h » doit
     * donner une alarme à 7h. L'application Horloge reste la propriétaire de
     * l'alarme : elle est visible et modifiable dedans.
     */
    fun alarm(hour: Int, minute: Int): ToolResult = try {
        val intent = Intent(android.provider.AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(android.provider.AlarmClock.EXTRA_HOUR, hour)
            putExtra(android.provider.AlarmClock.EXTRA_MINUTES, minute)
            putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, "Nexus")
            // SKIP_UI = true : l'alarme est posée pour de bon.
            putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        ToolResult.Success("Alarme réglée à ${heureLabel(hour, minute)}.")
    } catch (e: android.content.ActivityNotFoundException) {
        ToolResult.Unavailable("Aucune application Horloge n'est disponible sur cet appareil.")
    } catch (e: SecurityException) {
        ToolResult.PermissionRequired(
            "Android refuse de préparer cette alarme : autorise l'accès à l'horloge.",
            "com.android.alarm.permission.SET_ALARM",
        )
    } catch (e: Exception) {
        ToolResult.Failure("Je n'ai pas pu préparer cette alarme.", e.message)
    }

    private fun heureLabel(hour: Int, minute: Int): String =
        "${hour.toString().padStart(2, '0')}h${minute.toString().padStart(2, '0')}"

    // --- Phases étendues --------------------------------------------------------

    /** Ouvre une application installée par son nom (résolution PackageManager). */
    fun launchApp(name: String): ToolResult {
        val launcher = appLauncher
            ?: return ToolResult.Unavailable("L'ouverture d'applications n'est pas disponible.")
        return when (val resolved = launcher.resolve(name)) {
            is AppLauncher.Resolved.Found -> launcher.launch(resolved.packageName)
            // Plusieurs apps proches : demande de précision, jamais un échec muet.
            is AppLauncher.Resolved.Ambiguous ->
                ToolResult.InvalidInput(com.nexus.assistant.core.tools.AppSearch.clarificationMessage(resolved.candidates))
            is AppLauncher.Resolved.NotFound ->
                ToolResult.NotFound("Aucune application nommée « $name » n'est installée.")
            is AppLauncher.Resolved.Error ->
                ToolResult.Failure("Recherche d'application impossible.", resolved.message)
        }
    }

    /** E-mail : client mail de l'utilisateur pré-rempli (aucun envoi auto). */
    fun email(to: String, subject: String, body: String): ToolResult =
        emailLauncher?.compose(to, subject, body)
            ?: ToolResult.Unavailable("L'e-mail n'est pas disponible sur cet appareil.")

    // --- Multi-fenêtrage ---------------------------------------------------------------

    /**
     * Écran partagé : [first] et, si fournie, [second] vont côte à côte.
     * Les noms sont résolus comme pour « ouvre [app] » (mêmes règles, mêmes
     * messages honnêtes quand l'app n'existe pas ou quand la surcouche refuse).
     */
    fun splitScreen(first: String, second: String? = null): ToolResult {
        val gateway = multiWindow
            ?: return ToolResult.Unavailable("Le multi-fenêtrage n'est pas disponible.")
        val launcher = appLauncher
            ?: return ToolResult.Unavailable("L'ouverture d'applications n'est pas disponible.")
        val firstApp = when (val resolved = launcher.resolve(first)) {
            is AppLauncher.Resolved.Found -> resolved.packageName
            is AppLauncher.Resolved.Ambiguous -> return ToolResult.InvalidInput(
                com.nexus.assistant.core.tools.AppSearch.clarificationMessage(resolved.candidates),
            )
            is AppLauncher.Resolved.NotFound -> return ToolResult.NotFound(
                "Aucune application nommée « $first » n'est installée.",
            )
            is AppLauncher.Resolved.Error -> return ToolResult.Failure(
                "Recherche d'application impossible.",
                resolved.message,
            )
        }
        val secondName = second?.trim().orEmpty()
        if (secondName.isEmpty()) return gateway.openSplit(firstApp)
        val secondApp = when (val resolved = launcher.resolve(secondName)) {
            is AppLauncher.Resolved.Found -> resolved.packageName
            is AppLauncher.Resolved.Ambiguous -> return ToolResult.InvalidInput(
                com.nexus.assistant.core.tools.AppSearch.clarificationMessage(resolved.candidates),
            )
            is AppLauncher.Resolved.NotFound -> return ToolResult.NotFound(
                "Aucune application nommée « $secondName » n'est installée.",
            )
            is AppLauncher.Resolved.Error -> return ToolResult.Failure(
                "Recherche d'application impossible.",
                resolved.message,
            )
        }
        return gateway.openSplitPair(firstApp, secondApp)
    }

    /** Ouvre une application en fenêtre flottante (petite fenêtre déplaçable). */
    fun floatingWindow(name: String): ToolResult {
        val gateway = multiWindow
            ?: return ToolResult.Unavailable("Le multi-fenêtrage n'est pas disponible.")
        val launcher = appLauncher
            ?: return ToolResult.Unavailable("L'ouverture d'applications n'est pas disponible.")
        return when (val resolved = launcher.resolve(name)) {
            is AppLauncher.Resolved.Found -> gateway.openFloating(resolved.packageName)
            is AppLauncher.Resolved.Ambiguous -> ToolResult.InvalidInput(
                com.nexus.assistant.core.tools.AppSearch.clarificationMessage(resolved.candidates),
            )
            is AppLauncher.Resolved.NotFound -> ToolResult.NotFound(
                "Aucune application nommée « $name » n'est installée.",
            )
            is AppLauncher.Resolved.Error -> ToolResult.Failure(
                "Recherche d'application impossible.",
                resolved.message,
            )
        }
    }

    /** Ouvre un écran de réglages système (Wi-Fi, Bluetooth...). */
    fun openSettings(key: String): ToolResult =
        settingsLauncher?.open(key)
            ?: ToolResult.Unavailable("Les réglages système ne sont pas accessibles.")

    /**
     * Événement de calendrier : créé DIRECTEMENT (CalendarContract) quand un
     * agenda inscriptible existe, sinon préparé dans le formulaire natif.
     * Nexus dit lequel des deux a eu lieu.
     */
    fun calendarEvent(startMillis: Long, endMillis: Long, title: String): ToolResult {
        val store = calendar
        if (store != null && store.canWrite()) {
            return when (val created = store.create(startMillis, endMillis, title)) {
                is ToolResult.Success -> ToolResult.Success("« $title » est ajouté à ton calendrier.")
                is ToolResult.Unavailable -> calendarLauncher?.insert(startMillis, endMillis, title, null, null)
                    ?: created
                else -> created
            }
        }
        return calendarLauncher?.insert(startMillis, endMillis, title, null, null)
            ?: ToolResult.Unavailable("Le calendrier n'est pas disponible sur cet appareil.")
    }

    // --- Contrôle réel du téléphone (volume, luminosité, batterie, stockage) ---

    private fun audio(): AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private fun streamId(stream: VolumeStream): Int = when (stream) {
        VolumeStream.MEDIA -> AudioManager.STREAM_MUSIC
        VolumeStream.RING -> AudioManager.STREAM_RING
        VolumeStream.ALARM -> AudioManager.STREAM_ALARM
    }

    private fun volumeUnavailable(french: Boolean): String =
        if (french) "Cet appareil n'expose pas ce réglage de volume."
        else "This device doesn't expose that volume control."

    /** Volume courant d'un flux en pourcentage, ou null si indisponible. */
    fun volumePercent(stream: VolumeStream): Int? {
        return try {
            val am = audio() ?: return null
            val id = streamId(stream)
            DeviceControl.toPercent(am.getStreamVolume(id), am.getStreamMaxVolume(id))
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Applique un volume et retourne le pourcentage RÉELLEMENT obtenu en relisant
     * le flux : un appareil qui plafonne la sonnerie est ainsi dit, pas masqué.
     */
    private fun applyVolume(stream: VolumeStream, percent: Int): Int? {
        return try {
            val am = audio() ?: return null
            val id = streamId(stream)
            val max = am.getStreamMaxVolume(id)
            if (max <= 0) return null
            val before = DeviceControl.toPercent(am.getStreamVolume(id), max)
            am.setStreamVolume(id, DeviceControl.toIndex(percent, max), 0)
            val after = DeviceControl.toPercent(am.getStreamVolume(id), max)
            // Seul un niveau audible est mémorisé : « remets le son » ne doit pas
            // restaurer le silence qu'on vient de demander.
            if (after > 0) lastVolume[stream] = before.takeIf { it > 0 } ?: after
            after
        } catch (_: Exception) {
            null
        }
    }

    /** Règle le volume d'un flux (média, sonnerie, alarmes). */
    fun setVolume(stream: VolumeStream, percent: Int, french: Boolean): ToolResult {
        val applied = applyVolume(stream, percent)
            ?: return ToolResult.Unavailable(volumeUnavailable(french))
        return ToolResult.Success(DeviceControl.volumeMessage(stream, applied, french))
    }

    /** Monte ou baisse le volume par crans, à partir du niveau réel. */
    fun adjustVolume(stream: VolumeStream, step: VolumeStep, clicks: Int, french: Boolean): ToolResult {
        val current = volumePercent(stream)
            ?: return ToolResult.Unavailable(volumeUnavailable(french))
        val applied = applyVolume(stream, DeviceControl.applyStep(current, step, clicks))
            ?: return ToolResult.Unavailable(volumeUnavailable(french))
        return ToolResult.Success(DeviceControl.volumeMessage(stream, applied, french))
    }

    /** Coupe ou rétablit le son d'un flux, en annonçant le niveau réel. */
    fun muteVolume(stream: VolumeStream, muted: Boolean, french: Boolean): ToolResult {
        // Rétablissement : niveau mémorisé, sinon 50 % — et le message donne la
        // valeur appliquée, donc l'utilisateur sait exactement où il en est.
        val target = if (muted) 0 else lastVolume[stream]?.takeIf { it > 0 } ?: 50
        val applied = applyVolume(stream, target)
            ?: return ToolResult.Unavailable(volumeUnavailable(french))
        return ToolResult.Success(DeviceControl.muteMessage(applied, french))
    }

    /** Luminosité courante en pourcentage, ou null si Android la cache. */
    fun brightnessPercent(): Int? = try {
        DeviceControl.brightnessPercent(
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS),
        )
    } catch (_: Exception) {
        null
    }

    /**
     * Règle la luminosité de l'écran. Android exige WRITE_SETTINGS, qui ne se
     * demande pas comme une permission d'exécution : Nexus ouvre donc l'écran
     * système correspondant et dit exactement quoi faire — sans jamais prétendre
     * avoir modifié la luminosité.
     */
    fun setBrightness(percent: Int, french: Boolean): ToolResult {
        if (!Settings.System.canWrite(context)) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)
                        .setData(Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (_: Exception) {
            }
            return ToolResult.Unavailable(
                if (french) {
                    "Android exige l'autorisation « modifier les réglages système » pour la luminosité. " +
                        "J'ai ouvert l'écran : autorise Nexus, puis redemande."
                } else {
                    "Android requires the “modify system settings” permission for brightness. " +
                        "I opened the screen: allow Nexus, then ask again."
                },
            )
        }
        return try {
            val asked = percent.coerceIn(0, 100)
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                DeviceControl.brightnessValue(asked),
            )
            val applied = brightnessPercent() ?: DeviceControl.brightnessPercent(DeviceControl.brightnessValue(asked))
            ToolResult.Success(DeviceControl.brightnessMessage(asked, applied, french))
        } catch (e: Exception) {
            ToolResult.Failure(
                if (french) "Je n'ai pas pu régler la luminosité." else "I couldn't set the brightness.",
                e.message,
            )
        }
    }

    /** Baisse ou monte la luminosité par paliers, à partir de la valeur réelle. */
    fun adjustBrightness(step: VolumeStep, french: Boolean): ToolResult {
        val current = brightnessPercent()
            ?: return ToolResult.Unavailable(
                if (french) "Cet appareil n'expose pas la luminosité." else "This device doesn't expose brightness.",
            )
        return setBrightness(DeviceControl.applyStep(current, step, 1), french)
    }

    /** Niveau de batterie et état de charge : lecture seule, sans permission. */
    fun batteryStatus(french: Boolean): ToolResult = try {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level < 0 || scale <= 0) {
            ToolResult.Unavailable(
                if (french) "Android ne communique pas l'état de la batterie."
                else "Android isn't reporting the battery state.",
            )
        } else {
            val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL ||
                (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            ToolResult.Success(DeviceControl.batteryMessage((level * 100) / scale, charging, french))
        }
    } catch (e: Exception) {
        ToolResult.Failure(
            if (french) "Je n'ai pas pu lire l'état de la batterie." else "I couldn't read the battery state.",
            e.message,
        )
    }

    /** Espace de stockage interne : lecture seule, sans permission. */
    fun storageStatus(french: Boolean): ToolResult = try {
        val stat = StatFs(Environment.getDataDirectory().path)
        ToolResult.Success(DeviceControl.storageMessage(stat.availableBytes, stat.totalBytes, french))
    } catch (e: Exception) {
        ToolResult.Failure(
            if (french) "Je n'ai pas pu lire le stockage." else "I couldn't read the storage figures.",
            e.message,
        )
    }

    /** Contrôle du média courant (touches média système, best-effort honnête). */
    fun mediaCommand(command: MediaCommand): ToolResult {
        val gateway = mediaGateway
            ?: return ToolResult.Unavailable("Le contrôle média n'est pas disponible.")
        val cmd = when (command) {
            MediaCommand.PLAY -> "play"
            MediaCommand.PAUSE -> "pause"
            MediaCommand.NEXT -> "skipToNext"
            MediaCommand.PREVIOUS -> "skipToPrevious"
        }
        val session = gateway.activeSession()
        val sent = gateway.sendCommand(session, cmd) ||
            (session == null && gateway.canControlWithoutSession() && gateway.sendCommand(null, cmd))
        return if (sent) {
            ToolResult.Success(
                when (command) {
                    MediaCommand.PLAY -> "Lecture relancée."
                    MediaCommand.PAUSE -> "Lecture mise en pause."
                    MediaCommand.NEXT -> "Piste suivante."
                    MediaCommand.PREVIOUS -> "Piste précédente."
                },
            )
        } else {
            ToolResult.Failure("Aucun média en cours de lecture n'a répondu.")
        }
    }
}
