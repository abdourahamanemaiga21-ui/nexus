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

    /**
     * Le texte annonce-t-il une action / une demande de confirmation à venir ?
     *
     * Sert de filet d'honnêteté : le modèle écrit parfois « je vais t'envoyer
     * une demande de confirmation » SANS aucun marqueur exécutable. L'utilisateur
     * attend alors une demande qui ne viendra jamais. Nexus détecte cette
     * promesse et répond franchement, au lieu de laisser croire qu'une action
     * attend son accord.
     */
    fun promisesUnseenAction(text: String): Boolean {
        val lower = text.lowercase()
        return PROMISE_PATTERNS.any { it.containsMatchIn(lower) }
    }

    /**
     * Formulations d'annonce (français et anglais) d'une action ou d'une
     * confirmation « à venir » — jamais un fait accompli.
     */
    private val PROMISE_PATTERNS: List<Regex> = listOf(
        Regex("""\b(?:je vais|j'vais|je vais te|nous allons)\s+(?:t'|te |vous )?(?:envoyer|demander|pr[ée]parer|faire)"""),
        Regex("""\b(?:une|la)\s+(?:demande|notification)\s+de\s+confirmation\b"""),
        Regex("""\b(?:confirmation|confirm)\s+(?:te |vous |sera |va )"""),
        Regex("""\b(?:tu|vous)\s+(?:vas|allez)\s+(?:recevoir|avoir)\b"""),
        Regex("""\b(?:je t'envoie|je vous envoie)\s+(?:une|la)\s+(?:demande|notification)"""),
        Regex("""\bi(?:'| )?ll (?:send|ask)\b"""),
        Regex("""\byou(?:'| )?(?:will|'ll) receive\b"""),
        Regex("""\ba confirmation (?:request|prompt)\b"""),
    )

    /**
     * Phrase de franchise à afficher quand le modèle annonce une action sans
     * aucun marqueur exécutable : aucune demande n'arrivera jamais, on ne
     * laisse donc pas croire le contraire.
     *
     * @param text texte affiché à l'utilisateur (déjà nettoyé des marqueurs)
     * @param hasAction true si au moins un marqueur exécutable a été détecté
     * @return la phrase à ajouter, ou null quand le texte est déjà honnête
     */
    fun honestyNote(text: String, hasAction: Boolean, fr: Boolean): String? {
        if (hasAction) return null
        if (!promisesUnseenAction(text)) return null
        return if (fr) {
            "Je n'ai lancé aucune action : reformule en une phrase simple " +
                "(par exemple « appelle Maman » ou « appelle +221 77 000 00 00 ») " +
                "et je te demanderai confirmation tout de suite."
        } else {
            "I haven't started anything: rephrase in one simple sentence " +
                "(for example “call Mom” or “call +221 77 000 00 00”) " +
                "and I'll ask you to confirm right away."
        }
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
