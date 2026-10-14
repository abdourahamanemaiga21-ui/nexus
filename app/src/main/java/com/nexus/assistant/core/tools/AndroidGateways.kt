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
