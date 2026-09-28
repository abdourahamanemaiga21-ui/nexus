package com.nexus.assistant.ui

import com.nexus.assistant.ai.AIError
import com.nexus.assistant.ai.AIOrchestrator
import com.nexus.assistant.ai.AIRequest
import com.nexus.assistant.ai.AIReply
import com.nexus.assistant.ai.AiResult
import com.nexus.assistant.core.NexusBrain
import com.nexus.assistant.core.NexusContext
import com.nexus.assistant.core.NexusCortex
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.NexusMessage
import com.nexus.assistant.core.NexusResponse
import com.nexus.assistant.core.NexusRole
import com.nexus.assistant.core.NexusState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Conversation texte réelle (Phase F) : cycle complet
 * Utilisateur → ChatViewModel → NexusBrain → IA → UiState.
 *
 * Deux cerveaux sont utilisés :
 * - [RealBrainWithAI] : vrai NexusBrain + orchestrateur IA factice (routing).
 * - [ScriptedBrain] : cerveau factice à réponses programmées (états, lenteur).
 *
 * 100 % hors ligne, aucune clé. Noms de tests ASCII (contrainte FS de build).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {

    // --- Fakes --------------------------------------------------------------

    /** Orchestrateur IA factice : résultat programmé, requêtes enregistrées. */
    private class FakeAI(
        var next: AiResult = AiResult.success(AIReply("reponse IA", "gemini")),
        /** Suspension longue par réélections (termine sous advanceUntilIdle). */
        val slowYields: Boolean = false,
        /** Portail jamais complété : la requête reste en cours jusqu'à annulation. */
        private val gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null,
    ) : AIOrchestrator {
        val requests = mutableListOf<AIRequest>()
        var calls: Int = 0
        override suspend fun complete(request: AIRequest): AiResult {
            calls++
            requests += request
            gate?.await()
            if (slowYields) repeat(1_000) { kotlinx.coroutines.yield() }
            return next
        }
    }

    /** Vrai cerveau, couche IA factice : valide le routing réel Phase E/F. */
    private fun realBrain(ai: FakeAI): NexusCortex =
        NexusBrain(ai = ai, dispatcher = StandardTestDispatcher())

    /** Cerveau factice : réponses programmées, délai simulé optionnel. */
    private class ScriptedBrain(
        private val responses: MutableList<NexusResponse>,
        private val slow: Boolean = false,
    ) : NexusCortex {
        val inputs = mutableListOf<String>()
        val contexts = mutableListOf<NexusContext>()

        override suspend fun process(input: String, context: NexusContext): NexusResponse {
            inputs += input
            contexts += context
            if (slow) repeat(10_000) { kotlinx.coroutines.yield() }
            return if (responses.isNotEmpty()) responses.removeAt(0)
            else NexusResponse("defaut", NexusIntent.CHAT, NexusState.IDLE)
        }

        override suspend fun executePending(response: NexusResponse): NexusResponse = response
    }

    // --- Main dispatcher (viewModelScope) ------------------------------------

    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // --- 1-2. Premier message + réponse assistant -----------------------------

    @Test
    fun `premier message utilisateur puis reponse assistant`() = runTest(testDispatcher) {
        val vm = ChatViewModel(realBrain(FakeAI(AiResult.success(AIReply("Bonjour ! Comment puis-je t'aider ?", "gemini")))))

        vm.send("Bonjour Nexus")
        advanceUntilIdle()

        val messages = vm.ui.value.messages
        assertEquals(3, messages.size) // message d'accueil + user + assistant
        assertEquals(NexusRole.USER, messages[1].role)
        assertEquals("Bonjour Nexus", messages[1].text)
        assertEquals(NexusRole.ASSISTANT, messages[2].role)
        assertEquals("Bonjour ! Comment puis-je t'aider ?", messages[2].text)
        assertTrue(messages[1].timestamp > 0)
    }

    // --- 3. Conversation multi-tours ------------------------------------------

    @Test
    fun `conversation de plusieurs tours dans l ordre sans perte`() = runTest(testDispatcher) {
        val ai = FakeAI()
        val vm = ChatViewModel(realBrain(ai))

        vm.send("Bonjour Nexus")
        advanceUntilIdle()
        ai.next = AiResult.success(AIReply("Un nombre complexe est a + bi.", "gemini"))
        vm.send("Explique-moi les nombres complexes.")
        advanceUntilIdle()
        ai.next = AiResult.success(AIReply("Exemple : 3 + 4i.", "gemini"))
        vm.send("Et donne-moi un exemple.")
        advanceUntilIdle()

        val messages = vm.ui.value.messages
        // Accueil + 3 paires user/assistant.
        assertEquals(7, messages.size)
        assertEquals(listOf("Bonjour Nexus", "Explique-moi les nombres complexes.", "Et donne-moi un exemple."),
            messages.filter { it.fromUser }.map { it.text })
        assertEquals(3, ai.calls)
    }

    // --- 4. Contexte transmis à l'IA --------------------------------------------

    @Test
    fun `l ia recoit l historique des tours precedents pour comprendre la suite`() = runTest(testDispatcher) {
        val ai = FakeAI()
        val vm = ChatViewModel(realBrain(ai))

        vm.send("Explique-moi les nombres complexes.")
        advanceUntilIdle()
        vm.send("Et donne-moi un exemple.")
        advanceUntilIdle()

        // Deuxième requête : l'historique contient le premier échange
        // (sans le message courant, transmis via userInput).
        val second = ai.requests[1]
        assertEquals("Et donne-moi un exemple.", second.userMessage)
        assertTrue(second.history.any { it.text == "Explique-moi les nombres complexes." })
        assertTrue(second.history.any { it.text == "reponse IA" })
        assertTrue(second.history.none { it.text == "Et donne-moi un exemple." }, "pas de doublon du message courant")
    }

    // --- 5. Historique sans duplication -----------------------------------------

    @Test
    fun `historique sans duplication de messages`() = runTest(testDispatcher) {
        val ai = FakeAI()
        val vm = ChatViewModel(realBrain(ai))

        vm.send("Bonjour Nexus")
        advanceUntilIdle()
        // Réponse distincte pour le second tour (le check d'unicité suppose
        // des réponses différentes ; un assistant peut répéter en réel).
        ai.next = AiResult.success(AIReply("seconde reponse", "gemini"))
        vm.send("Re-bonjour")
        advanceUntilIdle()

        val texts = vm.ui.value.messages.map { it.text }
        // Chaque texte n'apparaît qu'une fois (hors messages système variés).
        assertEquals(texts.size, texts.toSet().size, "messages dupliqués : $texts")
    }

    // --- 6-9. Erreurs IA typées ----------------------------------------------------

    @Test
    fun `erreur reseau affiche un message comprehensible`() = runTest(testDispatcher) {
        val vm = ChatViewModel(realBrain(FakeAI(AiResult.failure(AIError.NO_NETWORK, "gemini"))))
        vm.send("Bonjour")
        advanceUntilIdle()

        assertEquals(AIError.NO_NETWORK.userMessage, vm.ui.value.messages.last().text)
        assertEquals(NexusState.IDLE, vm.ui.value.nexusState)
        assertFalse(vm.ui.value.busy)
    }

    @Test
    fun `timeout affiche un message comprehensible`() = runTest(testDispatcher) {
        val vm = ChatViewModel(realBrain(FakeAI(AiResult.failure(AIError.TIMEOUT, "gemini"))))
        vm.send("Bonjour")
        advanceUntilIdle()
        assertEquals(AIError.TIMEOUT.userMessage, vm.ui.value.messages.last().text)
    }

    @Test
    fun `cle absente affiche un message d incitation configuree`() = runTest(testDispatcher) {
        val vm = ChatViewModel(realBrain(FakeAI(AiResult.failure(AIError.MISSING_KEY, "gemini"))))
        vm.send("Bonjour")
        advanceUntilIdle()
        assertEquals(AIError.MISSING_KEY.userMessage, vm.ui.value.messages.last().text)
    }

    @Test
    fun `reponse vide et JSON invalide restent lisibles`() = runTest(testDispatcher) {
        val vm1 = ChatViewModel(realBrain(FakeAI(AiResult.failure(AIError.EMPTY_RESPONSE, "gemini"))))
        vm1.send("Bonjour")
        advanceUntilIdle()
        assertEquals(AIError.EMPTY_RESPONSE.userMessage, vm1.ui.value.messages.last().text)

        val vm2 = ChatViewModel(realBrain(FakeAI(AiResult.failure(AIError.INVALID_RESPONSE, "gemini"))))
        vm2.send("Bonjour")
        advanceUntilIdle()
        assertEquals(AIError.INVALID_RESPONSE.userMessage, vm2.ui.value.messages.last().text)
    }

    // --- 10. Envoi pendant une requête ---------------------------------------------

    @Test
    fun `envoi pendant une requete refuse sans melanger les reponses`() = runTest(testDispatcher) {
        val ai = FakeAI(slowYields = true)
        val vm = ChatViewModel(realBrain(ai))

        vm.send("Premier message")
        assertTrue(vm.ui.value.busy)

        vm.send("Deuxieme message") // pendant THINKING : refusé
        advanceUntilIdle()

        assertEquals(1, ai.calls)
        val userTexts = vm.ui.value.messages.filter { it.fromUser }.map { it.text }
        assertEquals(listOf("Premier message"), userTexts)
    }

    // --- 11. Erreur → retour à un état stable -----------------------------------------

    @Test
    fun `apres une erreur l etat revient stable et reaccepte les envois`() = runTest(testDispatcher) {
        val ai = FakeAI(AiResult.failure(AIError.TIMEOUT, "gemini"))
        val vm = ChatViewModel(realBrain(ai))

        vm.send("Bonjour")
        advanceUntilIdle()
        assertFalse(vm.ui.value.busy)
        assertEquals(NexusState.IDLE, vm.ui.value.nexusState)

        ai.next = AiResult.success(AIReply("ca remarche", "gemini"))
        vm.send("On continue")
        advanceUntilIdle()
        assertEquals("ca remarche", vm.ui.value.messages.last().text)
        assertEquals(NexusState.IDLE, vm.ui.value.nexusState)
    }

    // --- Annulation ----------------------------------------------------------------

    @Test
    fun `annulation d une requete en cours ramene IDLE sans crash`() = runTest(testDispatcher) {
        // Portail jamais complété : la requête reste suspendue en cours.
        val ai = FakeAI(gate = kotlinx.coroutines.CompletableDeferred())
        val vm = ChatViewModel(realBrain(ai))

        vm.send("Long calcul")
        // Le job démarre puis se suspend sur le portail : requête en cours,
        // sans risque que le planificateur ne la termine lui-même.
        testDispatcher.scheduler.runCurrent()
        assertTrue(vm.ui.value.busy)

        vm.cancel()
        advanceUntilIdle()
        assertEquals(NexusState.IDLE, vm.ui.value.nexusState)
        assertFalse(vm.ui.value.busy)
        assertEquals("Requête annulée.", vm.ui.value.messages.last().text)
    }

    // --- 12. Conversation CHAT de bout en bout --------------------------------------

    @Test
    fun `conversation CHAT complete via le vrai IntentAnalyzer`() = runTest(testDispatcher) {
        val ai = FakeAI(AiResult.success(AIReply("question cachelee", "gemini")))
        val vm = ChatViewModel(realBrain(ai))

        vm.send("Qui a inventé le JavaScript ?")
        advanceUntilIdle()

        assertEquals(1, ai.calls)
        assertEquals("Qui a inventé le JavaScript ?", ai.requests.first().userMessage)
    }

    // --- 13. UNKNOWN → IA -------------------------------------------------------------

    @Test
    fun `entree inconnue est routee vers l IA`() = runTest(testDispatcher) {
        val ai = FakeAI(AiResult.success(AIReply("je peux t'expliquer", "gemini")))
        val vm = ChatViewModel(realBrain(ai))

        vm.send("blablabla")
        advanceUntilIdle()

        assertEquals(1, ai.calls)
        assertEquals("je peux t'expliquer", vm.ui.value.messages.last().text)
    }

    // --- 14. Action Android → ToolRegistry, JAMAIS Gemini -----------------------------

    @Test
    fun `action Android ne consulte jamais l IA`() = runTest(testDispatcher) {
        val ai = FakeAI()
        val vm = ChatViewModel(realBrain(ai))

        vm.send("Ouvre WhatsApp")
        advanceUntilIdle()
        vm.send("Appelle maman")
        advanceUntilIdle()

        assertEquals(0, ai.calls, "Gemini ne doit pas être appelé pour une action")
        // "Ouvre WhatsApp" : outil honnête sur son indisponibilité.
        val firstReply = vm.ui.value.messages[2].text
        assertTrue(firstReply.contains("pas encore", ignoreCase = true))
        // "Appelle maman" : barre de confirmation, rien n'est exécuté.
        val pending = vm.ui.value.pendingConfirmation
        assertNotNull(pending)
        assertEquals(NexusIntent.CALL, pending.action?.intent)
        assertNull(pending.error)
    }

    // --- États du cycle THINKING → IDLE (via cerveau scripté) ---------------------------

    @Test
    fun `cycle THINKING puis IDLE apres reponse`() = runTest(testDispatcher) {
        val brain = ScriptedBrain(
            mutableListOf(NexusResponse("voila", NexusIntent.CHAT, NexusState.SPEAKING)),
        )
        val vm = ChatViewModel(brain)

        vm.send("Question")
        advanceUntilIdle()

        assertTrue(vm.ui.value.busy.not())
        assertEquals(NexusState.IDLE, vm.ui.value.nexusState)
        assertEquals("voila", vm.ui.value.messages.last().text)
        assertEquals(1, brain.inputs.size)
        assertEquals("Question", brain.inputs.first())
    }

    @Test
    fun `pas de THINKING eternel - erreur interne ramene un etat non bloquant`() = runTest(testDispatcher) {
        val failingBrain = object : NexusCortex {
            override suspend fun process(input: String, context: NexusContext): NexusResponse =
                throw IllegalStateException("bug interne simulé")

            override suspend fun executePending(response: NexusResponse): NexusResponse = response
        }
        val vm = ChatViewModel(failingBrain)

        vm.send("Question")
        advanceUntilIdle()

        assertEquals(NexusState.ERROR, vm.ui.value.nexusState)
        assertFalse(vm.ui.value.busy)
        assertEquals("Une erreur interne est survenue. Réessaie.", vm.ui.value.messages.last().text)
        // Aucun détail technique dans la conversation.
        assertFalse(vm.ui.value.messages.any { it.text.contains("IllegalState") })
        assertNotNull(vm.ui.value.error) // détail conservé hors conversation
    }
}
