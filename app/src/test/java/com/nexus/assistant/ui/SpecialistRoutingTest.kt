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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Intégration réelle : une commande de code/revue part-elle bien par le
 * spécialiste (prompt de rôle + compétences + traçabilité affichée), et le
 * réglage désactivé conserve-t-il exactement l'ancien prompt ?
 *
 * Le ViewModel démarre un ticker : on pilote l'horloge virtuelle pas à pas,
 * comme dans [NexusViewModelQueueTest].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SpecialistRoutingTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class RecordingAI(
        private val reply: String = "Réponse de test.",
    ) : AIOrchestrator {
        val requests = mutableListOf<AIRequest>()
        override suspend fun complete(request: AIRequest): AiResult {
            requests += request
            return AiResult.success(AIReply(reply, "gemini"))
        }
    }

    /** IA scriptée : une réponse par appel, dans l'ordre des étapes. */
    private class ScriptedAI(vararg replies: String) : AIOrchestrator {
        private val queue = ArrayDeque(replies.toList())
        val requests = mutableListOf<AIRequest>()
        override suspend fun complete(request: AIRequest): AiResult {
            requests += request
            return AiResult.success(AIReply(queue.removeFirstOrNull() ?: "fin", "gemini"))
        }
    }

    private fun viewModel(
        ai: AIOrchestrator,
        specialistsEnabled: Boolean = true,
    ): NexusViewModel {
        val store = NexusStore(InMemoryKeyValueStore())
        store.updateSettings(store.snapshot.settings.copy(specialistsEnabled = specialistsEnabled))
        return NexusViewModel(ai = ai, store = store, aiConfigured = { true })
    }

    private fun step(times: Int = 4) = repeat(times) { dispatcher.scheduler.runCurrent() }

    @Test
    fun `revue de code - prompt du specialiste et tracabilite affichee`() {
        val ai = RecordingAI("Rien à signaler.\nLimites : compilation non executee")
        val vm = viewModel(ai)

        vm.send("revois ce code : fun a() = 1")
        step()

        assertEquals(1, ai.requests.size, "un seul appel IA pour une revue")
        val prompt = ai.requests.first().systemPrompt.orEmpty()
        assertTrue(prompt.contains("MODE SPÉCIALISTE — Revue et sécurité"))
        assertTrue(prompt.contains("### Revue de sécurité"))
        assertTrue(prompt.contains("Outils autorisés : read_screen (lecture seule)"))

        val shown = vm.ui.value.messages.last().text
        assertTrue(shown.startsWith("Rien à signaler."), "reponse en premier : $shown")
        assertTrue(shown.contains("🤖 Revue et sécurité"), "trace du role attendue : $shown")
        // Le nettoyage typographique de Nexus enleve l'espace avant « : ».
        assertTrue(shown.contains("Limites") && shown.contains("compilation non executee"), "limites affichees : $shown")
        assertEquals(1, Regex("Limites").findAll(shown).count(), "pas de doublon de limites : $shown")
    }

    @Test
    fun `revue de code - specialistes desactives, ancien prompt conserve`() {
        val ai = RecordingAI()
        val vm = viewModel(ai, specialistsEnabled = false)

        vm.send("revois ce code : fun a() = 1")
        step()

        assertEquals(1, ai.requests.size)
        val prompt = ai.requests.first().systemPrompt.orEmpty()
        assertFalse(prompt.contains("MODE SPÉCIALISTE"))
        assertTrue(prompt.contains("Relis le code fourni"), "prompt de tache precedent attendu")
        assertFalse(vm.ui.value.messages.last().text.contains("🤖"))
    }

    @Test
    fun `securite - la revue passe par le relecteur avec la competence securite`() {
        val ai = RecordingAI("Deux points.\nLimites : aucune")
        val vm = viewModel(ai)

        vm.send("revue de sécurité : fun login(p: String) = p")
        step()

        val prompt = ai.requests.first().systemPrompt.orEmpty()
        assertTrue(prompt.contains("MODE SPÉCIALISTE — Revue et sécurité"))
        assertTrue(prompt.contains("### Revue de sécurité"))
        assertTrue(prompt.contains("### Vérification"))
    }

    @Test
    fun `selection explicite - agent revue depuis le chat`() {
        val ai = RecordingAI("RAS.")
        val vm = viewModel(ai)

        vm.send("agent revue : fun a() = 1")
        step()

        assertEquals(1, ai.requests.size)
        val request = ai.requests.first()
        assertEquals("fun a() = 1", request.userMessage, "le prefixe ne part pas au modele")
        assertTrue(request.systemPrompt.orEmpty().contains("MODE SPÉCIALISTE — Revue et sécurité"))
    }

    @Test
    fun `mission - trois etapes coordonnees quand le pipeline est actif`() {
        val ai = ScriptedAI("1. isoler\n2. corriger", "Voici le correctif complet.", "Rien de bloquant.")
        val store = NexusStore(InMemoryKeyValueStore())
        store.updateSettings(
            store.snapshot.settings.copy(specialistsEnabled = true, specialistPipeline = true),
        )
        val vm = NexusViewModel(ai = ai, store = store, aiConfigured = { true })

        vm.send("mission : corrige le crash de login")
        step(8)

        assertEquals(3, ai.requests.size, "plan, réponse, vérification")
        // Le plan est réellement transmis à l'étape suivante.
        assertTrue(ai.requests[1].userMessage.contains("2. corriger"))
        assertTrue(ai.requests[2].userMessage.contains("Voici le correctif complet."))
        val texts = vm.ui.value.messages.map { it.text }
        assertTrue(texts.any { it.contains("3 étapes") }, "bandeau de mission attendu : $texts")
        assertTrue(texts.any { it.contains("Voici le correctif complet.") })
        assertTrue(texts.any { it.contains("Rien de bloquant.") })
    }

    @Test
    fun `mission - pipeline desactive, aucune mission lancee`() {
        val ai = ScriptedAI("plan", "reponse", "revue")
        val vm = viewModel(ai) // specialistes actifs, pipeline desactive par defaut

        vm.send("mission : corrige le crash de login")
        step(4)

        // La phrase part en conversation normale : aucun appel de mission.
        assertEquals(1, ai.requests.size)
        assertFalse(vm.ui.value.messages.any { it.text.contains("3 étapes") })
    }

    @Test
    fun `traduction - sans specialiste, chemin inchange`() {
        val ai = RecordingAI()
        val vm = viewModel(ai)

        vm.send("traduis bonjour en anglais")
        step()

        assertEquals(1, ai.requests.size)
        val prompt = ai.requests.first().systemPrompt.orEmpty()
        assertFalse(prompt.contains("MODE SPÉCIALISTE"), "la traduction garde son prompt")
        assertTrue(prompt.contains("Traduis le texte fourni"))
    }
}
