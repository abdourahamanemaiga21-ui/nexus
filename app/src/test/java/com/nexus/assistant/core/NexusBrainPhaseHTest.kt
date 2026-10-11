package com.nexus.assistant.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Phase H — intégration NexusBrain → outils réels (gateways factices) :
 * exécution automatique des actions non sensibles, confirmation des
 * sensibles, nouveaux statuts ToolResult (permission, introuvable, invalide).
 */
class NexusBrainPhaseHTest {

    /** Cerveau en mode local pur (sans IA) : le registre par défaut est indisponible. */
    @Test
    fun `outil indisponible produit une reponse honnete sans crash`() = runTest {
        val brain = NexusBrain()
        val response = brain.process("Ouvre WhatsApp", NexusContext(userInput = "Ouvre WhatsApp"))
        assertEquals(NexusIntent.OPEN_APP, response.intent)
        assertTrue(response.isError)
        assertTrue(response.text.contains("pas branché", ignoreCase = true))
    }

    @Test
    fun `action sensible exige confirmation puis execute apres Oui`() = runTest {
        val brain = NexusBrain()
        val pending = brain.process("Appelle maman", NexusContext(userInput = "Appelle maman"))
        assertTrue(pending.requiresConfirmation)
        assertNull(pending.error)

        val executed = brain.executePending(pending)
        // En JVM sans gateway : l'outil le dit honnêtement (jamais simulé).
        assertTrue(executed.isError)
        assertTrue(executed.text.contains("pas branché", ignoreCase = true))
    }

    @Test
    fun `executePending sans action produit une erreur maitrisee`() = runTest {
        val brain = NexusBrain()
        val response = NexusResponse("texte", NexusIntent.CHAT, NexusState.IDLE)
        val executed = brain.executePending(response)
        assertTrue(executed.isError)
        assertTrue(executed.error?.contains("aucune action") == true)
    }

    @Test
    fun `open URL est non sensible et route vers AppManager`() = runTest {
        val brain = NexusBrain()
        val response = brain.process("va sur google.com", NexusContext(userInput = "va sur google.com"))
        assertEquals(NexusIntent.OPEN_URL, response.intent)
        assertFalse(response.requiresConfirmation)
        assertNotNull(response.action)
    }

    @Test
    fun `parametres media correctement relies aux outils`() = runTest {
        val brain = NexusBrain()
        val pause = brain.process("mets en pause la musique", NexusContext(userInput = "pause"))
        assertEquals(NexusIntent.MEDIA_PAUSE, pause.intent)
        assertEquals("MediaManager", pause.action?.toolName)

        val next = brain.process("musique suivante", NexusContext(userInput = "suivante"))
        assertEquals(NexusIntent.MEDIA_NEXT, next.intent)
    }

    @Test
    fun `reglages wifi routent vers DeviceManager`() = runTest {
        val brain = NexusBrain()
        val response = brain.process("ouvre les paramètres Wi-Fi", NexusContext(userInput = "wifi"))
        assertEquals(NexusIntent.DEVICE_SETTINGS, response.intent)
        assertEquals("DeviceManager", response.action?.toolName)
        assertEquals("wifi", response.action?.parameters?.get("setting"))
    }

    @Test
    fun `email demande confirmation avec le destinataire`() = runTest {
        val brain = NexusBrain()
        val response = brain.process(
            "envoie un email à test@example.com",
            NexusContext(userInput = "envoie un email à test@example.com"),
        )
        assertEquals(NexusIntent.EMAIL, response.intent)
        assertTrue(response.requiresConfirmation)
        assertEquals("test@example.com", response.action?.parameters?.get("to"))
    }

    @Test
    fun `rappel non sensible est directement actionnable`() = runTest {
        val brain = NexusBrain()
        val response = brain.process(
            "rappelle-moi de réviser les maths à 18h",
            NexusContext(userInput = "rappelle-moi"),
        )
        assertEquals(NexusIntent.REMINDER, response.intent)
        assertFalse(response.requiresConfirmation)
        assertNotNull(response.action)
    }

    @Test
    fun `calendar route vers CalendarManager`() = runTest {
        val brain = NexusBrain()
        val response = brain.process(
            "ajoute un événement cours demain à 15h",
            NexusContext(userInput = "ajoute un événement"),
        )
        assertEquals(NexusIntent.CALENDAR, response.intent)
        assertEquals("CalendarManager", response.action?.toolName)
    }
}
