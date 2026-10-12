package com.nexus.assistant.core

import com.nexus.assistant.core.tools.AppSearch

/**
 * Analyse locale et déterministe de l'entrée utilisateur : détection
 * d'intention + extraction de paramètres. Zéro dépendance réseau/IA.
 * Sera complétée (pas remplacée) par une analyse IA en Phase E.
 *
 * Phase H : intentions média/paramètres/URL/e-mail ajoutées, extraction du
 * corps de SMS, des numéros explicites et des événements. L'ordre des règles
 * compte : les plus spécifiques d'abord (paramètres avant apps, e-mail avant
 * SMS générique, URL avant ouverture d'app).
 */
class IntentAnalyzer {

    private val appAliases: Map<String, String> = mapOf(
        "whatsapp" to "WhatsApp",
        "youtube" to "YouTube",
        "chrome" to "Chrome",
        "camera" to "Appareil photo",
        "appareil photo" to "Appareil photo",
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
        // 1. Réglages : « paramètres d'affichage » (avant ouverture d'app)
        Rule(
            NexusIntent.DEVICE_SETTINGS,
            listOf(
                Regex("""param[èe]tres?\s+d[''](affichage|[ée]cran)\b.*""", RegexOption.IGNORE_CASE),
            ),
        ),
        // 2. URL explicite : « va sur google.com », « ouvre example.org/x »
        Rule(
            NexusIntent.OPEN_URL,
            listOf(
                Regex("""(?:va\s+sur|vas\s+sur|allez\s+sur|go\s+to|ouvre|lance)\s+((?:[a-z0-9-]+\.)+[a-z]{2,}(?:/\S*)?)\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        // 3. Réglages système : « ouvre les paramètres Wi-Fi », « paramètres bluetooth »
        Rule(
            NexusIntent.DEVICE_SETTINGS,
            listOf(
                Regex("""(?:ouvre|lance|affiche|montre)?\s*(?:les\s+|le\s+|la\s+)?param[èe]tres?\s+(?:de\s+|du\s+|de\s+la\s+|des\s+)?(wi-?fi|bluetooth|r[ée]seau|localisation|gps|affichage|[ée]cran|son|volume|donn[ée]es|applications?|nexus)\b.*""", RegexOption.IGNORE_CASE),
                Regex("""^param[èe]tres?\s+(?:wi-?fi|bluetooth|r[ée]seau|localisation|gps|affichage|[ée]cran|son|volume|donn[ée]es)\b.*""", RegexOption.IGNORE_CASE),
            ),
        ),
        // 4. E-mail (avant le SMS générique)
        Rule(
            NexusIntent.EMAIL,
            listOf(
                Regex("""(?:envoie|écris|ecris|envoyer)\s+(?:un\s+|une\s+)?(?:e-?mail|mail|courriel)\s+(?:à|a|vers|au|aux)\s+(\S+@\S+)\s*$""", RegexOption.IGNORE_CASE),
                Regex("""(?:e-?mail|mail|courriel)\s+(?:à|a|vers)\s+(\S+@\S+)\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        // 5. Appel : contact ou numéro explicite, « appelle »/« compose »
        Rule(
            NexusIntent.CALL,
            listOf(
                Regex("""(?:appelle|appel(?:e|-er)?|appeler|call|compose(?:r)?|num[ée]rote)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        // 6. SMS avec destinataire (+ corps optionnel « dis que ... »)
        Rule(
            NexusIntent.SMS,
            listOf(
                Regex("""(?:envoie|écris|ecris|envoyer)\s+(?:un\s+)?(?:sms|texto|message)\s+(?:à|a|vers|au|aux)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
                Regex("""(?:sms|texto)\s+(?:à|a|vers)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
                Regex("""(?:envoie|écris|ecris)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
                Regex("""(?:message|texto)\s+à\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        // 7. Rappel
        Rule(
            NexusIntent.REMINDER,
            listOf(
                Regex("""(?:rappelle[- ]?moi|rappel[- ]?moi|remind\s+me|réveille|reveille)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        // 8. Calendrier
        Rule(
            NexusIntent.CALENDAR,
            listOf(
                Regex("""(?:ajoute|ajouter|planifie|planifies?|crée|cree|nouvel\s+événement|nouvel\s+evenement)\s+(?:un\s+|au\s+)?(?:événement\s+|evenement\s+|rendez[- ]vous\s+|rdv\s+)?(?:nommé\s+|appelé\s+)?(.+?)\s*$""", RegexOption.IGNORE_CASE),
                Regex("""(?:agenda|calendrier)\b.*""", RegexOption.IGNORE_CASE),
            ),
        ),
        // 9. Média : piste, pause, reprise (les plus spécifiques d'abord)
        Rule(
            NexusIntent.MEDIA_NEXT,
            listOf(
                Regex("""(?:piste|morceau|chanson|musique|titre|vidéo)?\s*(?:suivante?|next)\b""", RegexOption.IGNORE_CASE),
            ),
        ),
        Rule(
            NexusIntent.MEDIA_PREVIOUS,
            listOf(
                Regex("""(?:piste|morceau|chanson|musique|titre|vidéo)?\s*(?:pr[ée]c[ée]dente?|previous)\b""", RegexOption.IGNORE_CASE),
            ),
        ),
        Rule(
            NexusIntent.MEDIA_PAUSE,
            listOf(
                Regex("""(?:mets?|met|mise)\s+en\s+pause\b""", RegexOption.IGNORE_CASE),
                Regex("""(?:pause|stop|arrête|arrete|coupe)\s+(?:la\s+musique|le\s+média|le\s+media|la\s+lecture|la\s+chanson)\b""", RegexOption.IGNORE_CASE),
                Regex("""^pause\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        Rule(
            NexusIntent.MEDIA_PLAY,
            listOf(
                Regex("""(?:reprends?|reprend|reprise|reprendre|relance)\s+(?:la\s+musique|la\s+lecture|le\s+média|le\s+media|la\s+chanson)?""", RegexOption.IGNORE_CASE),
                Regex("""(?:mets?|met|joue|lance|play)\s+(?:la\s+musique|une\s+chanson|des\s+musiques|de\s+la\s+musique|music)\b""", RegexOption.IGNORE_CASE),
            ),
        ),
        // 10. Recherche web
        Rule(
            NexusIntent.SEARCH_WEB,
            listOf(
                Regex("""(?:cherche|recherche|search|google(?:r)?)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        // 11. Météo
        Rule(
            NexusIntent.WEATHER,
            listOf(
                Regex("""(?:quel(?:le)?\s+temps|météo|meteo|température|temperature|weather|va\s+t-il\s+pleuvoir)""", RegexOption.IGNORE_CASE),
            ),
        ),
        // 12. Ouverture d'application
        Rule(
            NexusIntent.OPEN_APP,
            listOf(
                Regex("""(?:ouvre|lance|démarre|demarre|open|launch)\s+(.+?)\s*$""", RegexOption.IGNORE_CASE),
            ),
        ),
        // 13. Actions système génériques (lampe, volume, wifi...) → réglages
        Rule(
            NexusIntent.SYSTEM_ACTION,
            listOf(
                Regex("""(?:batterie|lampe|torche|flash|volume|wifi|wi-?fi|bluetooth|mode\s+avion|lumière|lumiere)""", RegexOption.IGNORE_CASE),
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
        NexusIntent.OPEN_URL -> mapOf("url" to (match.groupValues.getOrNull(1)?.trim() ?: ""))
        NexusIntent.CALL -> callParameters(match)
        NexusIntent.SMS -> smsParameters(match, full)
        NexusIntent.EMAIL -> mapOf("to" to (match.groupValues.getOrNull(1)?.trim() ?: ""))
        NexusIntent.REMINDER -> mapOf("task" to (match.groupValues.getOrNull(1)?.trim() ?: ""))
        NexusIntent.CALENDAR -> mapOf("event" to (match.groupValues.getOrNull(1)?.trim() ?: ""))
        NexusIntent.SEARCH_WEB -> mapOf("query" to (match.groupValues.getOrNull(1)?.trim() ?: ""))
        NexusIntent.DEVICE_SETTINGS, NexusIntent.SYSTEM_ACTION -> settingsParameters(match, full)
        else -> mapOf("raw" to full)
    }

    /** « appelle maman » / « compose le 76 12 34 56 » : numéro explicite détecté. */
    private fun callParameters(match: MatchResult): Map<String, String> {
        val target = match.groupValues.getOrNull(1)?.trim().orEmpty()
        val number = extractNumber(target)
        return buildMap {
            put("contact", target)
            if (number != null) put("number", number)
        }
    }

    /** « envoie un SMS à papa dis que j'arrive » : destinataire + corps. */
    private fun smsParameters(match: MatchResult, full: String): Map<String, String> {
        val captured = match.groupValues.getOrNull(1)?.trim().orEmpty()
        val bodySplit = Regex("""(?i)^(.*?)\s+(?:dis|disant|en\s+disant|et\s+dis|pour\s+dire)\s+(?:que\s+|qu')?(.+)$""").find(captured)
        val recipientPart = bodySplit?.groupValues?.get(1)?.trim() ?: captured
        val body = bodySplit?.groupValues?.get(2)?.trim().orEmpty()
        val number = extractNumber(recipientPart)
        return buildMap {
            put("recipient", recipientPart)
            if (body.isNotBlank()) put("body", body)
            if (number != null) put("number", number)
        }
    }

    /** Clé de réglage normalisée (wifi, bluetooth, sound...). */
    private fun settingsParameters(match: MatchResult, full: String): Map<String, String> {
        val captured = match.groupValues.getOrNull(1)?.lowercase().orEmpty()
        val key = when {
            captured.contains("wi") && captured.contains("fi") -> "wifi"
            captured.contains("bluetooth") -> "bluetooth"
            captured.contains("seau") -> "network"          // réseau
            captured.contains("localisation") || captured.contains("gps") -> "location"
            captured.contains("affichage") || captured.contains("cran") -> "display" // écran
            captured.contains("son") || captured.contains("volume") -> "sound"
            captured.contains("donn") -> "data"
            captured.contains("nexus") -> "app_details"
            else -> {
                // SYSTEM_ACTION (« monte le volume », « active le wifi ») :
                // détection par mots-clés dans la phrase entière.
                val lower = full.lowercase()
                when {
                    lower.contains("wi-fi") || lower.contains("wifi") || lower.contains("wi fi") -> "wifi"
                    lower.contains("bluetooth") -> "bluetooth"
                    lower.contains("volume") -> "sound"
                    lower.contains("donn") -> "data"
                    else -> ""
                }
            }
        }
        return mapOf("setting" to key, "raw" to full)
    }

    /** Numéro explicite dans un texte (au moins 3 chiffres, peu de lettres). */
    private fun extractNumber(text: String): String? {
        val m = Regex("""(?:\+?\d[\d\s.\-]{2,}\d|\+?\d{3,})""").find(text.trim()) ?: return null
        val raw = m.value.trim()
        return if (raw.count { it.isDigit() } >= 3) raw else null
    }

    /**
     * Nom d'app exploitable : on retire d'abord les mots de remplissage
     * (« ouvre l'application WhatsApp » → « whatsapp ») pour que les alias
     * et la recherche approximative voient le vrai nom. Si le nettoyage vide
     * la chaîne, on retombe sur l'entrée brute plutôt que sur du vide.
     */
    private fun resolveAppName(raw: String): String {
        val cleaned = AppSearch.cleanQuery(raw).ifEmpty { raw.lowercase().trim() }
        return appAliases[cleaned] ?: cleaned.replaceFirstChar { it.uppercase() }
    }

    companion object {
        // Phase H : la source unique de SENSITIVE_INTENTS vit dans NexusModels.kt
        // (CALL, SMS, EMAIL). Le companion n'expose plus de copie locale.
    }
}
