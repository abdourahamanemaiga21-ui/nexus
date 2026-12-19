package com.nexus.assistant.core.tools

import com.nexus.assistant.core.ToolResult

/**
 * Cible d'un appel ou d'un SMS : un numéro écrit par l'utilisateur, ou un nom
 * de contact à résoudre dans le carnet d'adresses de l'appareil — avec, si
 * l'utilisateur le dit, le **libellé** du numéro (« le numéro Orange de
 * Maman », « le mobile de Papa »).
 *
 * Règle tenue partout : Nexus n'invente jamais un numéro et ne choisit jamais
 * un numéro à la place de l'utilisateur. Quand un contact a plusieurs
 * numéros, il les annonce tous avec leur libellé et laisse choisir.
 *
 * 100 % pur Kotlin (aucune dépendance Android) : testable en JVM. La gateway
 * Android ne fournit que le [ContactResolver] réel.
 */
object ContactTarget {

    /** Résultat d'une résolution de cible. */
    sealed interface Outcome {
        /** Numéro réel à composer ([displayName] renseigné si venu d'un contact). */
        data class Ready(val number: String, val displayName: String? = null) : Outcome

        /**
         * Le contact a plusieurs numéros : [numbers] les décrit tous (avec
         * libellés) pour que Nexus les annonce et laisse choisir.
         */
        data class NeedsNumber(
            val displayName: String,
            val numbers: List<ContactNumber>,
            val askedLabel: String? = null,
        ) : Outcome

        /** Rien à composer : le message dit pourquoi, sans inventer de numéro. */
        data class Unusable(val result: ToolResult) : Outcome
    }

    /**
     * Résout une cible d'appel/SMS. [target] est le texte fourni par l'IA,
     * l'utilisateur ou un outil (« +221 77 000 00 00 », « Maman »,
     * « le numéro Orange de Maman »).
     */
    fun resolve(target: String, contacts: ContactResolver?): Outcome {
        val cleaned = target.trim()
        if (cleaned.isEmpty()) {
            return Outcome.Unusable(
                ToolResult.InvalidInput("Je n'ai pas de numéro à appeler : donne-moi le numéro."),
            )
        }

        // Numéro écrit explicitement : aucun appel au carnet d'adresses.
        if (ActionParsers.isExplicitNumber(cleaned)) return Outcome.Ready(cleaned)

        // « le numéro Orange de Maman » → nom = « Maman », libellé = « Orange ».
        val (name, labelHint) = splitLabelHint(cleaned)

        val resolver = contacts ?: return Outcome.Unusable(
            ToolResult.InvalidInput(
                "Je n'ai pas de numéro pour « $cleaned » : donne-moi le numéro, " +
                    "par exemple « appelle +221 77 000 00 00 ».",
            ),
        )

        return when (val match = resolver.find(name)) {
            is ContactResolver.Match.Unique -> Outcome.Ready(match.address, match.displayName)

            is ContactResolver.Match.Ambiguous -> Outcome.Unusable(
                ToolResult.InvalidInput(ContactMessages.ambiguous(name, match.candidates)),
            )

            // Plusieurs numéros : on n'en choisit aucun en silence. Le libellé
            // demandé (« Orange ») est honoré s'il existe ; sinon Nexus annonce
            // tous les numéros disponibles pour que l'utilisateur tranche.
            is ContactResolver.Match.MultipleNumbers -> {
                val chosen = pickByLabel(match.numbers, labelHint)
                when {
                    chosen != null -> Outcome.Ready(
                        chosen.number,
                        match.displayName + (chosen.label?.let { " ($it)" } ?: ""),
                    )
                    labelHint != null -> Outcome.Unusable(
                        ToolResult.InvalidInput(
                            ContactMessages.unknownLabel(match.displayName, labelHint, match.numbers),
                        ),
                    )
                    else -> Outcome.NeedsNumber(match.displayName, match.numbers)
                }
            }

            ContactResolver.Match.None -> Outcome.Unusable(
                ToolResult.NotFound("${ContactMessages.NONE} Dis-moi le numéro à utiliser."),
            )
            ContactResolver.Match.PermissionMissing -> Outcome.Unusable(
                ToolResult.PermissionRequired(
                    "Je n'ai pas accès à tes contacts : autorise-les dans les réglages " +
                        "pour appeler « $name » par son nom.",
                    "android.permission.READ_CONTACTS",
                ),
            )
            is ContactResolver.Match.Error -> Outcome.Unusable(
                ToolResult.Failure("Je n'ai pas pu lire les contacts.", match.message),
            )
        }
    }

    /**
     * Cherche le numéro portant le libellé demandé. Comparaison sans casse ni
     * accents, par égalité puis par contenance (« orange money » contient
     * « orange ») : le libellé est du texte libre saisi par l'utilisateur.
     */
    fun pickByLabel(numbers: List<ContactNumber>, labelHint: String?): ContactNumber? {
        if (labelHint.isNullOrBlank()) return null
        val wanted = normalize(labelHint)
        if (wanted.isEmpty()) return null
        return numbers.firstOrNull { normalize(it.label.orEmpty()) == wanted }
            ?: numbers.firstOrNull {
                val label = normalize(it.label.orEmpty())
                label.isNotEmpty() && (label.contains(wanted) || wanted.contains(label))
            }
    }

    /**
     * Sépare le libellé du numéro et le nom du contact.
     *
     * Formes reconnues :
     *  - « le numéro Orange de Maman » → (« Maman », « Orange »)
     *  - « le mobile de Papa »         → (« Papa », « mobile »)
     *  - « Maman Orange »              → (« Maman », « Orange »)
     *  - « Maman »                     → (« Maman », null)
     */
    fun splitLabelHint(raw: String): Pair<String, String?> {
        var text = raw.trim().trim('.', '?', '!', ' ')

        // « le numéro <libellé> de <nom> » / « le numéro de <nom> »
        Regex(
            """(?i)^(?:le|la|un)?\s*num[ée]ro\s+(?:(.+?)\s+)?(?:de|d['’]|du|pour)\s+(.+)$""",
        ).find(text)?.let { m ->
            val hint = m.groupValues[1].trim().ifEmpty { null }
            val name = m.groupValues[2].trim()
            if (name.isNotEmpty()) return name to hint
        }

        // « le <libellé> de <nom> » (« le mobile de Papa », « la ligne Orange de Maman »)
        Regex("""(?i)^(?:le|la|l['’])?\s*(.+?)\s+(?:de|d['’]|du|pour)\s+(.+)$""").find(text)?.let { m ->
            val hint = m.groupValues[1].trim()
            val name = m.groupValues[2].trim()
            // On ne prend « X de Y » pour un libellé que si X ressemble à un
            // libellé court (un mot ou deux), pas à une phrase.
            if (name.isNotEmpty() && hint.isNotEmpty() && hint.split(' ').size <= 2 &&
                !hint.lowercase().startsWith("num")
            ) {
                return name to hint
            }
        }

        // « Maman Orange » : dernier mot = libellé s'il ne ressemble pas à un nom
        // composé courant (deux mots de nom de famille restent un nom).
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size == 2 && looksLikeLabel(words[1])) {
            return words[0] to words[1]
        }

        return text to null
    }

    /** true si le mot ressemble à un libellé de ligne (Orange, Malitel, mobile…). */
    private fun looksLikeLabel(word: String): Boolean {
        val normalized = normalize(word)
        if (normalized.isEmpty()) return false
        return normalized in COMMON_LABELS ||
            COMMON_LABELS.any { normalized.contains(it) || it.contains(normalized) }
    }

    /** Libellés fréquents (opérateurs et types) : sert à la détection, jamais à choisir. */
    private val COMMON_LABELS = listOf(
        "orange", "malitel", "moov", "free", "sotelma", "expresso", "telecel", "mtn", "airtel",
        "mobile", "portable", "cellulaire", "domicile", "maison", "fixe", "bureau", "travail",
        "perso", "personnel", "pro", "professionnel", "whatsapp", "principal", "autre",
    )

    /** Minuscules sans accents ni ponctuation : comparaisons de libellés. */
    private fun normalize(text: String): String =
        java.text.Normalizer.normalize(text.lowercase().trim(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
}
