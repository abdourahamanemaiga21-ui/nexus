package com.nexus.assistant.core.tools

import com.nexus.assistant.core.ToolResult

/**
 * Cible d'un appel ou d'un SMS : un numéro écrit par l'utilisateur, ou un nom
 * de contact à résoudre dans le carnet d'adresses de l'appareil.
 *
 * Règle tenue partout : Nexus n'invente jamais un numéro et ne choisit jamais
 * un contact à la place de l'utilisateur. Nom ambigu, contact à plusieurs
 * numéros, permission refusée, contact inconnu : chaque cas a son message
 * clair — le composeur ne s'ouvre jamais sur une cible imaginaire.
 *
 * 100 % pur Kotlin (aucune dépendance Android) : testable en JVM. La gateway
 * Android ne fournit que le [ContactResolver] réel.
 */
object ContactTarget {

    /** Résultat d'une résolution de cible. */
    sealed interface Outcome {
        /** Numéro réel à composer ([displayName] renseigné si venu d'un contact). */
        data class Ready(val number: String, val displayName: String? = null) : Outcome

        /** Rien à composer : le message dit pourquoi, sans inventer de numéro. */
        data class Unusable(val result: ToolResult) : Outcome
    }

    /**
     * Résout une cible d'appel/SMS. [target] est le texte fourni par l'IA,
     * l'utilisateur ou un outil (« +221 77 000 00 00 », « Maman »).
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

        val resolver = contacts ?: return Outcome.Unusable(
            ToolResult.InvalidInput(
                "Je n'ai pas de numéro pour « $cleaned » : donne-moi le numéro, " +
                    "par exemple « appelle +221 77 000 00 00 ».",
            ),
        )

        return when (val match = resolver.find(cleaned)) {
            is ContactResolver.Match.Unique -> Outcome.Ready(match.address, match.displayName)
            is ContactResolver.Match.Ambiguous -> Outcome.Unusable(
                ToolResult.InvalidInput(ContactMessages.ambiguous(cleaned, match.candidates)),
            )
            // Plusieurs numéros pour un même contact : Nexus prend le premier
            // (numéro par défaut du carnet), sans faire trancher l'utilisateur.
            is ContactResolver.Match.MultipleNumbers -> match.numbers.firstOrNull()
                ?.let { Outcome.Ready(it, match.displayName) }
                ?: Outcome.Unusable(ToolResult.NotFound(ContactMessages.NONE))
            ContactResolver.Match.None -> Outcome.Unusable(
                ToolResult.NotFound("${ContactMessages.NONE} Dis-moi le numéro à utiliser."),
            )
            ContactResolver.Match.PermissionMissing -> Outcome.Unusable(
                ToolResult.PermissionRequired(
                    "Je n'ai pas accès à tes contacts : autorise-les dans les réglages " +
                        "pour appeler « $cleaned » par son nom.",
                    "android.permission.READ_CONTACTS",
                ),
            )
            is ContactResolver.Match.Error -> Outcome.Unusable(
                ToolResult.Failure("Je n'ai pas pu lire les contacts.", match.message),
            )
        }
    }
}
