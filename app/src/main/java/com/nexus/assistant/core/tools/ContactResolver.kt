package com.nexus.assistant.core.tools

import com.nexus.assistant.core.ToolResult

/**
 * Résolution d'un nom de contact vers un numéro, via ContactsContract côté
 * Android. Interface pure : la gateway Android lit le ContentResolver, les
 * tests injectent un fake. Nexus ne choisit jamais arbitrairement un contact
 * ou un numéro en cas d'ambiguïté : il demande.
 */
interface ContactResolver {
    /**
     * Résultat de recherche d'un contact par nom.
     */
    sealed interface Match {
        /** Exactement un contact, un seul numéro : prêt à appeler/SMS. */
        data class Unique(val displayName: String, val address: String) : Match

        /** Plusieurs contacts correspondent : Nexus liste et demande. */
        data class Ambiguous(val displayName: String, val candidates: List<String>) : Match

        /** Un contact, plusieurs numéros : Nexus demande lequel. */
        data class MultipleNumbers(val displayName: String, val numbers: List<String>) : Match

        /** Aucun contact ne correspond. */
        data object None : Match

        /** Permission READ_CONTACTS refusée : l'outil saura réagir. */
        data object PermissionMissing : Match

        /** Erreur technique de lecture (ContentResolver, curseur...). */
        data class Error(val message: String) : Match
    }

    /** Recherche par nom libre (normalisation gérée côté implémentation). */
    fun find(query: String): Match
}

/** Utilitaires partagés CommunicationManager / tests pour les réponses contact. */
object ContactMessages {
    fun ambiguous(name: String, candidates: List<String>): String {
        val list = candidates.joinToString(", ") { "« $it »" }
        return "J'ai trouvé plusieurs contacts pour « $name » : $list. Lequel veux-tu ?"
    }

    fun multipleNumbers(name: String, numbers: List<String>): String {
        val list = numbers.joinToString(", ") { it }
        return "« $name » a plusieurs numéros : $list. Lequel dois-je utiliser ?"
    }

    const val NONE: String = "Je n'ai pas trouvé ce contact sur ton téléphone."
}
