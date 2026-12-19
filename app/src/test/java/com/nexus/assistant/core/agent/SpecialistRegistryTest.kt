package com.nexus.assistant.core.agent

import com.nexus.assistant.core.skill.SkillCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SpecialistRegistryTest {

    private val registry = SpecialistRegistry()

    @Test
    fun `registre - les six roles ont une fiche complete`() {
        val specs = registry.all()
        assertEquals(Specialist.entries.size, specs.size)
        assertEquals(6, specs.size)
        specs.forEach { spec ->
            assertTrue(spec.mission.length > 40, "mission trop courte : ${spec.specialist.id}")
            assertTrue(spec.successCriteria.isNotEmpty(), "sans critere : ${spec.specialist.id}")
            assertTrue(spec.skills.isNotEmpty(), "sans competence : ${spec.specialist.id}")
        }
    }

    @Test
    fun `registre - chaque competence referencee existe dans le catalogue`() {
        registry.all().forEach { spec ->
            spec.skills.forEach { id ->
                assertNotNull(SkillCatalog.byId(id), "${spec.specialist.id} reference $id, absent du catalogue")
            }
        }
    }

    @Test
    fun `registre - aucun role ne recoit d outil d action`() {
        // Regle de securite : lecture seule au plus. Aucun envoi, appel,
        // installation, reglage ou suppression ne doit apparaitre ici.
        registry.all().forEach { spec ->
            val tools = spec.tools.names()
            assertTrue(
                tools.isEmpty() || tools == listOf("read_screen"),
                "${spec.specialist.id} recoit des droits inattendus : $tools",
            )
        }
    }

    @Test
    fun `registre - repartition des droits attendue`() {
        assertEquals(emptyList(), registry.spec(Specialist.DEVELOPER).tools.names())
        assertEquals(emptyList(), registry.spec(Specialist.PLANNER).tools.names())
        assertEquals(emptyList(), registry.spec(Specialist.TESTER).tools.names())
        assertEquals(listOf("read_screen"), registry.spec(Specialist.DEBUGGER).tools.names())
        assertEquals(listOf("read_screen"), registry.spec(Specialist.REVIEWER).tools.names())
        assertEquals(listOf("read_screen"), registry.spec(Specialist.RESEARCHER).tools.names())
    }

    @Test
    fun `registre - identifiants stables et relecture par id`() {
        assertEquals(
            listOf("developer", "debugger", "planner", "tester", "reviewer", "researcher"),
            Specialist.entries.map { it.id },
        )
        assertEquals(Specialist.REVIEWER, Specialist.fromId("reviewer"))
        assertEquals(Specialist.TESTER, Specialist.fromId("  TESTER "))
        assertEquals(null, Specialist.fromId("inconnu"))
    }
}
