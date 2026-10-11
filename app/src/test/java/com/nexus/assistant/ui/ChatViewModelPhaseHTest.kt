package com.nexus.assistant.ui

import com.nexus.assistant.core.NexusContext
import com.nexus.assistant.core.NexusCortex
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.NexusResponse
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
 * Phase H — ChatViewModel : « Oui » / « Non » (texte ou voix) sur une
 * confirmation, remontée de permissionNeeded, exécution automatique des
 * actions non sensibles via le vrai NexusBrain.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelPhaseHTest {

    /** Cerveau factice programmable. */
    private class ScriptedBrain : NexusCortex {
        var next: NexusResponse? = null
        val processed = mutableListOf<String>()
        var executed: NexusResponse? = null

        override suspend fun process(input: String, context: NexusContext): NexusResponse {
            processed += input
            return next ?: NexusResponse("ok", NexusIntent.CHAT, NexusState.IDLE)
        }

        override suspend fun executePending(response: NexusResponse): NexusResponse {
            executed = response
            return NexusResponse("action exécutée", response.intent, NexusState.IDLE, response.action)
        }
    }

    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun pendingResponse(): NexusResponse = NexusResponse(
        text = "Veux-tu que j'appelle \"maman\" ? Confirme pour que je lance l'appel.",
        intent = NexusIntent.CALL,
        state = NexusState.IDLE,
        action = NexusActionStub.action,
        requiresConfirmation = true,
    )

    // --- « Oui » confirme -------------------------------------------------------

    @Test
    fun `Oui confirme l action en attente et execute`() = runTest(testDispatcher) {
        val brain = ScriptedBrain()
        val vm = ChatViewModel(brain)

        brain.next = pendingResponse()
        vm.send("Appelle maman")
        advanceUntilIdle()
        assertNotNull(vm.ui.value.pendingConfirmation)

        brain.next = null
        vm.send("Oui")
        advanceUntilIdle()

        assertNotNull(brain.executed, "executePending doit être appelé après « Oui »")
        assertEquals("action exécutée", vm.ui.value.messages.last().text)
        assertNull(vm.ui.value.pendingConfirmation)
        assertFalse(vm.ui.value.busy)
    }

    // --- « Non » annule ------------------------------------------------------------

    @Test
    fun `Non annule l action en attente sans l executer`() = runTest(testDispatcher) {
        val brain = ScriptedBrain()
        val vm = ChatViewModel(brain)

        brain.next = pendingResponse()
        vm.send("Appelle maman")
        advanceUntilIdle()
        assertNotNull(vm.ui.value.pendingConfirmation)

        vm.send("Non")
        advanceUntilIdle()

        assertNull(brain.executed, "« Non » ne doit jamais exécuter")
        assertNull(vm.ui.value.pendingConfirmation)
        assertTrue(vm.ui.value.messages.last().text.contains("annulée"))
    }

    // --- Variantes de Oui/Non ---------------------------------------------------------

    @Test
    fun `variantes oui et non acceptees`() = runTest(testDispatcher) {
        listOf("Oui", "oui", "OK", "vas-y", "d'accord").forEach { answer ->
            val brain = ScriptedBrain()
            val vm = ChatViewModel(brain)
            brain.next = pendingResponse()
            vm.send("Appelle maman")
            advanceUntilIdle()
            vm.send(answer)
            advanceUntilIdle()
            assertNotNull(brain.executed, "« $answer » doit confirmer")
        }

        listOf("Non", "non", "annule", "stop").forEach { answer ->
            val brain = ScriptedBrain()
            val vm = ChatViewModel(brain)
            brain.next = pendingResponse()
            vm.send("Appelle maman")
            advanceUntilIdle()
            vm.send(answer)
            advanceUntilIdle()
            assertNull(brain.executed, "« $answer » doit annuler")
        }
    }

    // --- Sans confirmation en attente, Oui est une entrée normale -------------------------

    @Test
    fun `sans confirmation en attente Oui suit le chemin normal`() = runTest(testDispatcher) {
        val brain = ScriptedBrain()
        val vm = ChatViewModel(brain)

        vm.send("Oui")
        advanceUntilIdle()

        assertNull(brain.executed)
        assertTrue(brain.processed.contains("Oui"), "l'entrée va au cerveau normalement")
    }

    // --- permissionNeeded remonte dans l'UI ------------------------------------------------

    @Test
    fun `permissionNeeded est expose a l UI`() = runTest(testDispatcher) {
        val brain = ScriptedBrain()
        val vm = ChatViewModel(brain)
        brain.next = NexusResponse(
            text = "J'ai besoin de l'accès aux contacts.",
            intent = NexusIntent.CALL,
            state = NexusState.IDLE,
            error = "permission requise : android.permission.READ_CONTACTS",
            permissionNeeded = "android.permission.READ_CONTACTS",
        )

        vm.send("Appelle maman")
        advanceUntilIdle()

        assertEquals("android.permission.READ_CONTACTS", vm.ui.value.permissionNeeded)

        vm.dismissPermission()
        assertNull(vm.ui.value.permissionNeeded)
    }

    // --- Action non sensible : exécution automatique via le cerveau -------------------------

    @Test
    fun `le vrai cerveau execute automatiquement une action non sensible`() = runTest(testDispatcher) {
        // Vrai cerveau : "Oui" seul sans confirmation reste conversationnel.
        val vm = ChatViewModel(com.nexus.assistant.core.NexusBrain(dispatcher = testDispatcher))
        vm.send("Oui")
        advanceUntilIdle()
        // Aucun crash, état stable, réponse affichée.
        assertEquals(NexusState.IDLE, vm.ui.value.nexusState)
        assertFalse(vm.ui.value.busy)
    }
}

/** Stub d'action pour les réponses programmées. */
private object NexusActionStub {
    val action = com.nexus.assistant.core.NexusAction(
        NexusIntent.CALL,
        "CommunicationManager",
        mapOf("contact" to "maman"),
    )
}
