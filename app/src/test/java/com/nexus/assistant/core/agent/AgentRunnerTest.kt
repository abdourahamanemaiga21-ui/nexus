package com.nexus.assistant.core.agent

import com.nexus.assistant.core.ToolResult
import com.nexus.assistant.core.security.SecurityPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test


class AgentRunnerTest {

    private fun toolWith(log: MutableList<String>, message: String = "Fait.") = AgentRunner.AgentTool { arg ->
        log += arg
        ToolResult.Success(message)
    }

    @Test
    fun planRunsFullyWhenAllStepsAreSafe() = runBlocking {
        val log = mutableListOf<String>()
        val runner = AgentRunner(
            tools = mapOf(
                "open_app" to toolWith(log),
                "search" to toolWith(log),
            ),
            confirm = { true },
        )
        val report = runner.run(
            AgentPlan(
                goal = "test",
                steps = listOf(
                    AgentStep("open_app", "YouTube"),
                    AgentStep("search", "lofi"),
                ),
            ),
        ) {}
        assertEquals(2, report.outcomes.size)
        assertTrue(report.outcomes.all { it.ok })
        assertEquals(listOf("YouTube", "lofi"), log)
        assertTrue(report.summary(true).contains("2/2"))
    }

    @Test
    fun confirmedSensitiveStepRuns() = runBlocking {
        val log = mutableListOf<String>()
        val runner = AgentRunner(
            tools = mapOf("call" to toolWith(log)),
            confirm = { true },
        )
        val report = runner.run(AgentPlan("test", listOf(AgentStep("call", "+221770000000")))) {}
        assertTrue(report.outcomes.single().ok)
        assertEquals(listOf("+221770000000"), log)
    }

    @Test
    fun declinedSensitiveStepIsCancelled() = runBlocking {
        val log = mutableListOf<String>()
        val runner = AgentRunner(
            tools = mapOf("sms" to toolWith(log)),
            confirm = { false },
        )
        val report = runner.run(AgentPlan("test", listOf(AgentStep("sms", "+221 77 000 00 00")))) {}
        val outcome = report.outcomes.single()
        assertTrue(outcome.skipped)
        assertFalse(outcome.ok)
        assertTrue(log.isEmpty())
    }

    @Test
    fun forbiddenToolIsRefusedBeforeAsking() = runBlocking {
        var asked = false
        val runner = AgentRunner(tools = emptyMap(), confirm = { asked = true; true })
        val report = runner.run(AgentPlan("test", listOf(AgentStep("factory_reset")))) {}
        val outcome = report.outcomes.single()
        assertTrue(outcome.skipped)
        assertFalse(asked)
    }

    @Test
    fun unknownToolFailsCleanly() = runBlocking {
        val runner = AgentRunner(tools = emptyMap(), confirm = { true })
        val report = runner.run(AgentPlan("test", listOf(AgentStep("nope", "x")))) {}
        assertFalse(report.outcomes.single().ok)
        assertTrue(report.outcomes.single().message.contains("inconnu"))
    }

    @Test
    fun oneFailureDoesNotStopThePlan() = runBlocking {
        val log = mutableListOf<String>()
        val runner = AgentRunner(
            tools = mapOf(
                "search" to AgentRunner.AgentTool { ToolResult.Failure("Reseau indisponible.") },
                "open_app" to toolWith(log),
            ),
            confirm = { true },
        )
        val report = runner.run(
            AgentPlan(
                "test",
                listOf(AgentStep("search", "x"), AgentStep("open_app", "YouTube")),
            ),
        ) {}
        assertEquals(false, report.outcomes[0].ok)
        assertEquals(true, report.outcomes[1].ok)
        assertEquals(listOf("YouTube"), log)
    }

    @Test
    fun progressEmittedBeforeAndAfterEachStep() = runBlocking {
        val events = mutableListOf<String?>()
        val runner = AgentRunner(tools = mapOf("open_app" to toolWith(mutableListOf())), confirm = { true })
        runner.run(AgentPlan("test", listOf(AgentStep("open_app", "YouTube")))) { events += it?.message }
        assertEquals(2, events.size)
        // Avant exécution : message vide (non null), après : message outil.
        assertEquals("", events[0])
        assertEquals("Fait.", events[1])
    }

    @Test
    fun emptyPlanRunsNothing() = runBlocking {
        val parser = AgentPlanParser.parse("""{"goal":"g","steps":[],"reply":"Rien a faire."}""")
        assertEquals("g", parser?.goal)
        val runner = AgentRunner(tools = emptyMap(), confirm = { true })
        val report = runner.run(parser!!) {}
        assertTrue(report.outcomes.isEmpty())
    }

    @Test
    fun parserToleratesTextAroundJson() {
        val plan = AgentPlanParser.parse(
            "Voici mon plan :\n{\"goal\":\"youtube\",\"steps\":[{\"tool\":\"youtube\",\"arg\":\"lofi\"}],\"reply\":\"Voila.\"}\nBonne journee !",
        )
        assertEquals(1, plan?.steps?.size)
        assertEquals("youtube", plan?.steps?.first()?.tool)
    }

    @Test
    fun parserFailsCleanlyWithoutJson() {
        assertNull(AgentPlanParser.parse("Pas de JSON ici."))
    }

    @Test
    fun defaultPolicyRequiresConfirmationForTap() {
        assertEquals(SecurityPolicy.RiskLevel.CONFIRM, SecurityPolicy().classify("tap").level)
    }
}
