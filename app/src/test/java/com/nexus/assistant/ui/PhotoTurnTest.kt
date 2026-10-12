package com.nexus.assistant.ui

import com.nexus.assistant.ai.AIOrchestrator
import com.nexus.assistant.ai.AIRequest
import com.nexus.assistant.ai.AIReply
import com.nexus.assistant.ai.AiResult
import com.nexus.assistant.core.local.InMemoryKeyValueStore
import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.core.local.NexusStore
import com.nexus.assistant.ui.modern.NexusViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Envoi de photos depuis le chat (Phase 8) : une image part par le même chemin
 * que la vision déjà en place, elle est visible dans le fil, et elle n'est
 * jamais confondue avec une commande locale.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PhotoTurnTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** IA factice : retient la dernière requête reçue et répond. */
    private class CapturingAI : AIOrchestrator {
        val requests = mutableListOf<AIRequest>()
        override suspend fun complete(request: AIRequest): AiResult {
            requests += request
            return AiResult.success(AIReply("Je vois une pomme rouge.", "gemini"))
        }
    }

    private fun viewModel(ai: AIOrchestrator): NexusViewModel = NexusViewModel(
        ai = ai,
        store = NexusStore(InMemoryKeyValueStore()),
        aiConfigured = { true },
    )

    private fun step() = dispatcher.scheduler.runCurrent()

    @Test
    fun `une photo seule est envoyee avec une question et reste visible dans le fil`() {
        val ai = CapturingAI()
        val vm = viewModel(ai)

        vm.send("", imageBase64 = "QUJD")
        step()

        val userLine = vm.ui.value.messages.last { it.fromUser }
        assertEquals("QUJD", userLine.imageDataBase64, "l'image doit rester attachée au message")
        assertEquals("Que vois-tu ?", userLine.text, "une photo seule pose la question à Nexus")
        assertEquals(1, ai.requests.size)
    }

    @Test
    fun `la question par defaut suit la langue de l application`() {
        val ai = CapturingAI()
        val vm = viewModel(ai)
        vm.setLocale(Locale.EN)

        vm.send("", imageBase64 = "QUJD")
        step()

        assertEquals("What do you see?", vm.ui.value.messages.last { it.fromUser }.text)
    }

    @Test
    fun `la requete ia transporte bien l image en jpeg`() {
        val ai = CapturingAI()
        val vm = viewModel(ai)

        vm.send("", imageBase64 = "QUJD")
        step()

        val request = ai.requests.single()
        assertEquals("QUJD", request.imageBase64)
        assertEquals("image/jpeg", request.imageMime)
        assertEquals("Que vois-tu ?", request.userMessage)
    }

    @Test
    fun `une photo accompagnee de texte garde le texte de l utilisateur`() {
        val ai = CapturingAI()
        val vm = viewModel(ai)

        vm.send("C'est quoi ce fruit ?", imageBase64 = "QUJD")
        step()

        val userLine = vm.ui.value.messages.last { it.fromUser }
        assertEquals("C'est quoi ce fruit ?", userLine.text)
        assertNotNull(userLine.imageDataBase64)
    }

    @Test
    fun `une photo n est jamais prise pour une commande locale`() {
        val ai = CapturingAI()
        val vm = viewModel(ai)

        // « minuteur 5 minutes » serait exécuté en local sans image : avec une
        // image, Nexus doit d'abord regarder la photo (vision), pas lancer un
        // minuteur sur un texte sans rapport avec ce qu'il voit.
        vm.send("minuteur 5 minutes", imageBase64 = "QUJD")
        step()

        assertEquals(1, ai.requests.size, "l'appel vision doit partir")
        assertTrue(vm.timers.value.isEmpty(), "aucun minuteur ne doit être lancé sur une photo")
    }
}
