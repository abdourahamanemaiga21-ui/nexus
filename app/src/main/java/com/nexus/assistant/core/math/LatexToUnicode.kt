package com.nexus.assistant.core.math

/**
 * Filtre de sécurité anti-LaTeX.
 *
 * Le prompt système interdit le LaTeX, mais un modèle en produit parfois quand
 * même (« \frac{1}{2} », « x^{2} », « \sqrt{3} », accolades et barres
 * obliques inverses). Ces restes sont illisibles à l'écran — et catastrophiques
 * lus à voix haute (« barre oblique frac ouvrez accolade… »). Ce filtre est la
 * garantie de dernier recours : **tout LaTeX résiduel est converti en Unicode**
 * avant l'affichage et avant la synthèse vocale.
 *
 * Deux sorties :
 *  - [toUnicode] : formules en symboles réels (√, ², ×, ÷, ≤, π, ⅓, fractions
 *    lisibles) — c'est ce qui est affiché ;
 *  - [toSpeech]  : formules en français naturel (« racine de trois plus deux »,
 *    « un sur deux », « au carré ») — c'est ce qui est prononcé.
 *
 * Contrainte tenue : le texte ordinaire n'est jamais déformé. Une URL, un
 * e-mail, un chemin de fichier ou un « et/ou » traversent intacts.
 *
 * 100 % pur Kotlin : testable en JVM, aucune dépendance Android.
 */
object LatexToUnicode {

    /** Commandes LaTeX → symbole Unicode (affichage). */
    private val symbols: Map<String, String> = mapOf(
        "times" to "×", "div" to "÷", "cdot" to "·", "pm" to "±", "mp" to "∓",
        "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥",
        "ne" to "≠", "neq" to "≠", "approx" to "≈", "sim" to "∼", "equiv" to "≡",
        "infty" to "∞", "sum" to "Σ", "prod" to "Π", "int" to "∫", "partial" to "∂",
        "in" to "∈", "notin" to "∉", "subset" to "⊂", "cup" to "∪", "cap" to "∩",
        "forall" to "∀", "exists" to "∃", "nabla" to "∇", "propto" to "∝",
        "degree" to "°", "angle" to "∠", "perp" to "⊥", "parallel" to "∥",
        "pi" to "π", "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ",
        "epsilon" to "ε", "zeta" to "ζ", "eta" to "η", "theta" to "θ", "iota" to "ι",
        "kappa" to "κ", "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
        "rho" to "ρ", "sigma" to "σ", "tau" to "τ", "upsilon" to "υ", "phi" to "φ",
        "chi" to "χ", "psi" to "ψ", "omega" to "ω",
        "Delta" to "Δ", "Gamma" to "Γ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ",
        "Pi" to "Π", "Sigma" to "Σ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
        "left" to "", "right" to "", "displaystyle" to "", "textstyle" to "",
        "limits" to "", "quad" to "  ", "qquad" to "   ", "space" to " ",
        "percent" to "%", "euro" to "€", "circ" to "∘", "ast" to "∗", "star" to "⋆",
        "ldots" to "…", "dots" to "…", "cdots" to "⋯", "prime" to "′",
    )

    /** Commandes LaTeX → mots français (lecture parlée). */
    private val spoken: Map<String, String> = mapOf(
        "times" to "fois", "div" to "divisé par", "cdot" to "fois", "pm" to "plus ou moins",
        "mp" to "moins ou plus", "le" to "inférieur ou égal à", "leq" to "inférieur ou égal à",
        "ge" to "supérieur ou égal à", "geq" to "supérieur ou égal à",
        "ne" to "différent de", "neq" to "différent de", "approx" to "environ",
        "sim" to "environ", "equiv" to "équivaut à", "infty" to "infini",
        "sum" to "somme de", "prod" to "produit de", "int" to "intégrale de",
        "partial" to "dérivée partielle de", "in" to "appartient à", "notin" to "n'appartient pas à",
        "subset" to "inclus dans", "cup" to "union", "cap" to "intersection",
        "forall" to "pour tout", "exists" to "il existe", "nabla" to "nabla",
        "propto" to "proportionnel à", "degree" to "degrés", "angle" to "angle",
        "perp" to "perpendiculaire à", "parallel" to "parallèle à",
        "pi" to "pi", "alpha" to "alpha", "beta" to "bêta", "gamma" to "gamma",
        "delta" to "delta", "epsilon" to "epsilon", "theta" to "thêta", "lambda" to "lambda",
        "mu" to "mu", "nu" to "nu", "rho" to "rhô", "sigma" to "sigma", "tau" to "tau",
        "phi" to "phi", "chi" to "khi", "psi" to "psi", "omega" to "oméga",
        "Delta" to "delta majuscule", "Sigma" to "sigma majuscule", "Omega" to "oméga majuscule",
        "left" to "", "right" to "", "displaystyle" to "", "textstyle" to "",
        "limits" to "", "quad" to " ", "qquad" to " ", "space" to " ",
        "percent" to "pour cent", "euro" to "euros", "ldots" to "etcétéra",
        "dots" to "etcétéra", "cdots" to "etcétéra", "prime" to "prime",
    )

    /** Chiffres → exposants Unicode (« 2 » → « ² »). */
    private val superscripts: Map<Char, Char> = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾',
        'n' to 'ⁿ', 'i' to 'ⁱ', 'a' to 'ᵃ', 'b' to 'ᵇ', 'c' to 'ᶜ', 'd' to 'ᵈ',
        'e' to 'ᵉ', 'x' to 'ˣ', 'y' to 'ʸ', 'k' to 'ᵏ', 'm' to 'ᵐ', 't' to 'ᵗ',
    )

    /** Chiffres → indices Unicode (« 2 » → « ₂ »). */
    private val subscripts: Map<Char, Char> = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
        '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍', ')' to '₎',
        'a' to 'ₐ', 'e' to 'ₑ', 'i' to 'ᵢ', 'j' to 'ⱼ', 'k' to 'ₖ', 'l' to 'ₗ',
        'm' to 'ₘ', 'n' to 'ₙ', 'o' to 'ₒ', 'p' to 'ₚ', 'r' to 'ᵣ', 's' to 'ₛ',
        't' to 'ₜ', 'u' to 'ᵤ', 'v' to 'ᵥ', 'x' to 'ₓ',
    )

    /**
     * Groupes d'accolades simples, quel que soit leur contenu court.
     *
     * L'accolade fermante est ÉCHAPPÉE : sur Android, le moteur regex (ICU)
     * considère une accolade fermante isolée comme une erreur de syntaxe,
     * alors que la JVM la tolère. Sans cet échappement, l'initialisation de
     * l'objet échouait sur l'appareil (PatternSyntaxException « near index
     * 20 »), puis CHAQUE réponse levait NoClassDefFoundError à l'affichage.
     */
    private val simpleGroup = Regex("""\{([^{}\n]{1,60}?)\}""")

    /** Commande LaTeX : barre oblique inverse + nom de commande. */
    private val command = Regex("""\\([a-zA-Z]+)""")

    /**
     * Convertit tout LaTeX résiduel en Unicode affichable.
     * Idempotent : appliquer deux fois ne change rien de plus.
     */
    fun toUnicode(raw: String): String {
        if (raw.isEmpty()) return raw
        if (!looksLikeLatex(raw)) return raw
        var text = raw

        text = stripMathDelimiters(text)
        text = text.replace(Regex("""\\(?:dfrac|tfrac|frac)\s*\{([^{}]*)\}\s*\{([^{}]*)\}""")) { m ->
            fractionText(m.groupValues[1].trim(), m.groupValues[2].trim())
        }
        text = text.replace(Regex("""\\sqrt\s*\[\s*([^]]+)\s*]\s*\{([^{}]*)\}""")) { m ->
            val degree = m.groupValues[1].trim()
            val radicand = m.groupValues[2].trim()
            "${rootChar(degree)}${wrap(radicand)}"
        }
        text = text.replace(Regex("""\\sqrt\s*\{([^{}]*)\}""")) { m ->
            "√${wrap(m.groupValues[1].trim())}"
        }
        text = text.replace(Regex("""\\sqrt\s*\(([^()]*)\)""")) { m ->
            "√${wrap(m.groupValues[1].trim())}"
        }
        // \text{...} et compagnie : le contenu seul.
        text = text.replace(Regex("""\\(?:text|mathrm|mathbf|mathit|operatorname)\s*\{([^{}]*)\}""")) { m ->
            m.groupValues[1]
        }
        // Exposants et indices : ^{…}, ^x, _{…}, _x.
        text = text.replace(Regex("""\^\s*\{([^{}]*)\}""")) { m -> superscriptText(m.groupValues[1]) }
        text = text.replace(Regex("""_\s*\{([^{}]*)\}""")) { m -> subscriptText(m.groupValues[1]) }
        text = text.replace(Regex("""\^(\w)""")) { m -> superscriptText(m.groupValues[1]) }
        text = text.replace(Regex("""_(\w)""")) { m -> subscriptText(m.groupValues[1]) }
        // Symboles connus. Une commande inconnue perd sa barre oblique
        // inverse SEULEMENT si le texte est vraiment une formule : un chemin
        // de fichier (« C:\Users\moi ») traverse intact.
        val formula = isFormula(text)
        text = command.replace(text) { m ->
            val name = m.groupValues[1]
            symbols[name] ?: if (formula) name else m.value
        }
        // Espacements et restes de structure.
        text = text.replace(Regex("""\\[,;:!]"""), " ")
        if (formula) {
            text = text.replace("\\{", "{").replace("\\}", "}")
            text = text.replace("\\\\", " ")
            // Accolades restantes : on n'enlève que les groupes simples, jamais
            // les accolades isolées d'un texte qui n'est pas une formule.
            repeat(3) { text = simpleGroup.replace(text, "$1") }
            // Délimiteurs orphelins (le modèle a oublié la fermeture).
            text = text.replace("$", "")
        }
        // Espacement régulier autour des symboles de relation et d'opération :
        // « 2× 3 » devient « 2 × 3 », comme dans un livre.
        text = text.replace(Regex("""\s*([×÷±≤≥≠≈·∼≡∓∝])\s*"""), " $1 ")
        text = text.replace(Regex("""[ \t]{2,}"""), " ")
        return text.trim()
    }

    /**
     * Convertit un texte en formule prononçable en français naturel :
     * « \sqrt{3} + 2 » → « racine de 3 plus 2 » ; « \frac{1}{2} » → « 1 sur 2 » ;
     * « x^{2} » → « x au carré ».
     */
    fun toSpeech(raw: String): String {
        if (raw.isEmpty()) return raw
        if (!looksLikeLatex(raw) && !hasMathSymbol(raw) && !hasArithmetic(raw)) return raw
        var text = stripMathDelimiters(raw)

        text = text.replace(Regex("""\\(?:dfrac|tfrac|frac)\s*\{([^{}]*)\}\s*\{([^{}]*)\}""")) { m ->
            "${m.groupValues[1].trim()} sur ${m.groupValues[2].trim()}"
        }
        text = text.replace(Regex("""\\sqrt\s*\[\s*([^]]+)\s*]\s*\{([^{}]*)\}""")) { m ->
            "racine ${m.groupValues[1].trim()} ième de ${m.groupValues[2].trim()}"
        }
        text = text.replace(Regex("""\\sqrt\s*[\{\(]([^{}()]*)[\}\)]""")) { m ->
            "racine de ${m.groupValues[1].trim()}"
        }
        text = text.replace(Regex("""\\(?:text|mathrm|mathbf|mathit|operatorname)\s*\{([^{}]*)\}""")) { m ->
            m.groupValues[1]
        }
        text = text.replace(Regex("""\^\s*\{([^{}]*)\}""")) { m -> spokenExponent(m.groupValues[1]) }
        text = text.replace(Regex("""\^(\w)""")) { m -> spokenExponent(m.groupValues[1]) }
        text = text.replace(Regex("""_\s*\{([^{}]*)\}""")) { m -> "indice ${m.groupValues[1]}" }
        text = text.replace(Regex("""_(\w)""")) { m -> "indice ${m.groupValues[1]}" }
        val formula = isFormula(text)
        text = command.replace(text) { m ->
            val name = m.groupValues[1]
            spoken[name] ?: if (formula) name else m.value
        }
        text = text.replace(Regex("""\\[,;:!]"""), " ")
        // Opérations simples lues en mots : « 2 + 3 = 5 » → « 2 plus 3 égal 5 ».
        text = text.replace(Regex("""(?<=[\d\p{L}])\s*\+\s*(?=[\d\p{L}])"""), " plus ")
        text = text.replace(Regex("""(?<=[\d\p{L}])\s*=\s*(?=[\d\p{L}])"""), " égal ")
        text = text.replace(Regex("""(?<=[\d\p{L}])\s*(?:\*|×)\s*(?=[\d\p{L}])"""), " fois ")
        // Symboles Unicode déjà présents : ils se prononcent aussi.
        text = speakUnicodeSymbols(text)
        if (formula) {
            text = text.replace("{", " ").replace("}", " ").replace("\\", " ")
        }
        text = text.replace(Regex("""[ \t]{2,}"""), " ").trim()
        return text
    }

    /** Vraie formule LaTeX ou simple utilisation des symboles déjà présents. */
    fun looksLikeLatex(text: String): Boolean =
        text.contains('\\') ||
            ((text.contains('^') || text.contains('_')) && Regex("""[\p{L}\d][\^_][\p{L}\d{(]""").containsMatchIn(text)) ||
            text.contains("${'$'}")

    /**
     * Le texte est-il VRAIMENT une formule (et non un chemin de fichier ou une
     * URL contenant une barre oblique inverse) ? Sert à n'enlever la structure
     * ({}, \\) que sur les formules.
     */
    private fun isFormula(text: String): Boolean {
        if (Regex("""\\\\(?:frac|dfrac|tfrac|sqrt|text|left|right|begin|end)""").containsMatchIn(text)) return true
        if (text.contains("${'$'}")) return true
        if (Regex("""[\p{L}\d][\^_][{\p{L}\d]""").containsMatchIn(text)) return true
        if (text.contains('{') && text.contains('}')) return true
        return KNOWN_COMMAND.containsMatchIn(text)
    }

    /** Commande LaTeX reconnue par ce filtre (symbole ou mot parlé). */
    private val KNOWN_COMMAND: Regex = Regex(
        """\\(?:%s)""".format((symbols.keys + spoken.keys).joinToString("|")),
    )

    private fun hasMathSymbol(text: String): Boolean =
        text.any { it in "√×÷±≤≥≠≈π∞²³∑∫∈°" }

    /**
     * Opération arithmétique simple (« 2 + 3 = 5 », « 4 * 7 ») : elle doit être
     * lue en mots. Le signe « - » est exclu volontairement (« 2020-2026 » et
     * « peut-être » ne sont pas des soustractions).
     */
    private fun hasArithmetic(text: String): Boolean =
        Regex("""\d\s*[+=*/×÷]\s*\d""").containsMatchIn(text)

    /** Retire les délimiteurs mathématiques ($…$, $$…$$, \(…\), \[…\]). */
    private fun stripMathDelimiters(text: String): String {
        var out = text
        out = out.replace(Regex("""\$\$([^$]*)\$\$"""), "$1")
        out = out.replace(Regex("""\$([^$\n]*)\$"""), "$1")
        out = out.replace(Regex("""\\\(([^)]*)\\\)"""), "$1")
        out = out.replace(Regex("""\\\[([^]]*)\\\]"""), "$1")
        return out
    }

    /** « a » sur « b » : fraction lisible sur une ligne. */
    private fun fractionText(numerator: String, denominator: String): String {
        val top = unicodeFraction(numerator, denominator) ?: run {
            val n = if (isSimpleToken(numerator)) numerator else "($numerator)"
            val d = if (isSimpleToken(denominator)) denominator else "($denominator)"
            "$n/$d"
        }
        return top
    }

    /** Fractions Unicode usuelles (½, ⅓, ¾…) quand elles existent. */
    private fun unicodeFraction(numerator: String, denominator: String): String? =
        VULGAR["$numerator/$denominator"]

    private fun isSimpleToken(text: String): Boolean =
        Regex("""^[-+]?[\p{L}\d.]{1,6}$""").matches(text)

    /** Entoure de parenthèses ce qui n'est pas un atome isolé. */
    private fun wrap(text: String): String = if (isSimpleToken(text)) text else "($text)"

    /** Indice de racine : 3 → ∛, 4 → ∜. */
    private fun rootChar(degree: String): String = when (degree) {
        "3" -> "∛"
        "4" -> "∜"
        else -> "$degree√"
    }

    private fun superscriptText(text: String): String {
        val mapped = text.map { superscripts[it] ?: return@map null }
        return if (mapped.all { it != null }) mapped.joinToString("") { it.toString() } else "^($text)"
    }

    private fun subscriptText(text: String): String {
        val mapped = text.map { subscripts[it] ?: return@map null }
        return if (mapped.all { it != null }) mapped.joinToString("") { it.toString() } else "_($text)"
    }

    /** « 2 » → « au carré », « 3 » → « au cube », sinon « exposant n ». */
    private fun spokenExponent(exponent: String): String = when (exponent.trim()) {
        "2" -> " au carré"
        "3" -> " au cube"
        else -> " exposant ${exponent.trim()}"
    }

    private fun speakUnicodeSymbols(text: String): String {
        var out = text
        out = out.replace("√", " racine de ")
        out = out.replace("∛", " racine cubique de ")
        out = out.replace("×", " fois ")
        out = out.replace("÷", " divisé par ")
        out = out.replace("±", " plus ou moins ")
        out = out.replace("≤", " inférieur ou égal à ")
        out = out.replace("≥", " supérieur ou égal à ")
        out = out.replace("≠", " différent de ")
        out = out.replace("≈", " environ ")
        out = out.replace("∞", " infini ")
        out = out.replace("²", " au carré ")
        out = out.replace("³", " au cube ")
        out = out.replace("π", " pi ")
        out = out.replace("∑", " somme de ")
        out = out.replace("∫", " intégrale de ")
        out = out.replace("∈", " appartient à ")
        out = out.replace(Regex("""(?<=\d)\s*/\s*(?=\d)"""), " sur ")
        return out
    }

    /** Fractions Unicode courantes. */
    private val VULGAR: Map<String, String> = mapOf(
        "1/2" to "½", "1/3" to "⅓", "2/3" to "⅔", "1/4" to "¼", "3/4" to "¾",
        "1/5" to "⅕", "2/5" to "⅖", "3/5" to "⅗", "4/5" to "⅘",
        "1/6" to "⅙", "5/6" to "⅚", "1/8" to "⅛", "3/8" to "⅜",
        "5/8" to "⅝", "7/8" to "⅞",
    )
}
