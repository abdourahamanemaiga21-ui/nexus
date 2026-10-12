package com.nexus.assistant.ui

import com.nexus.assistant.ai.AIOrchestrator
import com.nexus.assistant.ai.AIRequest
import com.nexus.assistant.ai.AIReply
import com.nexus.assistant.ai.AiResult
import com.nexus.assistant.core.local.InMemoryKeyValueStore
import com.nexus.assistant.core.local.NexusStore
import com.nexus.assistant.ui.modern.NexusViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Barre de saisie « à tout moment » : un message écrit pendant que Nexus
 * travaille n'est jamais perdu. Il s'affiche immédiatement dans le fil et
 * part dès que le tour en cours est terminé (file locale).
 *
 * Le ViewModel démarre une boucle de ticker : on pilote donc l'horloge
 * virtuelle pas à pas ([StandardTestDispatcher.scheduler] + runCurrent)
 * plutôt qu'avec runTest, qui attendrait une file de tâches sans fin.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NexusViewModelQueueTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** IA factice : le premier appel reste bloqué sur une porte. */
    private class GatedAI : AIOrchestrator {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val seen = mutableListOf<String>()

        override suspend fun complete(request: AIRequest): AiResult {
            calls++
            seen += request.userMessage
            if (calls == 1) gate.await()
            return AiResult.success(AIReply("reponse $calls", "gemini"))
        }
    }

    private fun viewModel(ai: AIOrchestrator): NexusViewModel = NexusViewModel(
        ai = ai,
        store = NexusStore(InMemoryKeyValueStore()),
        aiConfigured = { true },
    )

    private fun step() = dispatcher.scheduler.runCurrent()

    @Test
    fun `un message ecrit pendant que Nexus travaille est mis en file puis traite`() {
        val ai = GatedAI()
        val vm = viewModel(ai)

        vm.send("Explique la photosynthese")
        step()
        assertEquals(1, ai.calls, "le premier tour doit partir tout de suite")
        assertTrue(vm.ui.value.busy)

        // Deuxième message pendant que Nexus réfléchit : affiché, pas perdu.
        vm.send("Et la respiration cellulaire ?")
        assertEquals(2, vm.ui.value.messages.count { it.fromUser })
        assertEquals(1, vm.queuedCount)
        assertEquals(1, ai.calls, "rien ne doit partir avant la fin du tour en cours")

        ai.gate.complete(Unit)
        step() // fin du tour 1 → drainage de la file
        step() // tour 2 (l'IA répond immédiatement cette fois)

        assertEquals(2, ai.calls)
        assertEquals(0, vm.queuedCount)
        assertTrue(ai.seen.containsAll(listOf("Explique la photosynthese", "Et la respiration cellulaire ?")))
        assertFalse(vm.ui.value.busy)
    }

    @Test
    fun `stop vide la file et remet Nexus au repos`() {
        val ai = GatedAI()
        val vm = viewModel(ai)

        vm.send("Explique la photosynthese")
        step()
        vm.send("Et la respiration cellulaire ?")
        assertEquals(1, vm.queuedCount)

        vm.stopAll()
        assertEquals(0, vm.queuedCount)
        assertFalse(vm.ui.value.busy)

        ai.gate.complete(Unit)
        step()
        assertEquals(1, ai.calls, "STOP = arrêt franc : le message en file ne part pas")
    }
}
