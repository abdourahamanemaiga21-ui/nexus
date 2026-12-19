package com.nexus.assistant.core.agent

import com.nexus.assistant.core.tools.AiTaskKind

/**
 * Aiguillage : quelle demande existante mérite un spécialiste, et quelle
 * mission mérite le pipeline.
 *
 * On ne crée PAS de nouveau détecteur de commandes : [AiTaskKind] est déjà
 * produit par le parseur de commandes de Nexus (`QuickCommandEngine`). Ce
 * routeur ne fait que dire « ce type de tâche correspond à ce rôle », ce qui
 * évite un second système parallèle et garde une seule source de vérité pour
 * la compréhension des phrases.
 *
 * Les tâches sans spécialiste (traduction, prix, scan photo…) gardent
 * exactement leur chemin actuel.
 */
object SpecialistRouter {

    /** Sélection EXPLICITE d'un agent : « agent revue : … ». */
    data class Request(val role: Specialist, val text: String)

    fun roleFor(kind: AiTaskKind): Specialist? = when (kind) {
        AiTaskKind.WRITE_CODE,
        AiTaskKind.EXPLAIN_CODE,
        AiTaskKind.CONVERT_ALGORITHM,
        -> Specialist.DEVELOPER

        AiTaskKind.EXPLAIN_ERROR,
        AiTaskKind.EXPLAIN_COMMAND,
        -> Specialist.DEBUGGER

        AiTaskKind.REVIEW_CODE,
        AiTaskKind.SECURITY_REVIEW,
        -> Specialist.REVIEWER

        AiTaskKind.SUMMARIZE,
        AiTaskKind.DEFINE,
        -> Specialist.RESEARCHER

        AiTaskKind.TRANSLATE,
        AiTaskKind.LIVE_TRANSLATE,
        AiTaskKind.PRICE_COMPARE,
        AiTaskKind.SCAN_DOCUMENT,
        AiTaskKind.RECOGNIZE_OBJECT,
        -> null
    }

    /**
     * Objectif d'une mission multi-agents.
     *
     * Déclencheur explicite uniquement (`mission : …`, `/mission …`) : une
     * phrase ordinaire contenant « mission » ne doit pas lancer trois appels
     * IA. Retourne null si ce n'est pas une mission.
     */
    private val MISSION = Regex(
        """^\s*(?:/mission|mission|mission\s+code|mission\s+dev)\s*[:\-–—]\s*(.+)$""",
        RegexOption.IGNORE_CASE,
    )

    fun missionGoal(input: String): String? {
        val goal = MISSION.find(input)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return goal.takeIf { it.length >= MIN_GOAL_CHARS }
    }

    /**
     * Sélection manuelle d'un rôle : « agent dev : … », « agent revue : … ».
     * Le préfixe est volontairement explicite pour ne jamais détourner une
     * phrase ordinaire ; un alias inconnu ne sélectionne rien.
     */
    private val EXPLICIT = Regex("""^\s*(?:/)?agent\s+([\p{L}-]+)\s*:\s*(.+)$""", RegexOption.IGNORE_CASE)

    private val ROLE_ALIASES: Map<String, Specialist> = mapOf(
        "dev" to Specialist.DEVELOPER,
        "code" to Specialist.DEVELOPER,
        "debug" to Specialist.DEBUGGER,
        "bug" to Specialist.DEBUGGER,
        "plan" to Specialist.PLANNER,
        "planification" to Specialist.PLANNER,
        "test" to Specialist.TESTER,
        "tests" to Specialist.TESTER,
        "revue" to Specialist.REVIEWER,
        "review" to Specialist.REVIEWER,
        "securite" to Specialist.REVIEWER,
        "sécurité" to Specialist.REVIEWER,
        "doc" to Specialist.RESEARCHER,
        "documentation" to Specialist.RESEARCHER,
        "recherche" to Specialist.RESEARCHER,
    )

    fun explicitRequest(input: String): Request? {
        val match = EXPLICIT.find(input) ?: return null
        val role = ROLE_ALIASES[match.groupValues[1].trim().lowercase()] ?: return null
        val text = match.groupValues[2].trim()
        return if (text.length >= MIN_GOAL_CHARS) Request(role, text) else null
    }

    /** Un objectif d'un seul caractère n'est pas une mission. */
    const val MIN_GOAL_CHARS = 3
}
