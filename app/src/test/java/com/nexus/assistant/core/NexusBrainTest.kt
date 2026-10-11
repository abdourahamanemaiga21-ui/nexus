package com.nexus.assistant.core

import com.nexus.assistant.core.tools.AppManager
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Les 10 cas exigés par la Phase D. Le cerveau est déterministe :
 * chaque intention testée correspond à un comportement vérifiable,
 * sans IA externe ni émulateur.
 */
class NexusBrainTest {

    private val brain = NexusBrain()

    private fun process(input: String, history: List<NexusMessage> = emptyList()): NexusResponse =
        runBlocking { brain.process(input, NexusContext(userInput = input, history = history)) }

    // 1. Message conversationnel
    @Test
    fun `message conversationnel produit une intention CHAT sans action`() = runTest {
        val response = process("Bonjour Nexus")
        assertEquals(NexusIntent.CHAT, response.intent)
        assertNull(response.action)
        assertFalse(response.isError)
        assertTrue(response.text.isNotBlank())
        assertFalse(response.text.contains("simulé", ignoreCase = true))
    }

    // 2. Ouverture d'application
    @Test
    fun `ouverture d application detecte OPEN_APP`() = runTest {
        val response = process("Ouvre WhatsApp")
        assertEquals(NexusIntent.OPEN_APP, response.intent)
        assertNotNull(response.action)
        assertEquals("AppManager", response.action?.toolName)
        assertEquals("WhatsApp", response.action?.parameters?.get("appName"))
        assertFalse(response.requiresConfirmation)
        // L'outil n'existe pas encore : Nexus doit le dire, jamais simuler.
        assertTrue(response.isError)
        assertTrue(response.text.contains("pas encore", ignoreCase = true))
    }

    // 3. Météo
    @Test
    fun `question meteo detecte WEATHER et signale l outil indisponible`() = runTest {
        val response = process("Quel temps fait-il ?")
        assertEquals(NexusIntent.WEATHER, response.intent)
        assertEquals("WebManager", response.action?.toolName)
        assertTrue(response.isError)
    }

    // 4. Appel
    @Test
    fun `appel detecte CALL avec contact et exige une confirmation`() = runTest {
        val response = process("Appelle maman")
        assertEquals(NexusIntent.CALL, response.intent)
        assertEquals("maman", response.action?.parameters?.get("contact"))
        assertEquals("CommunicationManager", response.action?.toolName)
        assertTrue(response.requiresConfirmation)
        assertNull(response.error)
    }

    // 5. SMS
    @Test
    fun `envoi de SMS detecte SMS et exige une confirmation`() = runTest {
        val response = process("Envoie un message à papa")
        assertEquals(NexusIntent.SMS, response.intent)
        assertTrue(response.requiresConfirmation)
        assertNotNull(response.action)
    }

    // 6. Rappel
    @Test
    fun `rappel detecte REMINDER avec la tache extraite`() = runTest {
        val response = process("Rappelle-moi de travailler à 20h")
        assertEquals(NexusIntent.REMINDER, response.intent)
        assertEquals("de travailler à 20h", response.action?.parameters?.get("task"))
        assertTrue(response.isError) // outil indisponible en Phase D
    }

    // 7. Intention inconnue
    @Test
    fun `entree inconnue produit UNKNOWN avec erreur`() = runTest {
        val response = process("blablabla")
        assertEquals(NexusIntent.UNKNOWN, response.intent)
        assertNull(response.action)
        assertTrue(response.isError)
    }

    // 8. Contexte vide
    @Test
    fun `contexte vide ne fait pas planter le cerveau`() = runTest {
        val response = process("Bonjour", history = emptyList())
        assertEquals(NexusIntent.CHAT, response.intent)
        assertTrue(response.text.isNotBlank())
    }

    // 9. Erreur : entrée vide
    @Test
    fun `entree vide ou blanche produit UNKNOWN sans crash`() = runTest {
        val response = process("   ")
        assertEquals(NexusIntent.UNKNOWN, response.intent)
        assertTrue(response.isError)
    }

    // 10. Demande nécessitant confirmation → refus = rien n'exécute
    @Test
    fun `confirmation refusee n execute rien et acceptee signale l indisponibilite`() = runTest {
        val pending = process("Appelle maman")
        assertTrue(pending.requiresConfirmation)

        // Refus : le ViewModel n'appelle pas executePending → aucune exécution.
        // Acceptation : le cerveau exécute l'outil, qui (sans gateway Android en
        // tests JVM) se signale honnêtement indisponible plutôt que de simuler.
        val executed = brain.executePending(pending)
        assertTrue(executed.isError)
        assertTrue(
            executed.text.contains("pas branché", ignoreCase = true),
            "l'outil indisponible doit le signaler honnêtement, obtenu : ${executed.text}",
        )
    }

    @Test
    fun `registre refuse l execution d un outil indisponible sans simulation`() = runTest {
        val tool = AppManager()
        val result = tool.execute(
            NexusAction(NexusIntent.OPEN_APP, tool.name, mapOf("appName" to "WhatsApp"))
        )
        assertTrue(result is ToolResult.Unavailable)
    }
}
