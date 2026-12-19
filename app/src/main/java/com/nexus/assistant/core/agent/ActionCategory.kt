package com.nexus.assistant.core.agent

/**
 * Catégories d'actions sensibles, autorisées UNE SEULE FOIS.
 *
 * Avant : chaque appel, chaque SMS redemandait confirmation. Maintenant :
 * la première action d'une catégorie demande une autorisation globale, puis
 * toutes les actions suivantes de la même catégorie s'exécutent directement,
 * jusqu'au bout (l'appel est lancé, le message est envoyé).
 *
 * 100 % pur Kotlin : testable en JVM.
 */
enum class ActionCategory(val id: String) {

    /** Appels téléphoniques sortants. */
    CALLS("calls"),

    /** SMS et messages (WhatsApp inclus). */
    MESSAGES("messages"),

    /** E-mails. */
    EMAIL("email"),

    /** Écritures au calendrier. */
    CALENDAR("calendar"),

    /**
     * Pilotage de l'écran (accessibilité) : toucher, défiler, revenir.
     * Autoriser cette catégorie UNE fois rend le guidage vocal multi-étapes
     * fluide (« entre dans WhatsApp, clique sur Envoyer ») : Nexus ne redemande
     * plus à chaque geste, mais seulement au premier. Une action destructive
     * reste détectée séparément par SecurityPolicy.
     */
    SCREEN("screen");

    /**
     * Ce que la demande d'autorisation annonce : une fois, et ce qui se passe
     * ensuite. L'utilisateur doit savoir qu'il n'aura plus à confirmer.
     */
    fun request(fr: Boolean): String = when (this) {
        CALLS -> if (fr) {
            "Autoriser les appels ? Je te le demande une seule fois : ensuite je compose et je lance l'appel moi-même."
        } else {
            "Allow calls? I'll ask only once: after that I dial and place the call myself."
        }
        MESSAGES -> if (fr) {
            "Autoriser l'envoi de messages ? Une seule fois : ensuite j'écris et j'envoie les SMS moi-même."
        } else {
            "Allow sending messages? Only once: after that I write and send texts myself."
        }
        EMAIL -> if (fr) {
            "Autoriser les e-mails ? Une seule fois : ensuite je prépare les e-mails sans redemander."
        } else {
            "Allow emails? Only once: after that I prepare emails without asking again."
        }
        CALENDAR -> if (fr) {
            "Autoriser les ajouts au calendrier ? Une seule fois : ensuite je les ajoute sans redemander."
        } else {
            "Allow calendar entries? Only once: after that I add them without asking again."
        }
        SCREEN -> if (fr) {
            "Autoriser le pilotage de l'écran ? Une seule fois : ensuite je touche, je défile et je navigue " +
                "moi-même dans tes applications, étape par étape, sans te redemander à chaque geste."
        } else {
            "Allow screen control? Only once: after that I tap, scroll and navigate in your apps " +
                "step by step, without asking at every gesture."
        }
    }

    /** Confirmation courte après acceptation. */
    fun approved(fr: Boolean): String = when (this) {
        CALLS -> if (fr) "C'est noté : je lance désormais tes appels directement."
        else "Got it: I now place your calls directly."
        MESSAGES -> if (fr) "C'est noté : j'envoie désormais tes messages directement."
        else "Got it: I now send your messages directly."
        EMAIL -> if (fr) "C'est noté : je prépare désormais tes e-mails directement."
        else "Got it: I now prepare your emails directly."
        CALENDAR -> if (fr) "C'est noté : j'ajoute désormais tes événements directement."
        else "Got it: I now add your events directly."
        SCREEN -> if (fr) "C'est noté : je pilote désormais l'écran étape par étape sans redemander."
        else "Got it: I now drive the screen step by step without asking again."
    }

    companion object {
        /** Catégorie d'une action demandée par l'IA ([com.nexus.assistant.core.agent.ActionDirectives]). */
        fun of(action: String): ActionCategory? = when (action.lowercase()) {
            "call" -> CALLS
            "sms", "whatsapp", "message" -> MESSAGES
            "email" -> EMAIL
            "calendar" -> CALENDAR
            "tap", "scroll", "back", "home", "recents", "split_screen", "floating_app" -> SCREEN
            else -> null
        }

        /** Catégorie d'un outil de l'agent (mêmes noms que le vocabulaire du prompt). */
        fun ofTool(tool: String): ActionCategory? = of(tool)
    }
}
