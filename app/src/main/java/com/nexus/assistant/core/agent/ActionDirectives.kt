package com.nexus.assistant.core.agent

/**
 * Une action demandée par l'IA elle-même dans sa réponse.
 * Exemple : « [ACTION:open_app|WhatsApp] » → action = "open_app", args = ["WhatsApp"].
 */
data class AiDirective(val action: String, val args: List<String>) {
    /** Premier argument (le plus fréquent), nettoyé. */
    val first: String get() = args.firstOrNull()?.trim().orEmpty()
}

/**
 * Marqueurs d'action que l'IA peut écrire pour demander une vraie action
 * Android (« ouvre WhatsApp », « mets un rappel »). Le modèle ne peut pas agir
 * directement : il décrit l'action, Nexus l'exécute — et seulement si
 * l'action est autorisée (les actions sensibles passent par la confirmation).
 *
 * Le marqueur est retiré du texte affiché : l'utilisateur ne voit jamais la
 * mécanique interne. Un marqueur mal formé est ignoré (il n'exécute rien).
 *
 * 100 % pur Kotlin : testable en JVM.
 */
object ActionDirectives {

    private val MARKER = Regex(
        """\[\s*ACTION\s*:\s*([a-z_]+)\s*((?:\|[^\]\n]*)*)\s*\]""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Sépare le texte affichable des actions demandées.
     * Retourne (texte nettoyé, actions dans l'ordre d'apparition).
     */
    fun parse(text: String): Pair<String, List<AiDirective>> {
        val directives = MARKER.findAll(text).map { match ->
            val args = match.groupValues[2]
                .split('|')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            AiDirective(match.groupValues[1].lowercase(), args)
        }.toList()

        val cleaned = MARKER.replace(text, "")
            .lines()
            .joinToString("\n") { it.trimEnd() }
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()

        return cleaned to directives
    }

    /** Actions qui ne s'exécutent jamais sans confirmation explicite. */
    val SENSITIVE: Set<String> = setOf("call", "sms", "email", "calendar")

    /** Actions réellement exécutables (tout le reste est refusé honnêtement). */
    val SUPPORTED: Set<String> = setOf(
        "open_app",
        "open_url",
        "search",
        "youtube",
        "maps",
        "settings",
        "media_play",
        "media_pause",
        "media_next",
        "media_previous",
        "reminder",
        "memory",
        "note",
    ) + SENSITIVE
}
