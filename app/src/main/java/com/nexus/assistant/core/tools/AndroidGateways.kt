package com.nexus.assistant.core.tools

import com.nexus.assistant.core.ToolResult

/**
 * Couche Phase H — passerelles vers les effets Android réels.
 *
 * Chaque outil Nexus (NexusTool) décide QUOI faire ; une passerelle décrit
 * COMMENT l'effet Android est produit. Les implémentations réelles vivent
 * dans android/ (contexte, PackageManager, PendingIntent) ; les tests JVM
 * injectent des fakes. Rien ici ne dépend du SDK Android.
 *
 * Toute passerelle retourne un [ToolResult] exploitable, jamais d'exception :
 * les erreurs Android (SecurityException, ActivityNotFoundException...) sont
 * converties en résultats propres par les implémentations.
 */

/** Résolution + lancement d'application installée. */
interface AppLauncher {
    /** Résultat de recherche d'une app par nom/alias. */
    sealed interface Resolved {
        /** App trouvée : [packageName] est prêt pour [launch]. */
        data class Found(val packageName: String, val label: String) : Resolved

        /**
         * Plusieurs apps installées se ressemblent trop pour trancher
         * (ex. « WhatsApp » et « WhatsApp Business »). On demande laquelle
         * à l'utilisateur au lieu de deviner ou d'échouer.
         */
        data class Ambiguous(val candidates: List<String>) : Resolved

        /** Aucune app installée ne correspond. */
        data object NotFound : Resolved

        /** Recherche impossible (erreur PackageManager). */
        data class Error(val message: String) : Resolved
    }

    /** Trouve une app par nom ou alias parmi les apps installées. */
    fun resolve(query: String): Resolved

    /** Lance un package (activité lançable) ou une URL http(s). */
    fun launch(target: String): ToolResult
}

/** Ouverture des réglages système (Wi-Fi, Bluetooth, écran...). */
interface SettingsLauncher {
    /** Ouvre l'écran de réglages correspondant à la clé demandée. */
    fun open(key: String): ToolResult

    /** Ouvre la page système de l'application Nexus elle-même. */
    fun openAppDetails(): ToolResult
}

/** Composeur / appel téléphonique. */
interface DialerLauncher {
    /** Ouvre le composeur pré-rempli (jamais d'appel automatique ici). */
    fun dial(number: String): ToolResult

    /**
     * Lance l'appel direct. L'implémentation vérifie CALL_PHONE et retourne
     * [ToolResult.PermissionRequired] plutôt que de lever SecurityException.
     * (Phase H : [dial] est privilégié — plus sûr.)
     */
    fun call(number: String): ToolResult
}

/** SMS : envoi réel (une fois la catégorie autorisée), sinon composeur. */
interface SmsLauncher {
    /** Le corps peut être vide : Android ouvrira le composeur sur le destinataire. */
    fun compose(recipientAddress: String, body: String): ToolResult

    /**
     * Envoi réel du message par Nexus (SmsManager). Retourne
     * [ToolResult.PermissionRequired] avec SEND_SMS si Android ne l'accorde
     * pas encore, pour que l'utilisateur l'autorise une seule fois.
     */
    fun send(recipientAddress: String, body: String): ToolResult
}

/** Préparation d'un e-mail (client mail de l'utilisateur, aucun envoi auto). */
interface EmailLauncher {
    fun compose(to: String, subject: String, body: String): ToolResult
}

/** Ouverture d'URL / recherche web via le navigateur. */
interface BrowserLauncher {
    /** URL déjà construite : ouvre le navigateur. */
    fun openUrl(url: String): ToolResult
}

/**
 * Multi-fenêtrage : écran partagé (deux apps côte à côte) et fenêtres
 * flottantes. Toutes les méthodes sont honnêtes : quand la surcouche Android
 * ne propose pas la fonction (fréquent en freeform sur MIUI), le résultat le
 * dit — aucune fenêtre n'est prétendue ouverte sans l'être.
 */
interface MultiWindowGateway {

    /** true si l'appareil accepte l'écran partagé (Android 7+ et non désactivé). */
    fun supportsSplitScreen(): Boolean

    /** true si l'appareil accepte les fenêtres flottantes (freeform). */
    fun supportsFreeform(): Boolean

    /** Ouvre [packageName] dans un compartiment d'écran partagé. */
    fun openSplit(packageName: String): ToolResult

    /**
     * Ouvre [first] puis [second] côte à côte. Quand le système refuse le
     * second volet, le résultat le dit au lieu de le laisser croire.
     */
    fun openSplitPair(first: String, second: String): ToolResult

    /** Ouvre [packageName] en fenêtre flottante (petite fenêtre déplacable). */
    fun openFloating(packageName: String): ToolResult
}

/**
 * Horloge native de l'appareil : alarmes et minuteurs sont programmés DANS
 * l'application Horloge via [android.provider.AlarmClock.ACTION_SET_ALARM] et
 * [android.provider.AlarmClock.ACTION_SET_TIMER]. Conséquence voulue : la
 * sonnerie est celle du téléphone (vraie alarme, vrai minuteur), elle continue
 * si Nexus est tué, et elle est visible/modifiable dans Horloge.
 *
 * Nexus ne prétend jamais avoir programmé ce qu'il n'a pas programmé : chaque
 * méthode retourne [ToolResult.Unavailable] quand aucun écran d'horloge ne
 * répond à l'intent.
 */
interface NativeClockGateway {

    /** Alarme à HH:MM (occurrence la plus proche), libellé affiché dans Horloge. */
    fun setAlarm(hour: Int, minute: Int, label: String?): ToolResult

    /** Minuteur natif de [seconds] secondes (compte à rebours de l'Horloge). */
    fun setTimer(seconds: Long, label: String?): ToolResult
}

/** Un événement lu dans le calendrier de l'appareil (CalendarContract). */
data class CalendarEntry(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val location: String? = null,
    val calendarName: String? = null,
)

/**
 * Lecture et écriture réelles du calendrier Android (CalendarContract), sans
 * passer par un formulaire : Nexus lit les événements et crée directement les
 * siens. L'écriture exige WRITE_CALENDAR ; sans la permission, la passerelle
 * le dit ([ToolResult.PermissionRequired]) au lieu d'échouer en silence.
 */
interface CalendarStore {

    /** Résultat d'une lecture d'agenda. */
    sealed interface Read {
        data class Ok(val entries: List<CalendarEntry>) : Read
        data object PermissionMissing : Read
        data class Unavailable(val reason: String) : Read
        data class Error(val message: String) : Read
    }

    /** true si au moins un agenda inscriptible existe sur l'appareil. */
    fun canWrite(): Boolean

    /** Événements entre [fromMillis] et [toMillis] (bornes incluses), triés par début. */
    fun read(fromMillis: Long, toMillis: Long, limit: Int = 50): Read

    /**
     * Crée réellement l'événement. [reminderMinutes] ajoute une notification
     * Android [reminderMinutes] minutes avant le début (0 = à l'heure).
     */
    fun create(
        startMillis: Long,
        endMillis: Long,
        title: String,
        description: String? = null,
        location: String? = null,
        reminderMinutes: Int? = null,
    ): ToolResult
}

/** Programmation locale d'un rappel (AlarmManager côté Android). */
interface ReminderScheduler {
    /**
     * Programme la notification locale. [fireAtMillis] est garanti futur
     * par l'appelant (ReminderManager). Retourne Success une fois Android
     * confirmé, sans jamais prétendre plus.
     */
    fun schedule(id: Int, fireAtMillis: Long, title: String, body: String): ToolResult

    /** Liste des ids réellement programmés (debug/diagnostic, offline). */
    fun scheduledIds(): List<Int>
}

/** Pré-remplissage d'un événement via l'app Calendrier Android. */
interface CalendarLauncher {
    /**
     * Ouvre l'interface Android de création d'événement pré-remplie.
     * L'utilisateur vérifie et enregistre : Nexus ne prétend jamais avoir
     * enregistré l'événement lui-même.
     */
    fun insert(startMillis: Long, endMillis: Long, title: String, description: String?, location: String?): ToolResult
}

/**
 * Contrôle du média courant via les sessions média exposées par les apps.
 * [command] est une des commandes standardisées de MediaController
 * (play, pause, skipToNext, skipToPrevious) — le mapping reste côté Android.
 */
interface MediaControllerGateway {
    /** Session média contrôlable la plus pertinente, ou null si aucune. */
    fun activeSession(): Any?

    /**
     * true si l'implémentation peut quand même envoyer une commande sans
     * session identifiée (ex : touches média système). Permet à l'outil de
     * distinguer « aucune session » d'un contrôle best-effort honnête.
     */
    fun canControlWithoutSession(): Boolean

    /**
     * Envoie la commande à la session donnée. Retourne false si la session
     * n'existe plus ou refuse la commande (l'outil en déduira un échec propre).
     */
    fun sendCommand(session: Any?, command: String): Boolean

    /** Liste des commandes réellement acceptées par la session (diagnostic). */
    fun availableCommands(session: Any?): List<String>
}

/** Fournit l'heure de référence (injectable pour des tests déterministes). */
fun interface Clock {
    fun nowMillis(): Long
}
