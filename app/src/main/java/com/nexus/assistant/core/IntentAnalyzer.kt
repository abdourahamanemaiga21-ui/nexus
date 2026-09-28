package com.nexus.assistant.core

/**
 * Analyse locale et déterministe de l'entrée utilisateur : détection
 * d'intention + extraction de paramètres. Zéro dépendance réseau/IA.
 * Sera complétée (pas remplacée) par une analyse IA en Phase E.
 */
class IntentAnalyzer {

    private val appAliases: Map<String, String> = mapOf(
        "whatsapp" to "WhatsApp",
        "youtube" to "YouTube",
        "chrome" to "Chrome",
        "camera" to "Appareil photo",
        "galerie" to "Galerie",
        "gallery" to "Galerie",
        "maps" to "Maps",
        "gmail" to "Gmail",
        "spotify" to "Spotify",
        "telegram" to "Telegram",
        "instagram" to "Instagram",
        "facebook" to "Facebook",
        "tiktok" to "TikTok",
        "settings" to "Paramètres",
        "paramètres" to "Paramètres",
        "parametres" to "Paramètres",
        "horloge" to "Horloge",
        "calculatrice" to "Calculatrice",
        "playstore" to "Play Store",
        "play store" to "Play Store",
    )

    private data class Rule(
        val intent: NexusIntent,
        val patterns: List<Regex>,
    )

    private val rules: List<Rule> = listOf(
        Rule(
            NexusIntent.OPEN_APP,
            listOf(
                Regex("""(?:ouvre|lance|démarre|demarre|open|launch)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        Rule(
            NexusIntent.WEATHER,
            listOf(
                Regex("""(?:quel(?:le)?\s+temps|météo|meteo|température|temperature|weather|va\s+t-il\s+pleuvoir)""", RegexOption.IGNORE_CASE),
            ),
        ),
        Rule(
            NexusIntent.CALL,
            listOf(
                Regex("""(?:appelle|appel(?:e|-er)?|phone|appeler|call)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        Rule(
            NexusIntent.SMS,
            listOf(
                Regex("""(?:envoie|écris|ecris|sms|texto|message\s+à|message\s+a)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        Rule(
            NexusIntent.REMINDER,
            listOf(
                Regex("""(?:rappelle[- ]?moi|rappel[- ]?moi|remind\s+me|réveille|reveille)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        Rule(
            NexusIntent.CALENDAR,
            listOf(
                Regex("""(?:ajoute|planifie|planifies?|crée|cree|nouvel\s+événement|nouvel\s+evenement|agenda|calendrier)\b.*""", RegexOption.IGNORE_CASE),
            ),
        ),
        Rule(
            NexusIntent.SEARCH_WEB,
            listOf(
                Regex("""(?:cherche|recherche|search|google(?:r)?)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        Rule(
            NexusIntent.MEDIA,
            listOf(
                Regex("""(?:mets?|met(?:s)?|joue|play)\s+(?:la\s+musique|une\s+chanson|des\s+musiques|de\s+la\s+musique|music)""", RegexOption.IGNORE_CASE),
            ),
        ),
        Rule(
            NexusIntent.SYSTEM_ACTION,
            listOf(
                Regex("""(?:batterie|lampe|torche|flash|volume|wifi|bluetooth|mode\s+avion|lumière|lumiere)""", RegexOption.IGNORE_CASE),
            ),
        ),
    )

    /**
     * Résultat d'analyse : intention, paramètres, et si l'action résultante
     * est sensible (donc soumise à confirmation utilisateur).
     */
    data class Analysis(
        val intent: NexusIntent,
        val parameters: Map<String, String> = emptyMap(),
        val sensitive: Boolean = false,
    )

    fun analyze(input: String): Analysis {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return Analysis(NexusIntent.UNKNOWN)

        for (rule in rules) {
            for (pattern in rule.patterns) {
                val match = pattern.find(trimmed) ?: continue
                val params = extractParameters(rule.intent, match, trimmed)
                return Analysis(
                    intent = rule.intent,
                    parameters = params,
                    sensitive = rule.intent in SENSITIVE_INTENTS,
                )
            }
        }
        // Ni règle ni marqueur conversationnel : intention inconnue.
        // (La Phase E ajoutera l'analyse IA pour couvrir le langage naturel.)
        return Analysis(if (looksConversational(trimmed)) NexusIntent.CHAT else NexusIntent.UNKNOWN)
    }

    /** Heuristique locale : l'entrée ressemble à de la conversation. */
    private fun looksConversational(text: String): Boolean {
        val lower = text.lowercase()
        val markers = listOf(
            "bonjour", "salut", "bonsoir", "hello", "hey", "coucou",
            "qui es-tu", "qui es tu", "tu es qui", "tu peux", "peux-tu", "peux tu",
            "dis-moi", "dis moi", "parle", "raconte", "blague", "aide",
            "merci", "s'il te plaît", "stp", "svp",
        )
        if (markers.any { lower.contains(it) }) return true
        if (text.contains("?")) return true
        // Mots interrogatifs usuels en début de phrase.
        return listOf("qui", "que", "quoi", "quand", "comment", "pourquoi", "combien", "quel", "quelle")
            .any { lower.startsWith(it) }
    }

    private fun extractParameters(
        intent: NexusIntent,
        match: MatchResult,
        full: String,
    ): Map<String, String> = when (intent) {
        NexusIntent.OPEN_APP -> mapOf(
            "appName" to (match.groupValues.getOrNull(1)?.trim()?.let { resolveAppName(it) } ?: ""),
        )
        NexusIntent.CALL -> mapOf("contact" to (match.groupValues.getOrNull(1)?.trim() ?: ""))
        NexusIntent.SMS -> mapOf("recipient" to (match.groupValues.getOrNull(1)?.trim() ?: ""))
        NexusIntent.REMINDER -> mapOf("task" to (match.groupValues.getOrNull(1)?.trim() ?: ""))
        NexusIntent.SEARCH_WEB -> mapOf("query" to (match.groupValues.getOrNull(1)?.trim() ?: ""))
        else -> mapOf("raw" to full)
    }

    private fun resolveAppName(raw: String): String {
        val key = raw.lowercase().trim()
        return appAliases[key] ?: raw.replaceFirstChar { it.uppercase() }
    }

    companion object {
        /** Actions touchant la vie privée ou le réseau téléphonique. */
        val SENSITIVE_INTENTS: Set<NexusIntent> = setOf(NexusIntent.CALL, NexusIntent.SMS)
    }
}
