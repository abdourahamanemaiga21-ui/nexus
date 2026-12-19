package com.nexus.assistant.ui.vocal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L'écran de diagnostic doit dire la vérité, pas afficher des valeurs
 * décoratives : permissions réelles, dernière intention et journal.
 */
class DiagnosticInfoTest {

    private fun info(
        crashLog: String? = null,
        contacts: Boolean = false,
    ) = DiagnosticInfo(
        lastIntent = "Agenda",
        aiEngine = "Google Gemini",
        configuredEngines = 2,
        totalEngines = 9,
        contacts = contacts,
        calendar = true,
        sms = false,
        notifications = true,
        accessibility = false,
        crashLog = crashLog,
    )

    @Test
    fun `les lignes refletent les valeurs reelles`() {
        val lines = info().lines(french = true).toMap()
        assertEquals("Agenda", lines["Dernière intention"])
        assertEquals("Google Gemini", lines["Moteur IA utilisé"])
        assertEquals("2/9", lines["Moteurs configurés"])
        assertEquals("Non accordée", lines["Contacts"])
        assertEquals("Accordée", lines["Agenda"])
        assertEquals("Non accordée", lines["SMS"])
        assertEquals("Accordée", lines["Notifications"])
        assertEquals("Inactif", lines["Accessibilité"])
        assertEquals("aucun incident enregistré", lines["Journal"])
    }

    @Test
    fun `une permission accordee est dite accordee`() {
        val lines = info(contacts = true).lines(french = true).toMap()
        assertEquals("Accordée", lines["Contacts"])
    }

    @Test
    fun `le texte partage contient le diagnostic et le journal`() {
        val text = info(crashLog = "ligne 1\nligne 2").shareText(french = true)
        assertTrue(text.contains("Nexus — diagnostic"))
        assertTrue(text.contains("Dernière intention : Agenda"))
        assertTrue(text.contains("--- Journal ---"))
        assertTrue(text.contains("ligne 2"))
    }

    @Test
    fun `le journal partage est tronque sans secret`() {
        val long = "x".repeat(DiagnosticInfo.MAX_LOG_CHARS + 500)
        val text = info(crashLog = long).shareText(french = false)
        // Le diagnostic reste lisible : le journal ne dépasse pas la limite.
        assertTrue(text.length < DiagnosticInfo.MAX_LOG_CHARS + 1_000)
        assertFalse(text.contains("API_KEY"))
    }

    @Test
    fun `les libelles anglais sont fournis`() {
        val lines = info().lines(french = false).toMap()
        assertEquals("Last intent", lines.keys.first())
        assertEquals("Not granted", lines["Contacts"])
        assertEquals("inactive", lines["Accessibility"]?.lowercase())
    }
}
