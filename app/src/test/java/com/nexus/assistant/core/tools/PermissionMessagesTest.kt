package com.nexus.assistant.core.tools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Une autorisation manquante ne doit jamais laisser l'utilisateur devant une
 * impasse : le texte explique ce que l'autorisation change, et un refus dit
 * franchement l'alternative praticable.
 */
class PermissionMessagesTest {

    @Test
    fun `contacts - explication, bouton et refus en francais`() {
        val permission = PermissionMessages.READ_CONTACTS

        val explain = PermissionMessages.explain(permission, fr = true)
        assertTrue(explain.contains("contacts"), explain)
        assertTrue(explain.contains("ton téléphone"), explain)

        assertEquals("Autoriser les contacts", PermissionMessages.allowLabel(permission, fr = true))

        val denied = PermissionMessages.denied(permission, fr = true)
        assertTrue(denied.contains("numéro"), denied)
        assertTrue(denied.contains("Réglages"), denied)
    }

    @Test
    fun `contacts - version anglaise`() {
        val permission = PermissionMessages.READ_CONTACTS
        assertTrue(PermissionMessages.explain(permission, fr = false).contains("contacts"))
        assertEquals("Allow contacts", PermissionMessages.allowLabel(permission, fr = false))
        assertTrue(PermissionMessages.denied(permission, fr = false).contains("Settings"))
    }

    @Test
    fun `autorisation inconnue - texte generique sans invention`() {
        val unknown = "android.permission.SOMETHING_ELSE"
        assertEquals("Autoriser", PermissionMessages.allowLabel(unknown, fr = true))
        assertTrue(PermissionMessages.explain(unknown, fr = true).contains("autorisation Android"))
        assertTrue(PermissionMessages.denied(unknown, fr = false).contains("permission"))
    }

    @Test
    fun `calendrier - explication, bouton et refus parlent de l'agenda`() {
        listOf(PermissionMessages.READ_CALENDAR, PermissionMessages.WRITE_CALENDAR).forEach { p ->
            val explain = PermissionMessages.explain(p, fr = true)
            assertTrue(explain.contains("agenda"), explain)
            assertTrue(explain.contains("restent sur l'appareil"), explain)
            assertEquals("Autoriser l'agenda", PermissionMessages.allowLabel(p, fr = true))
            val denied = PermissionMessages.denied(p, fr = true)
            assertTrue(denied.contains("calendrier"), denied)
            assertTrue(denied.contains("Réglages"), denied)
        }
        assertEquals(
            "Allow calendar",
            PermissionMessages.allowLabel(PermissionMessages.READ_CALENDAR, fr = false),
        )
    }

    @Test
    fun `accord - la suite est dite honnetement`() {
        assertTrue(PermissionMessages.granted(fr = true).contains("autorisé"))
        assertTrue(PermissionMessages.granted(fr = false).contains("Allowed"))
    }
}
