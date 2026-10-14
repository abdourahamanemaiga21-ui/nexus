package com.nexus.assistant.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.nexus.assistant.core.ToolResult
import com.nexus.assistant.core.local.ClientAction
import com.nexus.assistant.core.local.MediaCommand
import com.nexus.assistant.core.tools.AppLauncher
import com.nexus.assistant.core.tools.BrowserLauncher
import com.nexus.assistant.core.tools.CalendarLauncher
import com.nexus.assistant.core.tools.ContactResolver
import com.nexus.assistant.core.tools.ContactTarget
import com.nexus.assistant.core.tools.DialerLauncher
import com.nexus.assistant.core.tools.EmailLauncher
import com.nexus.assistant.core.tools.MediaControllerGateway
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
     * Carnet d'adresses de l'appareil : « appelle Maman » doit fonctionner par
     * le nom, pas seulement avec un numéro tapé à la main. Absent en test JVM.
     */
    private val contacts: ContactResolver? = null,
) {

    private var nextReminderId = 1000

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
        is ContactTarget.Outcome.Unusable -> outcome.result
    }

    /** SMS : composeur pré-rempli, destinataire résolu s'il est donné par son nom. */
    fun sms(target: String, body: String?): ToolResult = when (val outcome = ContactTarget.resolve(target, contacts)) {
        // Envoi réel : le message part, il n'attend plus de validation à l'écran.
        is ContactTarget.Outcome.Ready -> sms.send(outcome.number, body.orEmpty())
        is ContactTarget.Outcome.Unusable -> outcome.result
    }

    /** Rappel local : AlarmManager + notification (gateways Phase H). */
    fun scheduleReminder(whenMillis: Long, title: String, body: String): ToolResult =
        scheduler.schedule(nextReminderId++, whenMillis, title, body)

    /**
     * Minuteur : programmé dans Android, pas seulement compté dans l'app.
     * La notification de fin arrive donc même si Nexus est en arrière-plan
     * ou tué par le système.
     */
    fun scheduleTimer(label: String, endsAtMillis: Long): ToolResult =
        scheduleReminder(
            endsAtMillis,
            "Nexus",
            "Minuteur terminé : ${label.ifBlank { "minuteur" }}",
        )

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

    /** Ouvre un écran de réglages système (Wi-Fi, Bluetooth...). */
    fun openSettings(key: String): ToolResult =
        settingsLauncher?.open(key)
            ?: ToolResult.Unavailable("Les réglages système ne sont pas accessibles.")

    /** Événement calendrier natif : pré-rempli, l'utilisateur enregistre. */
    fun calendarEvent(startMillis: Long, endMillis: Long, title: String): ToolResult =
        calendarLauncher?.insert(startMillis, endMillis, title, null, null)
            ?: ToolResult.Unavailable("Le calendrier n'est pas disponible sur cet appareil.")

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
