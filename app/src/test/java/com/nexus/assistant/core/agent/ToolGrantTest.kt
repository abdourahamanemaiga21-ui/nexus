package com.nexus.assistant.core.agent

import com.nexus.assistant.ai.AIOrchestrator
import com.nexus.assistant.ai.AIReply
import com.nexus.assistant.ai.AIRequest
import com.nexus.assistant.ai.AiResult
import com.nexus.assistant.core.ToolResult
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ToolGrantTest {

    private fun tools(): Map<String, AgentRunner.AgentTool> = mapOf(
        "read_screen" to AgentRunner.AgentTool { ToolResult.Success("ok") },
        "call" to AgentRunner.AgentTool { ToolResult.Success("ok") },
        "sms" to AgentRunner.AgentTool { ToolResult.Success("ok") },
    )

    @Test
    fun `grant - refus par defaut d un outil non liste`() {
        val grant = ToolGrant.READ_ONLY
        assertTrue(grant.allows("read_screen"))
        assertFalse(grant.allows("call"))
        assertFalse(grant.allows("sms"))
        assertFalse(grant.allows("outil_invente"))
    }

    @Test
    fun `grant - casse et espaces ignores`() {
        val grant = ToolGrant.of("Read_Screen")
        assertTrue(grant.allows(" read_screen "))
        assertTrue(grant.allows("READ_SCREEN"))
    }

    @Test
    fun `grant - filtrage de la table d outils`() {
        val filtered = ToolGrant.READ_ONLY.filter(tools())
        assertEquals(listOf("read_screen"), filtered.keys.toList())
        assertFalse(filtered.containsKey("call"))
    }

    @Test
    fun `grant - aucun droit ne laisse aucune table`() {
        val filtered = ToolGrant.NONE.filter(tools())
        assertTrue(filtered.isEmpty())
        assertTrue(ToolGrant.NONE.isEmpty)
    }

    @Test
    fun `grant - noms tries pour le diagnostic`() {
        assertEquals(listOf("call", "read_screen"), ToolGrant.of("read_screen", "call").names())
        assertEquals("ToolGrant([call])", ToolGrant.of("call").toString())
    }

    // --- Gardes 0.1.7 : l'état décrit doit rester vrai ---------------------------
    // Constat : ToolGrant.filter() n'est appelé nulle part en production. Ces
    // tests font échouer la suite si la situation change SANS filtre.

    @Test
    fun `garde - aucun role ne porte un outil autre que read_screen`() {
        SpecialistRegistry().all().forEach { spec ->
            val extra = spec.tools.names().filter { it != "read_screen" }
            assertTrue(
                extra.isEmpty(),
                "${spec.specialist} déclare un outil inattendu : $extra",
            )
        }
    }

    @Test
    fun `garde - AIRequest ne porte aucun champ outil`() {
        val names = AIRequest::class.java.declaredFields.map { it.name }
        assertTrue(
            names.none { it.contains("tool", ignoreCase = true) },
            "AIRequest contient un champ outil, or aucun filtre n'est appliqué : $names",
        )
    }

    @Test
    fun `garde - le runner construit un AIRequest sans outil`() = runTest {
        val seen = mutableListOf<AIRequest>()
        val ai = object : AIOrchestrator {
            override suspend fun complete(request: AIRequest): AiResult {
                seen += request
                return AiResult.success(AIReply("ok", "gemini"))
            }
        }
        SpecialistRunner(orchestrator = { ai })
            .run(Specialist.REVIEWER, "relis ce code", "BASE", fr = true)

        assertEquals(1, seen.size, "exactement un appel IA")
        val names = seen.first().javaClass.declaredFields.map { it.name }
        assertTrue(
            names.none { it.contains("tool", ignoreCase = true) },
            "requête porte un champ outil sans filtre : $names",
        )
    }

    @Test
    fun `garde - aucun role ne recoit outil si filter ne s applique nulle part`() {
        // Contrat de secours : même si un jour une table d'outils existait,
        // appliquer le grant du rôle la viderait de tout ce qui n'est pas lu.
        SpecialistRegistry().all().forEach { spec ->
            val filtered = spec.tools.filter(tools())
            assertTrue(
                filtered.keys.all { spec.tools.allows(it) },
                "${spec.specialist} laisserait passer un outil non accordé : ${filtered.keys}",
            )
        }
    }
}
