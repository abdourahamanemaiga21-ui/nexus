package com.nexus.assistant.core.agent

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Agent autonome — modèle de plan.
 *
 * L'IA produit un JSON strict : {"goal","steps":[{"tool","arg"}],"reply"}.
 * [AgentPlanParser] extrait ce JSON d'une réponse qui pourrait contenir du
 * texte autour (les modèles ne sont pas toujours disciplinés).
 */
@Serializable
data class AgentStep(
    /** Outil demandé (vocabulaire fermé : voir NexusPrompts.agentPrompt). */
    val tool: String,
    /** Argument libre : URL, numéro, texte, app… */
    val arg: String = "",
)

@Serializable
data class AgentPlan(
    val goal: String,
    val steps: List<AgentStep> = emptyList(),
    /** Phrase finale si le plan ne produit pas elle-même la réponse. */
    val reply: String = "",
)

object AgentPlanParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** Parse une réponse IA en [AgentPlan], ou null si aucun JSON exploitable. */
    fun parse(raw: String): AgentPlan? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val candidate = raw.substring(start, end + 1)
        return try {
            json.decodeFromString<AgentPlan>(candidate)
        } catch (_: Exception) {
            null
        }
    }
}
