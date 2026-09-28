package com.nexus.assistant.core

/**
 * Un outil Nexus réalise une famille d'actions Android (apps, téléphone, web...).
 * Un outil non encore implémenté se déclare [available] = false et ne doit
 * jamais prétendre avoir exécuté une action.
 */
interface NexusTool {
    /** Nom stable utilisé par [NexusAction.toolName] et le registre. */
    val name: String

    /** Intentions que cet outil sait traiter. */
    val supportedIntents: Set<NexusIntent>

    /** false tant que l'implémentation Android réelle n'existe pas (Phase H+). */
    val isAvailable: Boolean

    /**
     * Exécute l'action. Si l'outil est indisponible, retourne
     * [ToolResult.Unavailable] sans simuler d'exécution.
     */
    suspend fun execute(action: NexusAction): ToolResult
}

/**
 * Registre des outils connus de Nexus. Être enregistré ne signifie pas
 * disponible : le cerveau distingue les deux.
 */
class ToolRegistry(private val tools: List<NexusTool>) {

    private val byIntent: Map<NexusIntent, NexusTool> =
        tools.flatMap { tool -> tool.supportedIntents.map { it to tool } }
            .toMap()

    fun toolFor(intent: NexusIntent): NexusTool? = byIntent[intent]

    fun find(name: String): NexusTool? = tools.firstOrNull { it.name == name }

    fun all(): List<NexusTool> = tools.toList()
}
