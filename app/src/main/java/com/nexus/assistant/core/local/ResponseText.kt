package com.nexus.assistant.core.local

/**
 * Nettoyage des réponses destinées à l'utilisateur.
 *
 * Les modèles laissent passer, parfois, des artefacts qui cassent la
 * conversation : marqueurs internes (« [MEMORISE: …] »), préfixes de rôle
 * (« Nexus: », « Assistant: »), balises HTML, consignes recopiées, mots ou
 * phrases répétés. Ce nettoyeur les retire **sans jamais inventer de contenu** :
 * ponctuation, style et sens de la réponse restent intacts.
 *
 * Fonction pure (aucun Android) : testée en JVM.
 */
object ResponseText {

    /** Marqueurs internes qui ne doivent jamais être vus par l'utilisateur. */
    private val internalMarkers = listOf(
        Regex("\\[MEMORISE:[^\\]]*]", RegexOption.IGNORE_CASE),
        Regex("\\[MÉMORISE:[^\\]]*]", RegexOption.IGNORE_CASE),
        Regex("\\[(NOTE|MEMORY|ACTION|OUTIL|TOOL):[^\\]]*]", RegexOption.IGNORE_CASE),
        Regex("\\[Votre utilisateur est en mode professeur[^\\]]*]", RegexOption.IGNORE_CASE),
    )

    /** Préfixes de rôle que le modèle recopie parfois en début de réponse. */
    private val rolePrefixes = listOf(
        "nexus", "assistant", "réponse", "reponse", "ia", "ai", "model", "modèle",
        "gemini", "bot", "user", "utilisateur",
    )

    private val htmlTag = Regex("</?[a-zA-Z][a-zA-Z0-9]*[^>]*>")
    private val codeFence = Regex("```[a-zA-Z]*")
    private val repeatedPunctuation = Regex("([!?.])\\1{1,}")

    /**
     * Mots-outils dupliqués (« le le », « de de », « et et ») : toujours un
     * artefact de génération. On ne touche jamais aux mots porteurs de sens :
     * « très très bien » reste une insistance légitime.
     */
    private val duplicatedFiller = Regex(
        "(?i)\\b(le|la|les|un|une|des|du|de|et|est|que|qui|je|tu|il|elle|on|nous|vous|ils|elles|" +
            "ne|pas|se|ce|cet|cette|mon|ma|mes|ton|ta|tes|son|sa|ses|à|a|ou|où|en|y)\\s+\\1\\b",
    )
    /**
     * Espaces avant ponctuation : seulement les signes qui n'en prennent pas
     * en français. Un « ! » ou un « ? » français garde son espace (« Super ! »).
     */
    private val spacesBeforePunctuation = Regex("\\s+([,.;:])")
    /** Espace manquante après ponctuation — sauf dans les nombres (12:30). */
    private val missingSpaceAfterPunctuation = Regex("(?<![\\p{N}])([,;:])(?=[\\p{L}\\p{N}])")
    private val multiSpace = Regex("[ \\t\\u00A0]{2,}")
    private val multiNewline = Regex("\\n{3,}")
    private val strayNoise = Regex("[\\u200B-\\u200F\\uFEFF]")

    /**
     * Nettoie [raw]. Retourne une chaîne vide si rien d'exploitable ne reste
     * (l'appelant garde alors la version d'origine plutôt que d'afficher du vide).
     */
    fun clean(raw: String): String {
        if (raw.isBlank()) return ""
        // Filtre de sécurité anti-LaTeX : tout LaTeX résiduel devient de
        // l'Unicode lisible AVANT l'affichage (jamais de barre oblique inverse
        // ni d'accolade dans une réponse). Le rendu mathématique de l'UI
        // (MathParser) fonctionne aussi bien sur les symboles Unicode obtenus.
        // Ne JAMAIS faire échouer l'affichage d'une réponse à cause de la
        // conversion mathématique : si elle lève (moteur regex différent selon
        // l'appareil), le texte brut reste affichable au lieu de propager un
        // NoClassDefFoundError qui bloque toute nouvelle réponse.
        var text = runCatching {
            com.nexus.assistant.core.math.LatexToUnicode.toUnicode(raw)
        }.getOrDefault(raw)

        internalMarkers.forEach { text = it.replace(text, " ") }
        text = codeFence.replace(text, "")
        text = htmlTag.replace(text, "")
        text = strayNoise.replace(text, "")
        text = text.replace("\\n", "\n").replace("\\t", " ")

        text = stripRolePrefix(text)
        text = removeLeadingInstructionEcho(text)
        text = dedupeSentences(text)
        text = duplicatedFiller.replace(text) { it.groupValues[1] }
        text = repeatedPunctuation.replace(text) { it.groupValues[1] }
        text = spacesBeforePunctuation.replace(text, "$1")
        text = missingSpaceAfterPunctuation.replace(text, "$1 ")
        text = multiSpace.replace(text, " ")
        text = multiNewline.replace(text, "\n\n")
        text = text.lines().joinToString("\n") { it.trim() }.trim()

        // Un guillemet orphelin en tête (le modèle « met la réponse entre guillemets »).
        if (text.startsWith("\"") && text.count { it == '"' } == 1) text = text.removePrefix("\"").trim()

        return text
    }

    /** Nettoyage « sûr » : si tout disparaît, on garde l'original. */
    fun cleanOrOriginal(raw: String): String = clean(raw).ifBlank { raw.trim() }

    /** Retire « Nexus: », « Assistant : », « Réponse — »… en début de texte. */
    private fun stripRolePrefix(text: String): String {
        val prefix = Regex("^\\s*(\\p{L}+)\\s*[:\\-–—]\\s*")
        val match = prefix.find(text) ?: return text
        val word = match.groupValues[1].lowercase()
        return if (rolePrefixes.any { it == word || it == word.trimEnd('.') }) {
            text.removeRange(match.range).trimStart()
        } else {
            text
        }
    }

    /**
     * Le modèle recopie parfois la consigne au lieu de la suivre
     * (« Réponds en français. Aucun markdown. » en tête de réponse).
     */
    private fun removeLeadingInstructionEcho(text: String): String {
        val instructionEchoes = listOf(
            "réponds en français",
            "reponds en francais",
            "aucun markdown",
            "style parlé",
            "style parle",
            "phrases courtes",
            "pas d'emoji",
        )
        var out = text
        var changed = true
        while (changed) {
            changed = false
            val firstSentenceEnd = out.indexOfAny(charArrayOf('.', '!', '?', '\n'))
            if (firstSentenceEnd <= 0) break
            val first = out.take(firstSentenceEnd + 1).trim()
            val normalized = normalize(first)
            if (instructionEchoes.any { normalized.contains(it) }) {
                out = out.removeRange(0, firstSentenceEnd + 1).trimStart()
                changed = true
            }
        }
        return out
    }

    /** Supprime les phrases rigoureusement identiques répétées d'affilée. */
    private fun dedupeSentences(text: String): String {
        val parts = text.split(Regex("(?<=[.!?])\\s+"))
        if (parts.size < 2) return text
        val out = ArrayList<String>(parts.size)
        parts.forEach { part ->
            val trimmed = part.trim()
            if (trimmed.isEmpty()) return@forEach
            val previous = out.lastOrNull()?.trim()
            if (previous != null && previous.equals(trimmed, ignoreCase = true)) return@forEach
            out += trimmed
        }
        return out.joinToString(" ")
    }

    /** Minuscules sans accents : sert aux comparaisons de détection. */
    private fun normalize(text: String): String =
        java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
}
