package com.nexus.assistant.core.agent

import com.nexus.assistant.core.tools.AiTaskKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpecialistRouterTest {

    @Test
    fun `routage - code vers developpement`() {
        assertEquals(Specialist.DEVELOPER, SpecialistRouter.roleFor(AiTaskKind.WRITE_CODE))
        assertEquals(Specialist.DEVELOPER, SpecialistRouter.roleFor(AiTaskKind.EXPLAIN_CODE))
        assertEquals(Specialist.DEVELOPER, SpecialistRouter.roleFor(AiTaskKind.CONVERT_ALGORITHM))
    }

    @Test
    fun `routage - erreurs vers debogage`() {
        assertEquals(Specialist.DEBUGGER, SpecialistRouter.roleFor(AiTaskKind.EXPLAIN_ERROR))
        assertEquals(Specialist.DEBUGGER, SpecialistRouter.roleFor(AiTaskKind.EXPLAIN_COMMAND))
    }

    @Test
    fun `routage - revue et securite vers le relecteur`() {
        assertEquals(Specialist.REVIEWER, SpecialistRouter.roleFor(AiTaskKind.REVIEW_CODE))
        assertEquals(Specialist.REVIEWER, SpecialistRouter.roleFor(AiTaskKind.SECURITY_REVIEW))
    }

    @Test
    fun `routage - documentation vers la recherche`() {
        assertEquals(Specialist.RESEARCHER, SpecialistRouter.roleFor(AiTaskKind.SUMMARIZE))
        assertEquals(Specialist.RESEARCHER, SpecialistRouter.roleFor(AiTaskKind.DEFINE))
    }

    @Test
    fun `routage - les taches hors specialite gardent leur chemin`() {
        listOf(
            AiTaskKind.TRANSLATE,
            AiTaskKind.LIVE_TRANSLATE,
            AiTaskKind.PRICE_COMPARE,
            AiTaskKind.SCAN_DOCUMENT,
            AiTaskKind.RECOGNIZE_OBJECT,
        ).forEach { kind ->
            assertNull(SpecialistRouter.roleFor(kind), "$kind ne doit pas passer par un specialiste")
        }
    }

    @Test
    fun `routage - toutes les valeurs de AiTaskKind sont traitees`() {
        // Un nouveau AiTaskKind doit etre classe explicitement : le when du
        // routeur est exhaustif, ce test echoue si une valeur arrive sans role
        // ni exclusion assumee.
        val unclassified = AiTaskKind.entries.filter { kind ->
            SpecialistRouter.roleFor(kind) == null && kind !in NOT_SPECIALIST
        }
        assertEquals(emptyList(), unclassified)
    }

    @Test
    fun `mission - declencheur explicite uniquement`() {
        assertEquals("corrige ce bug", SpecialistRouter.missionGoal("mission : corrige ce bug"))
        assertEquals("refais le test", SpecialistRouter.missionGoal("/mission: refais le test"))
        assertEquals("plan complet", SpecialistRouter.missionGoal("MISSION - plan complet"))
        assertEquals("ecris le module", SpecialistRouter.missionGoal("mission code : ecris le module"))
    }

    @Test
    fun `mission - une phrase ordinaire ne declenche pas le pipeline`() {
        assertNull(SpecialistRouter.missionGoal("la mission est simple"))
        assertNull(SpecialistRouter.missionGoal("mission"))
        assertNull(SpecialistRouter.missionGoal("mission :"))
        assertNull(SpecialistRouter.missionGoal("mission : ab"))
        assertNull(SpecialistRouter.missionGoal("bonjour"))
    }

    @Test
    fun `selection explicite - alias de role et texte transmis`() {
        val dev = SpecialistRouter.explicitRequest("agent dev : écris une fonction")
        assertEquals(Specialist.DEVELOPER, dev?.role)
        assertEquals("écris une fonction", dev?.text)

        assertEquals(Specialist.REVIEWER, SpecialistRouter.explicitRequest("agent revue : relis ça")?.role)
        assertEquals(Specialist.REVIEWER, SpecialistRouter.explicitRequest("agent sécurité : audite ce code")?.role)
        assertEquals(Specialist.DEBUGGER, SpecialistRouter.explicitRequest("/agent debug: why crash")?.role)
        assertEquals(Specialist.PLANNER, SpecialistRouter.explicitRequest("AGENT PLAN : découpe ça")?.role)
        assertEquals(Specialist.TESTER, SpecialistRouter.explicitRequest("agent test : écris les tests")?.role)
        assertEquals(Specialist.RESEARCHER, SpecialistRouter.explicitRequest("agent doc : explique l API")?.role)
    }

    @Test
    fun `selection explicite - refuse le flou et le hors sujet`() {
        assertNull(SpecialistRouter.explicitRequest("agent"))
        assertNull(SpecialistRouter.explicitRequest("agent inconnu : fais un truc"))
        assertNull(SpecialistRouter.explicitRequest("agent dev :"))
        assertNull(SpecialistRouter.explicitRequest("agent dev : ab"))
        assertNull(SpecialistRouter.explicitRequest("je suis un agent dev : bonjour"))
        assertNull(SpecialistRouter.explicitRequest("revois ce code : fun a() = 1"))
    }

    private companion object {
        /** Tâches volontairement hors spécialistes (chemin actuel conservé). */
        val NOT_SPECIALIST = setOf(
            AiTaskKind.TRANSLATE,
            AiTaskKind.LIVE_TRANSLATE,
            AiTaskKind.PRICE_COMPARE,
            AiTaskKind.SCAN_DOCUMENT,
            AiTaskKind.RECOGNIZE_OBJECT,
        )
    }
}
