package com.nexus.assistant.core

import com.nexus.assistant.ai.AIError
import com.nexus.assistant.ai.AIOrchestrator
import com.nexus.assistant.ai.AIRequest
import com.nexus.assistant.ai.AIReply
import com.nexus.assistant.ai.AiResult
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Intégration NexusBrain → couche IA (Phase E). L'orchestrateur est factice :
 * aucun réseau, aucune clé. On vérifie que le cerveau route CHAT/UNKNOWN
 * vers l'IA, garde les actions locales, et dégrade proprement en cas d'erreur.
 * Convention : noms de tests ASCII (le FS de build refuse les accents).
 */
class NexusBrainAITest {

    /** Orchestrateur factice : réponse programmée, appels enregistrés. */
    private class FakeAI(
        var next: AiResult = AiResult.success(AIReply("reponse IA de test", "gemini")),
    ) : AIOrchestrator {
        val requests = mutableListOf<AIRequest>()
        override suspend fun complete(request: AIRequest): AiResult {
            requests += request
            return next
        }
    }

    @Test
    fun `demande conversationnelle passe par l IA et devient une reponse SPEAKING`() = runTest {
        val ai = FakeAI(AiResult.success(AIReply("Bonjour ! Comment puis-je t'aider ?", "gemini")))
        val brain = NexusBrain(ai = ai)

        val response = brain.process("Bonjour Nexus", NexusContext(userInput = "Bonjour Nexus"))

        assertEquals(NexusIntent.CHAT, response.intent)
        assertEquals(NexusState.SPEAKING, response.state)
        assertEquals("Bonjour ! Comment puis-je t'aider ?", response.text)
        assertEquals(null, response.error)
        assertEquals(1, ai.requests.size)
        assertEquals("Bonjour Nexus", ai.requests.first().userMessage)
    }

    @Test
    fun `l IA recoit un contexte filtre et borne`() = runTest {
        val ai = FakeAI()
        val brain = NexusBrain(ai = ai)
        val history = (1..12).map {
            NexusMessage(fromUser = it % 2 == 1, text = "message $it")
        }

        brain.process("Que peux-tu faire ?", NexusContext(userInput = "Que peux-tu faire ?", history = history))

        val request = ai.requests.single()
        assertEquals(8, request.history.size)
        assertEquals("message 12", request.history.last().text)
        assertEquals("Que peux-tu faire ?", request.userMessage)
    }

    @Test
    fun `erreur IA produit un message utilisateur propre sans detail technique`() = runTest {
        val ai = FakeAI(AiResult.failure(AIError.TIMEOUT, "gemini"))
        val brain = NexusBrain(ai = ai)

        val response = brain.process("Explique-moi les trous noirs", NexusContext(userInput = "trous noirs"))

        assertEquals(NexusIntent.CHAT, response.intent)
        assertEquals(AIError.TIMEOUT.userMessage, response.text)
        assertEquals("ia:TIMEOUT", response.error)
        assertTrue(response.isError)
        // Aucun détail technique (URL, clé, stack) ne fuit dans le message.
        assertFalse(response.text.contains("http"))
        assertFalse(response.text.contains("AIza"))
    }

    @Test
    fun `une action Android reste locale et ne consulte jamais l IA`() = runTest {
        val ai = FakeAI()
        val brain = NexusBrain(ai = ai)

        val response = brain.process("Appelle maman", NexusContext(userInput = "Appelle maman"))

        assertEquals(NexusIntent.CALL, response.intent)
        assertNotNull(response.action)
        assertEquals("CommunicationManager", response.action?.toolName)
        assertTrue(response.requiresConfirmation)
        assertEquals(0, ai.requests.size)
    }

    @Test
    fun `sans couche IA le cerveau garde son repli local Phase D`() = runTest {
        val brain = NexusBrain(ai = null)

        val chat = brain.process("Bonjour", NexusContext(userInput = "Bonjour"))
        assertEquals(NexusIntent.CHAT, chat.intent)
        assertTrue(chat.text.isNotBlank())
        assertFalse(chat.text.contains("Gemini"), "le repli local ne doit pas promettre Gemini")

        val unknown = brain.process("blablabla", NexusContext(userInput = "blablabla"))
        assertEquals(NexusIntent.UNKNOWN, unknown.intent)
        assertTrue(unknown.isError)
    }

    @Test
    fun `intention inconnue avec IA disponible est routee vers l IA`() = runTest {
        val ai = FakeAI(AiResult.success(AIReply("Je peux t'expliquer ça.", "gemini")))
        val brain = NexusBrain(ai = ai)

        // Entrée sans marqueur local connu : routage IA attendu.
        val response = brain.process("blablabla", NexusContext(userInput = "blablabla"))

        assertEquals(1, ai.requests.size)
        assertEquals(NexusIntent.CHAT, response.intent)
        assertEquals("Je peux t'expliquer ça.", response.text)
    }

    @Test
    fun `execution d une action confirmee reste inchangee par l IA`() = runTest {
        val ai = FakeAI()
        val brain = NexusBrain(ai = ai)
        val pending = brain.process("Appelle maman", NexusContext(userInput = "Appelle maman"))

        val executed = brain.executePending(pending)

        assertTrue(executed.isError)
        assertTrue(executed.text.contains("pas encore implémenté", ignoreCase = true))
        assertEquals(0, ai.requests.size)
    }
}
