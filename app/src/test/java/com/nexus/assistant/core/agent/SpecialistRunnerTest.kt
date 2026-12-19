package com.nexus.assistant.core.agent

import com.nexus.assistant.ai.AIError
import com.nexus.assistant.ai.AIOrchestrator
import com.nexus.assistant.ai.AIRequest
import com.nexus.assistant.ai.AIReply
import com.nexus.assistant.ai.AiResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class SpecialistRunnerTest {

    private class FakeAI(var next: AiResult = AiResult.success(AIReply("ok", "gemini"))) : AIOrchestrator {
        val requests = mutableListOf<AIRequest>()
        override suspend fun complete(request: AIRequest): AiResult {
            requests += request
            return next
        }
    }

    private class ExplodingAI(private val error: Throwable) : AIOrchestrator {
        override suspend fun complete(request: AIRequest): AiResult = throw error
    }

    private fun runner(ai: AIOrchestrator) = SpecialistRunner(orchestrator = { ai })

    @Test
    fun `runner - succes - texte nettoye, competences et fournisseur enregistres`() = runTest {
        val ai = FakeAI(
            AiResult.success(
                AIReply(
                    text = "Correctif propose.\nLimites : compilation non executee",
                    provider = "groq",
                    usedFallback = true,
                ),
            ),
        )
        val outcome = runner(ai).run(
            role = Specialist.REVIEWER,
            input = "relis ce code",
            basePrompt = "BASE",
            fr = true,
        )

        assertEquals("Correctif propose.", outcome.text)
        assertEquals(listOf("compilation non executee"), outcome.limitations)
        assertEquals(Specialist.REVIEWER, outcome.role)
        assertFalse(outcome.incomplete)
        assertNull(outcome.error)
        assertEquals("groq", outcome.providerId)
        assertTrue(outcome.usedFallback)
        // Socle du relecteur : securite puis verification.
        assertEquals(listOf("securite", "verification"), outcome.skillIds)
        assertEquals(1, ai.requests.size)
        assertTrue(ai.requests.first().systemPrompt!!.contains("BASE"))
        assertTrue(ai.requests.first().systemPrompt!!.contains("MODE SPÉCIALISTE"))
        assertEquals("relis ce code", ai.requests.first().userMessage)
    }

    @Test
    fun `runner - un developpeur n a aucun outil et le prompt le dit`() = runTest {
        val ai = FakeAI()
        runner(ai).run(Specialist.DEVELOPER, "ecris une fonction", "BASE", fr = true)
        val prompt = ai.requests.first().systemPrompt!!
        assertTrue(prompt.contains("Outils autorisés : aucun"))
        assertTrue(prompt.contains("### "))
    }

    @Test
    fun `runner - erreur fournisseur remontee sans invention`() = runTest {
        val outcome = runner(FakeAI(AiResult.failure(AIError.QUOTA, "gemini")))
            .run(Specialist.DEBUGGER, "pourquoi ce crash", "BASE", fr = true)

        assertTrue(outcome.incomplete)
        assertEquals(AIError.QUOTA, outcome.error)
        assertEquals(AIError.QUOTA.userMessage, outcome.text)
        assertEquals("gemini", outcome.providerId)
        assertEquals(0, outcome.limitations.size)
    }

    @Test
    fun `runner - reponse vide traitee comme un echec honnete`() = runTest {
        val outcome = runner(FakeAI(AiResult.success(AIReply("   ", "gemini"))))
            .run(Specialist.TESTER, "ecris les tests", "BASE", fr = true)

        assertTrue(outcome.incomplete)
        assertEquals(AIError.EMPTY_RESPONSE, outcome.error)
        assertEquals("", outcome.text)
    }

    @Test
    fun `runner - exception technique convertie en erreur inconnue`() = runTest {
        val outcome = runner(ExplodingAI(IllegalStateException("boom")))
            .run(Specialist.PLANNER, "planifie", "BASE", fr = true)

        assertTrue(outcome.incomplete)
        assertEquals(AIError.UNKNOWN, outcome.error)
    }

    @Test
    fun `runner - l annulation n est jamais avalee`() {
        runBlocking {
            val runner = runner(ExplodingAI(CancellationException("stop")))
            try {
                runner.run(Specialist.RESEARCHER, "doc", "BASE", fr = true)
                fail("l'annulation aurait du remonter")
            } catch (expected: CancellationException) {
                assertNotNull(expected)
            }
        }
    }

    @Test
    fun `runner - la langue anglaise change le prompt, pas le contrat`() = runTest {
        val ai = FakeAI(AiResult.success(AIReply("Here is the fix.\nLimits: none", "openai")))
        val outcome = runner(ai).run(Specialist.DEVELOPER, "write a function", "BASE", fr = false)

        assertEquals("Here is the fix.", outcome.text)
        assertEquals(0, outcome.limitations.size)
        val prompt = ai.requests.first().systemPrompt!!
        assertTrue(prompt.contains("SPECIALIST MODE"))
        assertTrue(prompt.contains("Limits:"))
        assertTrue(prompt.contains("answer in English"))
    }

    @Test
    fun `runner - le prompt ne depasse pas le budget pour deux competences`() = runTest {
        val ai = FakeAI()
        runner(ai).run(Specialist.REVIEWER, "verifie ce code", "BASE", fr = true)
        val prompt = ai.requests.first().systemPrompt!!
        // Base courte + role + deux competences : large marge, mais bornee.
        assertTrue(prompt.length < 6_000, "prompt trop long : ${prompt.length}")
    }

    @Test
    fun `runner - attend le resultat du fournisseur sans timeout propre`() = runTest {
        // Le runner n'ajoute pas de timeout : c'est AIManager qui borne. On
        // verifie ici qu'il attend simplement le resultat fourni.
        val slow = object : AIOrchestrator {
            override suspend fun complete(request: AIRequest): AiResult {
                delay(1)
                return AiResult.success(AIReply("lent mais ok", "gemini"))
            }
        }
        val outcome = runner(slow).run(Specialist.PLANNER, "plan", "BASE", fr = true)
        assertEquals("lent mais ok", outcome.text)
        assertFalse(outcome.incomplete)
    }
}
