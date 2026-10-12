package com.nexus.assistant.ui.math

/**
 * Arbre d'une expression mathématique, assez simple pour être **réellement
 * rendu** par Compose (fraction empilée avec barre, exposant remonté, racine
 * avec radical et barre supérieure) au lieu d'afficher des caractères bruts
 * mal formatés.
 */
sealed interface MathNode {
    /** Suite d'éléments sur une même ligne. */
    data class Row(val children: List<MathNode>) : MathNode

    /** Texte ordinaire (jamais transformé, juste affiché). */
    data class Text(val value: String) : MathNode

    /** Symbole mathématique réel (π, ×, ≤, α...). */
    data class Symbol(val value: String) : MathNode

    /** Fraction : numérateur au-dessus, barre, dénominateur en dessous. */
    data class Fraction(val numerator: MathNode, val denominator: MathNode) : MathNode

    /** Exposant : base sur la ligne, exposant remonté et plus petit. */
    data class Power(val base: MathNode, val exponent: MathNode) : MathNode

    /** Indice : base sur la ligne, indice descendu et plus petit (H₂O). */
    data class Subscript(val base: MathNode, val index: MathNode) : MathNode

    /** Racine : radical + barre au-dessus du radicande. */
    data class Root(val radicand: MathNode, val degree: MathNode? = null) : MathNode
}

/**
 * Analyse d'expressions mathématiques écrites par l'IA ou l'utilisateur :
 * LaTeX courant (`\frac{1}{2}`, `\sqrt{9}`, `x^{2}`, `\pi`) et notations
 * usuelles (`1/2`, `x^2`, `√9`, `sqrt(9)`, `H_2O`).
 *
 * Contrainte de sûreté : le texte ordinaire n'est **jamais** déformé. Seules
 * les constructions reconnues deviennent des nœuds mathématiques ; tout le
 * reste traverse sous forme de texte, et une date comme « 12/03/2026 » n'est
 * jamais prise pour une fraction.
 */
object MathParser {

    /** Commandes LaTeX → symbole affiché. */
    private val latexSymbols: Map<String, String> = mapOf(
        "times" to "×", "div" to "÷", "pm" to "±", "mp" to "∓",
        "cdot" to "·", "ast" to "∗", "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥",
        "ne" to "≠", "neq" to "≠", "approx" to "≈", "sim" to "∼", "equiv" to "≡",
        "infty" to "∞", "sum" to "∑", "prod" to "∏", "int" to "∫", "partial" to "∂",
        "in" to "∈", "notin" to "∉", "subset" to "⊂", "cup" to "∪", "cap" to "∩",
        "forall" to "∀", "exists" to "∃", "nabla" to "∇", "propto" to "∝",
        "pi" to "π", "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ",
        "epsilon" to "ε", "theta" to "θ", "lambda" to "λ", "mu" to "μ", "nu" to "ν",
        "rho" to "ρ", "sigma" to "σ", "tau" to "τ", "phi" to "φ", "chi" to "χ",
        "psi" to "ψ", "omega" to "ω", "Delta" to "Δ", "Omega" to "Ω", "Sigma" to "Σ",
        "left" to "", "right" to "", "displaystyle" to "", "text" to "",
        "quad" to "  ", "qquad" to "   ", ";" to " ", "," to " ",
        "!" to "", ":" to " ",
    )

    /**
     * Indique si un texte contient de quoi justifier un rendu mathématique.
     * Volontairement strict : mieux vaut laisser une phrase tranquille que de
     * transformer une conversation normale en formules.
     */
    fun looksMathematical(text: String): Boolean {
        if (text.isBlank()) return false
        if (text.contains("\\frac") || text.contains("\\sqrt")) return true
        if (text.contains("^") || text.contains("√") || text.contains("²") || text.contains("³")) return true
        if (Regex("(?i)\\bsqrt\\s*\\(").containsMatchIn(text)) return true
        if (text.contains("\\times") || text.contains("\\pi") || text.contains("\\alpha")) return true
        if (simpleFraction.find(text) != null) return true
        // Un indice chimique : H_2O, CO_2...
        if (Regex("\\b[A-Z][a-z]?_[0-9]").containsMatchIn(text)) return true
        return false
    }

    /**
     * Fraction « nue » : deux termes courts séparés par une barre. Les bornes
     * excluent tout ce qui est collé à une lettre, un chiffre ou une autre
     * barre : « et/ou » et « https://example.org/a/b » ne sont donc jamais pris
     * pour des fractions.
     */
    private val simpleFraction = Regex(
        "(?<![\\p{L}\\d/])([0-9]{1,4}|[\\p{L}])\\s*/\\s*([0-9]{1,4}|[\\p{L}])(?![\\p{L}\\d/])",
    )

    /**
     * Contexte de date : « le 12/03 », « rendez-vous le 5/6 », « 12/03/2026 ».
     * Dans ce cas, les fractions nues de la ligne ne sont pas des fractions —
     * « 12/03 » est une date, pas un calcul.
     */
    private val dateContext = Regex(
        "(?i)(\\b\\d{1,2}\\s*/\\s*\\d{1,2}\\s*/\\s*\\d{2,4}\\b|rendez-vous|\\bdate\\b|\\bné[e]?\\b|anniversaire)",
    )

    /** Analyse une ligne complète et retourne sa représentation en arbre. */
    fun parse(text: String): MathNode {
        if (text.isEmpty()) return MathNode.Text("")
        val parser = LineParser(text)
        return parser.parseRow(stopAtBrace = false)
    }

    /** Un parseur par ligne : état local, aucune allocation superflue. */
    private class LineParser(private val src: String) {
        private var pos = 0
        private val buffer = StringBuilder()

        fun parseRow(stopAtBrace: Boolean): MathNode {
            val nodes = mutableListOf<MathNode>()
            while (pos < src.length) {
                val c = src[pos]
                if (stopAtBrace && c == '}') break
                when {
                    c == '\\' -> {
                        flush(nodes)
                        parseLatexCommand(nodes)
                    }
                    c == '{' -> {
                        flush(nodes)
                        pos++
                        nodes += parseRow(stopAtBrace = true)
                        if (pos < src.length && src[pos] == '}') pos++
                    }
                    c == '^' || c == '_' -> {
                        flush(nodes)
                        val superscript = c == '^'
                        pos++
                        val argument = parseArgument()
                        if (nodes.isNotEmpty()) {
                            val base = nodes.removeAt(nodes.lastIndex)
                            nodes += if (superscript) MathNode.Power(base, argument) else MathNode.Subscript(base, argument)
                        } else {
                            nodes += if (superscript) MathNode.Power(MathNode.Text(""), argument) else argument
                        }
                    }
                    c == '√' -> {
                        flush(nodes)
                        pos++
                        val argument = parseArgument()
                        nodes += MathNode.Root(argument)
                    }
                    else -> buffer.append(c).also { pos++ }
                }
            }
            flush(nodes)
            val merged = mergeText(nodes)
            return when {
                merged.isEmpty() -> MathNode.Text("")
                merged.size == 1 -> merged.first()
                else -> MathNode.Row(merged)
            }
        }

        /** Ajoute le texte accumulé, en détectant les fractions simples. */
        private fun flush(nodes: MutableList<MathNode>) {
            if (buffer.isEmpty()) return
            val chunk = buffer.toString()
            buffer.setLength(0)
            nodes += parsePlainChunk(chunk)
        }

        /** Détecte « 1/2 » (et « a/b » simple) dans un morceau de texte. */
        private fun parsePlainChunk(chunk: String): List<MathNode> {
            // Ligne datée (« rendez-vous le 12/03 ») : on ne fractionne rien.
            if (dateContext.containsMatchIn(src)) return listOf(MathNode.Text(chunk))
            val out = mutableListOf<MathNode>()
            var index = 0
            var plain = StringBuilder()
            simpleFraction.findAll(chunk).forEach { match ->
                val start = match.range.first
                plain.append(chunk, index, start)
                if (plain.isNotEmpty()) {
                    out += MathNode.Text(plain.toString())
                    plain = StringBuilder()
                }
                out += MathNode.Fraction(
                    numerator = MathNode.Text(match.groupValues[1]),
                    denominator = MathNode.Text(match.groupValues[2]),
                )
                index = match.range.last + 1
            }
            plain.append(chunk, index, chunk.length)
            if (plain.isNotEmpty()) out += MathNode.Text(plain.toString())
            return out
        }

        /** Lit `\frac{a}{b}`, `\sqrt{a}`, `\sqrt[3]{a}` ou un symbole. */
        private fun parseLatexCommand(nodes: MutableList<MathNode>) {
            pos++ // consomme le backslash
            val name = StringBuilder()
            while (pos < src.length && src[pos].isLetter()) {
                name.append(src[pos]); pos++
            }
            val command = name.toString()
            when (command) {
                "frac", "dfrac", "tfrac" -> {
                    val numerator = parseArgument()
                    val denominator = parseArgument()
                    nodes += MathNode.Fraction(numerator, denominator)
                }
                "sqrt" -> {
                    val degree = if (pos < src.length && src[pos] == '[') parseBracket() else null
                    val radicand = parseArgument()
                    nodes += MathNode.Root(radicand, degree)
                }
                "text", "mathrm", "mathbf", "operatorname" -> nodes += parseArgument()
                else -> {
                    // Symbole connu, ou nom littéral si inconnu (jamais de perte).
                    val symbol = latexSymbols[command] ?: command
                    if (symbol.isNotEmpty()) nodes += MathNode.Symbol(symbol)
                }
            }
        }

        /** Argument d'une commande : {groupe}, (groupe), ou atome unique. */
        private fun parseArgument(): MathNode {
            if (pos >= src.length) return MathNode.Text("")
            return when (src[pos]) {
                '{' -> {
                    pos++
                    val inner = parseRow(stopAtBrace = true)
                    if (pos < src.length && src[pos] == '}') pos++
                    inner
                }
                '(' -> {
                    pos++
                    val inner = parseRow(stopAtBrace = false)
                    if (pos < src.length && src[pos] == ')') pos++
                    inner
                }
                '[' -> parseBracket()
                '\\' -> {
                    val holder = mutableListOf<MathNode>()
                    parseLatexCommand(holder)
                    holder.firstOrNull() ?: MathNode.Text("")
                }
                else -> {
                    // Argument sans accolades : on prend tout le nombre s'il
                    // commence par un chiffre (« ^12 » = exposant 12,
                    // « √25 » = racine de 25), sinon un seul caractère
                    // (« H_2O » : l'indice est 2, le O reste du texte).
                    val builder = StringBuilder()
                    if (src[pos].isDigit()) {
                        while (pos < src.length && src[pos].isDigit()) {
                            builder.append(src[pos]); pos++
                        }
                    } else {
                        builder.append(src[pos]); pos++
                    }
                    MathNode.Text(builder.toString())
                }
            }
        }

        /** Contenu d'un crochet : « [3] » pour l'indice d'une racine cubique. */
        private fun parseBracket(): MathNode {
            pos++ // '['
            val builder = StringBuilder()
            while (pos < src.length && src[pos] != ']') {
                builder.append(src[pos]); pos++
            }
            if (pos < src.length) pos++ // ']'
            return MathNode.Text(builder.toString())
        }

        /** Fusionne les textes contigus : un seul nœud, lisible à l'écran. */
        private fun mergeText(nodes: List<MathNode>): List<MathNode> {
            val out = mutableListOf<MathNode>()
            nodes.forEach { node ->
                val previous = out.lastOrNull()
                if (node is MathNode.Text && previous is MathNode.Text) {
                    out[out.lastIndex] = MathNode.Text(previous.value + node.value)
                } else {
                    out += node
                }
            }
            return out.filterNot { it is MathNode.Text && it.value.isEmpty() }
        }
    }
}
