package com.nexus.assistant.core.web

/**
 * Texte d'une page prête pour l'IA : le contenu lisible, et l'aveu qu'il a été
 * coupé. Sans ce drapeau, une page tronquée serait résumée comme si elle était
 * complète — l'IA conclurait une fin d'article qui n'existe pas.
 */
data class PageText(val text: String, val truncated: Boolean)

/**
 * Utilitaires de texte web, sans Android : testables en JVM.
 *
 * Deux besoins concrets :
 *  - reconnaître le lien dans « résume cet article https://… » (la ponctuation
 *    finale de la phrase n'appartient pas à l'URL) ;
 *  - couper un texte long sans trancher au milieu d'un mot ni d'une phrase.
 */
object WebText {

    /** Plafond de texte envoyé à l'IA pour une page web. */
    const val MAX_PAGE_CHARS = 12_000

    private val URL_RE = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** Ponctuation qui termine la phrase, pas le lien. */
    private const val TRAILING = ".,;:!?…)]}»\"'"

    /**
     * Première URL http(s) de [text], ponctuation finale retirée.
     * « lis https://exemple.com/page). » → « https://exemple.com/page ».
     * Retourne null s'il n'y a aucun lien.
     */
    fun extractFirstUrl(text: String): String? {
        val match = URL_RE.find(text) ?: return null
        val cleaned = match.value.trimEnd { it in TRAILING }
        // Un schéma nu (« https:// ») n'est pas une page.
        return cleaned.takeIf { it.substringAfter("://").isNotBlank() }
    }

    /**
     * Coupe [text] à [maxChars] au plus, de préférence à la fin d'une phrase.
     *
     * - texte assez court : rendu tel quel, `truncated = false` ;
     * - sinon : dernier point/!/?/… de la fenêtre s'il n'est pas trop tôt,
     *   à défaut dernier espace, à défaut coupe nette ; `truncated = true`.
     */
    fun truncateAtSentence(text: String, maxChars: Int = MAX_PAGE_CHARS): PageText {
        val clean = text.trim()
        if (maxChars <= 0) return PageText("", clean.isNotEmpty())
        if (clean.length <= maxChars) return PageText(clean, false)

        val window = clean.substring(0, maxChars)
        val lastStop = window.indexOfLast { it == '.' || it == '!' || it == '?' || it == '…' }
        if (lastStop >= maxChars / 2) {
            return PageText(window.substring(0, lastStop + 1).trim(), true)
        }
        val lastSpace = window.lastIndexOf(' ')
        val body = if (lastSpace > maxChars / 2) window.substring(0, lastSpace) else window
        return PageText(body.trim(), true)
    }
}
