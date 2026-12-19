package com.nexus.assistant.core.tools

import com.nexus.assistant.core.ToolResult

/**
 * Un numéro d'un contact, avec son libellé tel qu'il est enregistré dans le
 * carnet d'adresses (« Orange », « Malitel », « Mobile », « Domicile »…).
 *
 * Le libellé est ce qui permet à l'utilisateur de choisir : « appelle le
 * numéro Orange de Maman ». Sans lui, Nexus ne pourrait que demander « lequel ? »
 * sans jamais savoir lequel est lequel.
 */
data class ContactNumber(
    /** Numéro tel que stocké ([address]). */
    val number: String,
    /** Libellé lisible (« Orange », « Malitel », « Mobile »…), null si aucun. */
    val label: String? = null,
) {
    /** Forme annonçable : « +221 77 000 00 00 (Orange) ». */
    val display: String get() = if (label.isNullOrBlank()) number else "$number ($label)"
}

/**
 * Résolution d'un nom de contact vers un numéro, via ContactsContract côté
 * Android. Interface pure : la gateway Android lit le ContentResolver, les
 * tests injectent un fake. Nexus ne choisit jamais arbitrairement un contact
 * ou un numéro en cas d'ambiguïté : il annonce les numéros et leurs libellés.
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

        /**
         * Un contact, plusieurs numéros : Nexus annonce TOUS les numéros avec
         * leur libellé, puis utilise celui que l'utilisateur désigne
         * (« le numéro Orange »).
         */
        data class MultipleNumbers(val displayName: String, val numbers: List<ContactNumber>) : Match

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

    /**
     * Annonce tous les numéros avec leur libellé, et dit exactement comment
     * choisir : c'est la réponse à « appelle Maman » quand Maman a plusieurs
     * numéros (Orange, Malitel…).
     */
    fun multipleNumbers(name: String, numbers: List<ContactNumber>): String {
        val list = numbers.joinToString(", ") { it.display }
        return "« $name » a plusieurs numéros : $list. Dis-moi lequel, " +
            "par exemple « le numéro Orange »."
    }

    /** Réponse à « liste les numéros de X » : tous, avec leurs libellés. */
    fun numbersList(name: String, numbers: List<ContactNumber>): String {
        val list = numbers.joinToString(", ") { it.display }
        return "Numéros de « $name » : $list."
    }

    /** Nombre de numéros trouvés pour un contact (0 = aucun). */
    fun count(name: String, numbers: List<ContactNumber>): Int = numbers.size

    /** Phrase d'erreur quand un libellé demandé n'existe pas chez ce contact. */
    fun unknownLabel(name: String, label: String, numbers: List<ContactNumber>): String {
        val list = numbers.joinToString(", ") { it.display }
        return "« $name » n'a pas de numéro « $label ». Voici les numéros disponibles : $list."
    }

    const val NONE: String = "Je n'ai pas trouvé ce contact sur ton téléphone."
}
