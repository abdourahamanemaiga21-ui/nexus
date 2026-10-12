package com.nexus.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Phase H — tests JVM d'IntentAnalyzer : les nouvelles intentions
 * (réglages, média, URL, e-mail, numéros, corps SMS) et les
 * confirmations sensibles. 100 % déterministe.
 */
class IntentAnalyzerPhaseHTest {

    private val analyzer = IntentAnalyzer()

    // --- OPEN_APP -----------------------------------------------------------------

    @Test
    fun `ouvre WhatsApp detecte OPEN_APP avec le nom resolu`() {
        val analysis = analyzer.analyze("Ouvre WhatsApp")
        assertEquals(NexusIntent.OPEN_APP, analysis.intent)
        assertEquals("WhatsApp", analysis.parameters["appName"])
        assertFalse(analysis.sensitive)
    }

    @Test
    fun `ouvre l application WhatsApp est nettoye du remplissage`() {
        val analysis = analyzer.analyze("ouvre l'application WhatsApp")
        assertEquals(NexusIntent.OPEN_APP, analysis.intent)
        assertEquals("WhatsApp", analysis.parameters["appName"])
    }

    @Test
    fun `ouvre l appli youtube est nettoye du remplissage`() {
        val analysis = analyzer.analyze("ouvre l'appli YouTube")
        assertEquals(NexusIntent.OPEN_APP, analysis.intent)
        assertEquals("YouTube", analysis.parameters["appName"])
    }

    @Test
    fun `lance YouTube detecte OPEN_APP`() {
        val analysis = analyzer.analyze("lance YouTube")
        assertEquals(NexusIntent.OPEN_APP, analysis.intent)
        assertEquals("YouTube", analysis.parameters["appName"])
    }

    // --- DEVICE_SETTINGS ------------------------------------------------------------

    @Test
    fun `parametres wifi detectes`() {
        val analysis = analyzer.analyze("ouvre les paramètres Wi-Fi")
        assertEquals(NexusIntent.DEVICE_SETTINGS, analysis.intent)
        assertEquals("wifi", analysis.parameters["setting"])
    }

    @Test
    fun `parametres bluetooth detectes`() {
        val analysis = analyzer.analyze("paramètres bluetooth")
        assertEquals(NexusIntent.DEVICE_SETTINGS, analysis.intent)
        assertEquals("bluetooth", analysis.parameters["setting"])
    }

    @Test
    fun `parametres son et ecran detectes`() {
        assertEquals("sound", analyzer.analyze("ouvre les paramètres son").parameters["setting"])
        assertEquals("display", analyzer.analyze("ouvre les paramètres d'affichage").parameters["setting"])
    }

    @Test
    fun `localisation detectee`() {
        assertEquals("location", analyzer.analyze("ouvre les paramètres de localisation").parameters["setting"])
    }

    // --- CALL --------------------------------------------------------------------------

    @Test
    fun `appelle maman detecte CALL sensible`() {
        val analysis = analyzer.analyze("Appelle maman")
        assertEquals(NexusIntent.CALL, analysis.intent)
        assertEquals("maman", analysis.parameters["contact"])
        assertTrue(analysis.sensitive)
    }

    @Test
    fun `compose le numero detecte CALL avec number`() {
        val analysis = analyzer.analyze("compose le 76 12 34 56")
        assertEquals(NexusIntent.CALL, analysis.intent)
        assertEquals("76 12 34 56", analysis.parameters["number"])
        assertTrue(analysis.sensitive)
    }

    // --- SMS ------------------------------------------------------------------------------

    @Test
    fun `envoie un SMS a maman detecte SMS sensible`() {
        val analysis = analyzer.analyze("Envoie un SMS à maman")
        assertEquals(NexusIntent.SMS, analysis.intent)
        assertEquals("maman", analysis.parameters["recipient"])
        assertTrue(analysis.sensitive)
    }

    @Test
    fun `SMS avec corps extrait le destinataire et le message`() {
        val analysis = analyzer.analyze("Envoie un SMS à papa dis que j'arrive")
        assertEquals(NexusIntent.SMS, analysis.intent)
        assertEquals("papa", analysis.parameters["recipient"])
        assertTrue(analysis.parameters["body"]?.contains("j'arrive") == true)
    }

    // --- EMAIL --------------------------------------------------------------------------------

    @Test
    fun `email a une adresse detecte EMAIL sensible`() {
        val analysis = analyzer.analyze("envoie un email à test@example.com")
        assertEquals(NexusIntent.EMAIL, analysis.intent)
        assertEquals("test@example.com", analysis.parameters["to"])
        assertTrue(analysis.sensitive)
    }

    // --- MEDIA --------------------------------------------------------------------------------------

    @Test
    fun `mets en pause detecte MEDIA_PAUSE`() {
        assertEquals(NexusIntent.MEDIA_PAUSE, analyzer.analyze("mets en pause la musique").intent)
    }

    @Test
    fun `pause la musique detecte MEDIA_PAUSE`() {
        assertEquals(NexusIntent.MEDIA_PAUSE, analyzer.analyze("pause la musique").intent)
    }

    @Test
    fun `reprends la musique detecte MEDIA_PLAY`() {
        assertEquals(NexusIntent.MEDIA_PLAY, analyzer.analyze("reprends la musique").intent)
    }

    @Test
    fun `musique suivante detecte MEDIA_NEXT`() {
        assertEquals(NexusIntent.MEDIA_NEXT, analyzer.analyze("musique suivante").intent)
    }

    @Test
    fun `piste precedente detecte MEDIA_PREVIOUS`() {
        assertEquals(NexusIntent.MEDIA_PREVIOUS, analyzer.analyze("piste précédente").intent)
    }

    // --- REMINDER / CALENDAR ------------------------------------------------------------------------

    @Test
    fun `rappelle moi detecte REMINDER avec la tache`() {
        val analysis = analyzer.analyze("rappelle-moi de réviser à 18h")
        assertEquals(NexusIntent.REMINDER, analysis.intent)
        assertTrue(analysis.parameters["task"]?.contains("réviser") == true)
        assertFalse(analysis.sensitive)
    }

    @Test
    fun `ajoute un evenement detecte CALENDAR`() {
        val analysis = analyzer.analyze("ajoute un événement cours de maths demain à 15h")
        assertEquals(NexusIntent.CALENDAR, analysis.intent)
        assertTrue(analysis.parameters["event"]?.contains("cours de maths") == true)
    }

    // --- WEB -----------------------------------------------------------------------------------------

    @Test
    fun `cherche detecte SEARCH_WEB avec la requete`() {
        val analysis = analyzer.analyze("cherche les nombres complexes")
        assertEquals(NexusIntent.SEARCH_WEB, analysis.intent)
        assertEquals("les nombres complexes", analysis.parameters["query"])
    }

    @Test
    fun `va sur une URL detecte OPEN_URL`() {
        val analysis = analyzer.analyze("va sur google.com")
        assertEquals(NexusIntent.OPEN_URL, analysis.intent)
        assertEquals("google.com", analysis.parameters["url"])
    }

    @Test
    fun `ouvre example org detecte OPEN_URL plutot que OPEN_APP`() {
        val analysis = analyzer.analyze("ouvre example.org/page")
        assertEquals(NexusIntent.OPEN_URL, analysis.intent)
    }

    // --- Ambiguïtés ---------------------------------------------------------------------------------------

    @Test
    fun `entree banale reste UNKNOWN ou CHAT`() {
        val analysis = analyzer.analyze("blablabla")
        assertTrue(analysis.intent == NexusIntent.UNKNOWN || analysis.intent == NexusIntent.CHAT)
    }

    @Test
    fun `Oui seul ne declenche aucune action`() {
        val analysis = analyzer.analyze("Oui")
        assertTrue(analysis.intent == NexusIntent.UNKNOWN || analysis.intent == NexusIntent.CHAT)
    }
}
