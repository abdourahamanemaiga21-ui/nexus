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

/** Résultat d'une action d'outil, honnête : succès, indisponible ou échec. */
sealed interface ToolResult {
    data class Success(val message: String) : ToolResult
    data class Unavailable(val reason: String) : ToolResult
    data class Failure(val message: String) : ToolResult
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
) {
    val isError: Boolean get() = error != null
}
