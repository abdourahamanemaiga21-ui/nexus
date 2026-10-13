package com.nexus.assistant.ui

import com.nexus.assistant.ai.AIOrchestrator
import com.nexus.assistant.ai.AIRequest
import com.nexus.assistant.ai.AIReply
import com.nexus.assistant.ai.AiResult
import com.nexus.assistant.core.local.InMemoryKeyValueStore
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Phase 11 — l'IA cloud peut demander de vraies actions Android. Ce test
 * verrouille les trois règles : le marqueur ne s'affiche jamais, une action
 * sensible ne part pas sans confirmation, et rien n'est simulé quand le
 * téléphone ne peut pas exécuter (aucune exécution Android ici).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AiActionsTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** IA factice : renvoie le texte programmé, avec ses marqueurs. */
    private class FakeAi(private val reply: String) : AIOrchestrator {
        override suspend fun complete(request: AIRequest): AiResult =
            AiResult.success(AIReply(reply, "gemini"))
    }

    private fun viewModel(reply: String): NexusViewModel = NexusViewModel(
        ai = FakeAi(reply),
        store = NexusStore(InMemoryKeyValueStore()),
        aiConfigured = { true },
    )

    private fun step() = dispatcher.scheduler.runCurrent()

    @Test
    fun `le marqueur d action n apparait jamais dans la conversation`() {
        val vm = viewModel("J'ouvre WhatsApp.\n[ACTION:open_app|WhatsApp]")
        vm.send("Peux-tu préparer ça pour moi ?")
        step()

        val texts = vm.ui.value.messages.filter { !it.fromUser }.map { it.text }
        assertTrue(texts.contains("J'ouvre WhatsApp."), "le texte de l'IA est affiché tel quel : $texts")
        assertTrue(vm.ui.value.messages.none { it.text.contains("ACTION") })
    }

    @Test
    fun `une action impossible est annoncee au lieu d etre simulee`() {
        val vm = viewModel("[ACTION:search|recette thieboudienne]")
        vm.send("Trouve-moi quelque chose")
        step()

        val texts = vm.ui.value.messages.filter { !it.fromUser }.map { it.text }
        assertTrue(
            texts.any { it.contains("pas disponible") },
            "sans exécution Android, Nexus doit le dire : $texts",
        )
    }

    @Test
    fun `une action sensible demande confirmation avant toute execution`() {
        val vm = viewModel("Je prépare l'appel.\n[ACTION:call|+22177000000]")
        vm.send("Occupe-toi de ça")
        step()

        val pending = vm.ui.value.pendingConfirmation
        assertNotNull(pending, "un appel doit passer par une confirmation visible")
        assertTrue(pending.contains("+22177000000"))

        // Refus : la demande disparaît sans exécution.
        vm.confirmPending(false)
        step()
        assertNull(vm.ui.value.pendingConfirmation)
    }

    @Test
    fun `un rappel sans moment exploitable n invente pas d heure`() {
        val vm = viewModel("[ACTION:reminder|boire de l'eau|bientôt]")
        vm.send("Prépare ça")
        step()

        assertTrue(vm.ui.value.reminders.isEmpty(), "aucun rappel ne doit être inventé")
        assertTrue(vm.ui.value.messages.any { it.text.contains("incomplet") })
    }

    @Test
    fun `une note demandee par l ia est vraiment enregistree`() {
        val vm = viewModel("[ACTION:note|courses|riz, huile]")
        vm.send("Prends une note")
        step()

        val note = vm.ui.value.notes.single()
        assertEquals("courses", note.title)
        assertEquals("riz, huile", note.body)
    }
}
