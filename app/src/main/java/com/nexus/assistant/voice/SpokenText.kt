package com.nexus.assistant.voice

/**
 * Prépare un texte d'interface pour la synthèse vocale.
 *
 * Une réponse écrite contient du markdown (**gras**, listes à puces, titres,
 * liens, tableaux...) et des symboles que le moteur TTS lit littéralement
 * (« astérisque astérisque », « pourcentage »...). C'est ce qui donne une
 * lecture mécanique. Ici, tout est converti en phrases réellement parlables.
 *
 * Fonction pure (aucun Android) : testée en JVM phrase par phrase.
 */
object SpokenText {

    /** Longueur maximale lue d'un coup : au-delà, on coupe à la phrase. */
    const val DEFAULT_MAX_CHARS = 420

    private val codeBlock = Regex("```[\\s\\S]*?```")
    private val inlineCode = Regex("`([^`]*)`")
    private val markdownLink = Regex("\\[([^\\]]*)]\\(([^)]*)\\)")
    private val bareUrl = Regex("(?i)\\b(https?://\\S+|www\\.\\S+)")
    private val emphasis = Regex("(\\*\\*|__|\\*|_)")
    private val heading = Regex("(?m)^\\s{0,3}#{1,6}\\s*")
    private val quote = Regex("(?m)^\\s{0,3}>\\s*")
    private val bullet = Regex("(?m)^\\s*[-*•·]\\s+")
    private val numbered = Regex("(?m)^\\s*\\d{1,2}[.)]\\s+")
    private val tableRow = Regex("(?m)^\\s*\\|.*\\|\\s*$")
    private val tableSep = Regex("\\|")
    private val emoji = Regex(
        "[" +
            "\u2190-\u21FF" + // flèches
            "\u2300-\u27BF" + // symboles divers + dingbats
            "\u2B00-\u2BFF" +
            "\uFE0F" +
            "\uD83C\uDF00-\uD83D\uDDFF" + // émoticônes
            "\uD83D\uDE00-\uD83D\uDEFF" +
            "\uD83E\uDD00-\uD83E\uDDFF" +
            "]",
    )
    private val memoise = Regex("\\[MEMORISE:[^\\]]*]", RegexOption.IGNORE_CASE)
    private val spaces = Regex("[ \\t\\u00A0]+")
    private val newlines = Regex("\\s*\\n\\s*")
    private val repeatedPunctuation = Regex("([.,;:!?])\\1+")

    /**
     * Retourne une version parlable de [raw], bornée à [maxChars] caractères
     * (coupe à la dernière phrase complète, jamais au milieu d'un mot).
     */
    fun forSpeech(raw: String, maxChars: Int = DEFAULT_MAX_CHARS): String {
        if (raw.isBlank()) return ""

        // Formules : converties en français naturel AVANT tout le reste
        // (« \sqrt{3} + 2 » → « racine de 3 plus 2 », « \frac{1}{2} » →
        //  « 1 sur 2 », « x^{2} » → « x au carré »). Sans ce passage, le moteur
        // TTS lirait « barre oblique sqrt ouvrez accolade ».
        var text = com.nexus.assistant.core.math.LatexToUnicode.toSpeech(raw)
        text = codeBlock.replace(text, " ")
        text = memoise.replace(text, " ")
        text = markdownLink.replace(text, "$1")
        text = tableRow.replace(text, " ")
        text = tableSep.replace(text, " ")
        text = heading.replace(text, "")
        text = quote.replace(text, "")
        text = bullet.replace(text, "")
        text = numbered.replace(text, "")
        text = inlineCode.replace(text, "$1")
        text = emphasis.replace(text, "")
        text = bareUrl.replace(text, "lien")
        text = emoji.replace(text, " ")
        text = speakSymbols(text)

        // Les retours à la ligne deviennent une vraie pause de phrase.
        text = newlines.replace(text) { match ->
            val before = match.range.first.let { if (it == 0) ' ' else text[it - 1] }
            if (before in ".!?:;,") " " else ". "
        }
        text = spaces.replace(text, " ")
        text = repeatedPunctuation.replace(text, "$1")
        text = text.replace(Regex("\\s+([.,;:!?])"), "$1")
        // Restes de tableaux/separateurs : on n'enlève jamais la ponctuation
        // finale (. ! ?), qui porte la prosodie de la phrase.
        text = text.replace(Regex("[|]+$"), "")
        text = text.replace(Regex("\\s*[|]\\s*"), " ")
        text = text.trim(' ', '\n', ',', ';', ':', '-')

        return truncate(text, maxChars)
    }

    /** Symboles et unités prononçables, sans toucher au reste. */
    private fun speakSymbols(text: String): String {
        var out = text
        // « 12 % » → « 12 pour cent »
        out = out.replace(Regex("(\\d)\\s*%"), "$1 pour cent")
        out = out.replace(Regex("(\\d)\\s*°\\s*C\\b"), "$1 degrés")
        out = out.replace(Regex("(\\d)\\s*°"), "$1 degrés")
        out = out.replace(Regex("(\\d)\\s*€"), "$1 euros")
        out = out.replace(Regex("(\\d)\\s*\\$"), "$1 dollars")
        // Opérations : « 2+2=4 » → « 2 plus 2 égal 4 »
        out = out.replace(Regex("(?<=\\d)\\s*\\+\\s*(?=\\d)"), " plus ")
        out = out.replace(Regex("(?<=\\d)\\s*=\\s*(?=\\d)"), " égal ")
        out = out.replace(Regex("(?<=\\d)\\s*[x×]\\s*(?=\\d)"), " fois ")
        out = out.replace(Regex("(?<=\\d)\\s*\\*\\s*(?=\\d)"), " fois ")
        // « 1/2 » lu « 1 sur 2 », mais « et/ou » reste tel quel.
        out = out.replace(Regex("(?<=\\d)\\s*/\\s*(?=\\d)"), " sur ")
        // Exposants usuels : x^2 → x exposant 2 (les exposants ² et ³ sont
        // déjà dits « au carré » / « au cube » par le filtre LaTeX).
        out = out.replace(Regex("\\^(\\d)"), " exposant $1")
        out = out.replace(Regex("√\\s*(\\d)"), " racine carrée de $1")
        out = out.replace("√", " racine de ")
        out = out.replace("≤", " inférieur ou égal à ")
        out = out.replace("≥", " supérieur ou égal à ")
        out = out.replace("÷", " divisé par ")
        out = out.replace("&", " et ")
        out = out.replace("→", " vers ")
        out = out.replace("%", " pour cent") // occurrences isolées restantes
        return out
    }

    /** Coupe à la dernière phrase complète, sans jamais finir sur un mot tronqué. */
    private fun truncate(text: String, maxChars: Int): String {
        if (maxChars <= 0 || text.length <= maxChars) return text
        val window = text.take(maxChars)
        val cut = window.lastIndexOfAny(charArrayOf('.', '!', '?', ';'))
        if (cut >= maxChars / 3) return window.take(cut + 1).trim()
        // Pas de phrase complète : on s'arrête au dernier mot entier.
        val lastSpace = window.lastIndexOf(' ')
        return (if (lastSpace > 0) window.take(lastSpace) else window).trim() + "…"
    }
}
