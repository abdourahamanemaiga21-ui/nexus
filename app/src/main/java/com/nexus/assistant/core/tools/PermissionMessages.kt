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

    /** Lecture de l'agenda (CalendarContract) : « qu'est-ce que j'ai demain ? ». */
    const val READ_CALENDAR: String = "android.permission.READ_CALENDAR"

    /** Écriture dans l'agenda : « ajoute un rendez-vous demain à 15h ». */
    const val WRITE_CALENDAR: String = "android.permission.WRITE_CALENDAR"

    /** Pourquoi l'autorisation est nécessaire, sans jargon. */
    fun explain(permission: String, fr: Boolean): String = when (permission) {
        READ_CONTACTS -> if (fr) {
            "Pour appeler ou écrire à un contact par son nom, Nexus doit lire tes contacts. " +
                "La lecture reste sur ton téléphone : rien n'est envoyé."
        } else {
            "To call or text a contact by name, Nexus needs to read your contacts. " +
                "It stays on your phone: nothing is sent."
        }
        READ_CALENDAR, WRITE_CALENDAR -> if (fr) {
            "Pour lire ton agenda et y ajouter tes rendez-vous, Nexus doit accéder au " +
                "calendrier du téléphone. Les événements restent sur l'appareil : rien n'est envoyé."
        } else {
            "To read your calendar and add your events, Nexus needs access to the phone's " +
                "calendar. Events stay on the device: nothing is sent."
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
        READ_CALENDAR, WRITE_CALENDAR -> if (fr) "Autoriser l'agenda" else "Allow calendar"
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
        READ_CALENDAR, WRITE_CALENDAR -> if (fr) {
            "Sans accès au calendrier, je ne peux pas lire ton agenda ni y ajouter un " +
                "rendez-vous. Autorise-le dans Réglages → Applications → Nexus → Autorisations."
        } else {
            "Without calendar access, I can't read your agenda or add an event. Allow it in " +
                "Settings → Apps → Nexus → Permissions."
        }
        else -> if (fr) {
            "Sans cette autorisation, je ne peux pas faire cette action."
        } else {
            "Without this permission, I can't do this action."
        }
    }
}
