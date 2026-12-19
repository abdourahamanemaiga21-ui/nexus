package com.nexus.assistant.core.agent

import com.nexus.assistant.ai.AIError
import com.nexus.assistant.ai.AIOrchestrator
import com.nexus.assistant.ai.AIRequest
import com.nexus.assistant.ai.AIReply
import com.nexus.assistant.ai.AiResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpecialistPipelineTest {

    private class QueuedAI(results: List<AiResult>, private val delayMillis: Long = 0) : AIOrchestrator {
        private val queue = ArrayDeque(results)
        val requests = mutableListOf<AIRequest>()

        override suspend fun complete(request: AIRequest): AiResult {
            requests += request
            if (delayMillis > 0) delay(delayMillis)
            return queue.removeFirstOrNull() ?: AiResult.failure(AIError.UNKNOWN, "fake")
        }
    }

    private fun ok(text: String) = AiResult.success(AIReply(text, "gemini"))

    private fun pipeline(ai: AIOrchestrator, deadline: Long = 90_000, stages: Int = 3) =
        SpecialistPipeline(
            runner = SpecialistRunner(orchestrator = { ai }),
            deadlineMillis = deadline,
            maxStages = stages,
        )

    @Test
    fun `pipeline - trois etapes coordination et contexte transmis`() = runTest {
        val ai = QueuedAI(
            listOf(
                ok("1. analyser\n2. corriger\nLimites : aucune"),
                ok("Voici le correctif complet.\nLimites : compilation non executee"),
                ok("Rien de bloquant.\nLimites : test non execute"),
            ),
        )
        val result = pipeline(ai).mission("corrige le crash", fr = true, basePrompt = "BASE")

        assertEquals(
            listOf(Specialist.PLANNER, Specialist.DEVELOPER, Specialist.REVIEWER),
            result.stages.map { it.role },
        )
        assertEquals("Voici le correctif complet.", result.finalText)
        assertEquals("Rien de bloquant.", result.verification)
        assertFalse(result.incomplete)
        assertFalse(result.aborted)
        assertEquals(null, result.error)

        // Le plan reel est transmis a l'etape suivante : c'est la coordination.
        assertEquals(3, ai.requests.size)
        assertTrue(ai.requests[1].userMessage.contains("2. corriger"))
        // La reponse reelle est transmise au relecteur.
        assertTrue(ai.requests[2].userMessage.contains("Voici le correctif complet."))
        // Chaque etape garde le prompt systeme de base (langue, memoire, ecran).
        assertTrue(ai.requests[1].systemPrompt!!.contains("BASE"))
        assertTrue(ai.requests[1].systemPrompt!!.contains("MODE SPÉCIALISTE — Développement"))
    }

    @Test
    fun `pipeline - un plan en echec arrete la suite et le dit`() = runTest {
        val ai = QueuedAI(listOf(AiResult.failure(AIError.NO_NETWORK, "gemini")))
        val result = pipeline(ai).mission("objectif", fr = true, basePrompt = "BASE")

        assertEquals(1, result.stages.size)
        assertEquals(1, ai.requests.size)
        assertEquals("", result.finalText)
        assertTrue(result.incomplete)
        assertFalse(result.aborted)
        assertEquals(AIError.NO_NETWORK, result.error)
    }

    @Test
    fun `pipeline - budget depasse - rapport partiel, pas d attente infinie`() = runTest {
        val ai = QueuedAI(listOf(ok("plan"), ok("reponse")), delayMillis = 200)
        val result = pipeline(ai, deadline = 50).mission("objectif", fr = true, basePrompt = "BASE")

        assertTrue(result.aborted)
        assertTrue(result.incomplete)
        assertEquals(AIError.TIMEOUT, result.error)
        assertTrue(result.stages.isEmpty(), "aucune etape n'a eu le temps d'aboutir")
    }

    @Test
    fun `pipeline - relecteur en echec - reponse conservee, manque signale`() = runTest {
        val ai = QueuedAI(
            listOf(
                ok("plan\nLimites : aucune"),
                ok("reponse finale\nLimites : aucune"),
                AiResult.failure(AIError.TIMEOUT, "gemini"),
            ),
        )
        val result = pipeline(ai).mission("objectif", fr = true, basePrompt = "BASE")

        assertEquals(3, result.stages.size)
        assertEquals("reponse finale", result.finalText)
        assertEquals("", result.verification)
        assertTrue(result.incomplete)
        assertEquals(AIError.TIMEOUT, result.error)
    }

    @Test
    fun `pipeline - deux etapes seulement quand le budget l exige`() = runTest {
        val ai = QueuedAI(listOf(ok("plan"), ok("reponse")))
        val result = pipeline(ai, stages = 2).mission("objectif", fr = true, basePrompt = "BASE")

        assertEquals(2, result.stages.size)
        assertEquals("", result.verification)
        assertFalse(result.incomplete)
    }

    @Test
    fun `pipeline - bandeau honnete selon l etat`() = runTest {
        val full = pipeline(
            QueuedAI(listOf(ok("plan"), ok("reponse"), ok("revue"))),
        ).mission("objectif", fr = true, basePrompt = "BASE")
        assertTrue(full.header(true).contains("3 étapes"))

        val partial = pipeline(QueuedAI(listOf(AiResult.failure(AIError.HTTP, "gemini"))))
            .mission("objectif", fr = true, basePrompt = "BASE")
        assertTrue(partial.header(true).contains("partielle"))

        val timedOut = pipeline(
            QueuedAI(listOf(ok("plan")), delayMillis = 300),
            deadline = 50,
        ).mission("objectif", fr = true, basePrompt = "BASE")
        assertTrue(timedOut.header(true).contains("interrompue"))
    }
}
