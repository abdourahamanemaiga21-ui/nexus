package com.nexus.assistant.core.tools

/**
 * Textes de la bannière d'autorisation Android.
 *
 * Quand un outil renvoie [com.nexus.assistant.core.ToolResult.PermissionRequired],
 * Nexus ne se contente pas d'un message : il propose de déclencher le vrai
 * dialogue système, avec une explication claire de ce que l'autorisation
 * change. Un refus est dit franchement, avec l'alternative praticable.
 *
 * 100 % pur Kotlin : testable en JVM.
 */
object PermissionMessages {

    /** Autorisation de lecture du carnet d'adresses (appel/SMS par nom). */
    const val READ_CONTACTS: String = "android.permission.READ_CONTACTS"

    /** Pourquoi l'autorisation est nécessaire, sans jargon. */
    fun explain(permission: String, fr: Boolean): String = when (permission) {
        READ_CONTACTS -> if (fr) {
            "Pour appeler ou écrire à un contact par son nom, Nexus doit lire tes contacts. " +
                "La lecture reste sur ton téléphone : rien n'est envoyé."
        } else {
            "To call or text a contact by name, Nexus needs to read your contacts. " +
                "It stays on your phone: nothing is sent."
        }
        else -> if (fr) {
            "Cette action a besoin d'une autorisation Android."
        } else {
            "This action needs an Android permission."
        }
    }

    /** Libellé du bouton qui déclenche le dialogue système. */
    fun allowLabel(permission: String, fr: Boolean): String = when (permission) {
        READ_CONTACTS -> if (fr) "Autoriser les contacts" else "Allow contacts"
        else -> if (fr) "Autoriser" else "Allow"
    }

    /** Confirmation honnête une fois l'autorisation accordée. */
    fun granted(fr: Boolean): String = if (fr) {
        "C'est autorisé. Redemande l'action et je la fais tout de suite."
    } else {
        "Allowed. Ask again and I'll do it right away."
    }

    /** Refus : ce qui reste possible, et comment revenir dessus. */
    fun denied(permission: String, fr: Boolean): String = when (permission) {
        READ_CONTACTS -> if (fr) {
            "Sans accès aux contacts, appelle par un numéro (« appelle +221 77 000 00 00 ») " +
                "ou autorise-le plus tard dans Réglages."
        } else {
            "Without contacts access, call by number (“call +1 555 0100”) " +
                "or allow it later in Settings."
        }
        else -> if (fr) {
            "Sans cette autorisation, je ne peux pas faire cette action."
        } else {
            "Without this permission, I can't do this action."
        }
    }
}
