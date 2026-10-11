package com.nexus.assistant.core

/**
 * Les états visibles de Nexus, partagés entre l'UI et le cerveau.
 * ERROR couvre tout échec (IA, outils, interne) à afficher tel quel.
 */
enum class NexusState { IDLE, LISTENING, THINKING, SPEAKING, EXECUTING, ERROR }

/**
 * Rôle d'un message de conversation : côté utilisateur ou côté Nexus.
 * Mapping direct vers les rôles IA (user/model) via ContextBridge.
 */
enum class NexusRole { USER, ASSISTANT }

/**
 * Un message de conversation : rôle, contenu, horodatage.
 * La persistance complète (Phase L) prendra appui sur ce modèle : il ne
 * dépend ni d'Android ni d'un fournisseur IA.
 */
data class NexusMessage(
    val fromUser: Boolean,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
) {
    /** Rôle explicite, dérivé de [fromUser] (rétrocompatible Phase D). */
    val role: NexusRole get() = if (fromUser) NexusRole.USER else NexusRole.ASSISTANT
}

/**
 * Intention détectée dans une entrée utilisateur.
 * Chaque valeur décrit une famille d'actions que Nexus saura exécuter,
 * sans présager de l'outil concret qui la réalisera.
 *
 * Phase H : intentions média et navigation affinées, sans casser les
 * valeurs existantes (les ordinaux des valeurs d'origine sont conservés).
 */
enum class NexusIntent {
    CHAT,
    OPEN_APP,
    SYSTEM_ACTION,
    SEARCH_WEB,
    WEATHER,
    CALL,
    SMS,
    REMINDER,
    CALENDAR,
    MEDIA,
    UNKNOWN,

    // --- Phase H : intentions plus fines, ajoutées en fin d'énumération ---

    /** Ouverture d'une URL explicite ("va sur google.com"). */
    OPEN_URL,
    /** Ouverture des réglages système (Wi-Fi, Bluetooth, écran...). */
    DEVICE_SETTINGS,
    /** Lecture / reprise du média courant. */
    MEDIA_PLAY,
    /** Pause du média courant. */
    MEDIA_PAUSE,
    /** Piste suivante. */
    MEDIA_NEXT,
    /** Piste précédente. */
    MEDIA_PREVIOUS,
    /** Envoi d'un e-mail (préparé, jamais envoyé en silence). */
    EMAIL,
}

/** Paramètres extraits de l'entrée utilisateur pour une intention donnée. */
data class NexusAction(
    val intent: NexusIntent,
    /** Nom de l'outil censé réaliser l'action (ex: "AppManager"). */
    val toolName: String,
    /** Paramètres libres de l'action (ex: appName="whatsapp", contact="maman"). */
    val parameters: Map<String, String> = emptyMap(),
)

/**
 * Intentions dont l'exécution touche la vie privée ou le réseau téléphonique :
 * elles exigent une confirmation utilisateur explicite avant [ToolRegistry].
 * Phase H : les SMS et e-mails préparés restent sensibles même si Android
 * affiche ensuite sa propre interface de vérification.
 */
val SENSITIVE_INTENTS: Set<NexusIntent> = setOf(
    NexusIntent.CALL,
    NexusIntent.SMS,
    NexusIntent.EMAIL,
)

/**
 * Contexte d'exécution transmis au cerveau : ce que Nexus sait au moment
 * où il analyse l'entrée. Aucune dépendance Android ni IA ici.
 */
data class NexusContext(
    val userInput: String,
    val history: List<NexusMessage> = emptyList(),
    val currentState: NexusState = NexusState.IDLE,
    /** Identité de session permettant plus tard de persister la mémoire. */
    val sessionId: String = "default",
) {
    /** Derniers messages, pour borner le contexte envoyé à une future IA. */
    fun recentMessages(count: Int): List<NexusMessage> = history.takeLast(count)
}

/**
 * Statut machine d'un [ToolResult] : la UI et les tests peuvent distinguer
 * "introuvable" de "permission refusée" de "erreur Android" sans analyser
 * le texte, qui reste la seule surface utilisateur.
 */
enum class ToolStatus { SUCCESS, UNAVAILABLE, PERMISSION_REQUIRED, NOT_FOUND, INVALID_INPUT, CANCELLED, ERROR }

/**
 * Résultat d'une action d'outil, honnête : succès, indisponible ou échec.
 * Aucune stack trace ni détail technique ne transitent par [message] :
 * c'est un texte destiné directement à l'utilisateur.
 */
sealed interface ToolResult {
    /** Statut typé, dérivable par la UI (ex: barre "Accorder la permission"). */
    val status: ToolStatus

    data class Success(val message: String) : ToolResult {
        override val status: ToolStatus get() = ToolStatus.SUCCESS
    }

    data class Unavailable(val reason: String) : ToolResult {
        override val status: ToolStatus get() = ToolStatus.UNAVAILABLE
    }

    /** Permission runtime manquante : la UI peut proposer d'ouvrir les réglages. */
    data class PermissionRequired(val message: String, val permission: String) : ToolResult {
        override val status: ToolStatus get() = ToolStatus.PERMISSION_REQUIRED
    }

    /** Ressource introuvable (app absente, contact inconnu) : pas une erreur système. */
    data class NotFound(val message: String) : ToolResult {
        override val status: ToolStatus get() = ToolStatus.NOT_FOUND
    }

    /** Entrée incomplète ou invalide (heure ambiguë, numéro vide...). */
    data class InvalidInput(val message: String) : ToolResult {
        override val status: ToolStatus get() = ToolStatus.INVALID_INPUT
    }

    /** Action annulée avant effet (par l'utilisateur ou par Android). */
    data class Cancelled(val message: String) : ToolResult {
        override val status: ToolStatus get() = ToolStatus.CANCELLED
    }

    /** Échec technique : message utilisateur clair, détail conservé à part. */
    data class Failure(val message: String, val detail: String? = null) : ToolResult {
        override val status: ToolStatus get() = ToolStatus.ERROR
    }
}

/**
 * Réponse structurée produite par NexusBrain.
 * La UI et la voix consomment ce modèle, jamais la logique interne.
 */
data class NexusResponse(
    val text: String,
    val intent: NexusIntent,
    val state: NexusState,
    /** Action à réaliser, présente seulement si l'intention en requiert une. */
    val action: NexusAction? = null,
    /** Action sensible : l'exécution exige une confirmation utilisateur explicite. */
    val requiresConfirmation: Boolean = false,
    val error: String? = null,
    /** Permission runtime manquante : la UI peut proposer d'ouvrir les réglages. */
    val permissionNeeded: String? = null,
) {
    val isError: Boolean get() = error != null
}
