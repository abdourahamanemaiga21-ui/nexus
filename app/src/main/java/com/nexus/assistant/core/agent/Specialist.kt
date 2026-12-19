package com.nexus.assistant.core.agent

/**
 * Les six rôles spécialisés de Nexus.
 *
 * Un rôle n'est **pas** un agent autonome séparé : c'est une manière de
 * raisonner branchée sur le moteur existant ([com.nexus.assistant.ai.AIOrchestrator])
 * et sur les garde-fous existants ([SecurityPolicy], [ActionCategory]).
 * Aucun rôle ne possède de chemin d'exécution propre : les actions Android
 * restent le monopole de [AgentRunner] et de `NexusViewModel`.
 *
 * Les identifiants sont stables (persistés dans les réglages et les rapports) :
 * ne jamais les renommer sans migration.
 */
enum class Specialist(
    val id: String,
    val labelFr: String,
    val labelEn: String,
) {
    /** Développement et génération de code (sans exécution). */
    DEVELOPER("developer", "Développement", "Development"),

    /** Analyse d'erreur, cause racine, correctif minimal. */
    DEBUGGER("debugger", "Débogage", "Debugging"),

    /** Planification et décomposition en étapes vérifiables. */
    PLANNER("planner", "Planification", "Planning"),

    /** Tests et assurance qualité. */
    TESTER("tester", "Tests", "Testing"),

    /** Revue de code et sécurité. */
    REVIEWER("reviewer", "Revue et sécurité", "Review and security"),

    /** Recherche technique et documentation. */
    RESEARCHER("researcher", "Recherche et documentation", "Research and docs");

    fun label(fr: Boolean): String = if (fr) labelFr else labelEn

    companion object {
        /** Rôle à partir de son identifiant persisté ; null si inconnu. */
        fun fromId(raw: String): Specialist? =
            entries.firstOrNull { it.id == raw.trim().lowercase() }
    }
}
