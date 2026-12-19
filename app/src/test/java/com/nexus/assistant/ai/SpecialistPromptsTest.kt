package com.nexus.assistant.ai

import com.nexus.assistant.ai.prompts.SpecialistPrompts
import com.nexus.assistant.core.agent.Specialist
import com.nexus.assistant.core.agent.SpecialistRegistry
import com.nexus.assistant.core.skill.NexusSkill
import com.nexus.assistant.core.skill.SkillCatalog
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpecialistPromptsTest {

    private val registry = SpecialistRegistry()

    private fun skill(
        id: String,
        titleFr: String = "Compétence $id",
        instructions: String = "Consigne courte et utile.",
    ) = NexusSkill(
        id = id,
        titleFr = titleFr,
        titleEn = titleFr,
        summaryFr = "resume",
        summaryEn = "summary",
        instructions = instructions,
        successCriteria = listOf("critere"),
        sourceEcc = "test",
    )

    @Test
    fun `prompt francais - role, competences, criteres, outils et limites`() {
        val spec = registry.spec(Specialist.REVIEWER)
        val skills = spec.skills.mapNotNull { SkillCatalog.byId(it) }
        val prompt = SpecialistPrompts.build(Specialist.REVIEWER, spec, skills, fr = true)

        assertTrue(prompt.contains("MODE SPÉCIALISTE — Revue et sécurité"))
        assertTrue(prompt.contains(spec.mission.take(30)))
        assertTrue(prompt.contains("### Revue de sécurité"))
        assertTrue(prompt.contains("Critères de réussite"))
        assertTrue(prompt.contains("Outils autorisés : read_screen (lecture seule)"))
        assertTrue(prompt.contains("Limites :"))
        assertTrue(prompt.contains("Ne prétends jamais avoir exécuté"))
    }

    @Test
    fun `prompt anglais - consignes appliquees, reponse en anglais`() {
        val spec = registry.spec(Specialist.DEVELOPER)
        val skills = spec.skills.mapNotNull { SkillCatalog.byId(it) }
        val prompt = SpecialistPrompts.build(Specialist.DEVELOPER, spec, skills, fr = false)

        assertTrue(prompt.contains("SPECIALIST MODE — Development"))
        assertTrue(prompt.contains("apply them, but answer in English"))
        assertTrue(prompt.contains("Limits:"))
        assertFalse(prompt.contains("Critères de réussite"))
    }

    @Test
    fun `prompt - un developpeur n a aucun outil et cela est dit`() {
        val spec = registry.spec(Specialist.DEVELOPER)
        val prompt = SpecialistPrompts.build(Specialist.DEVELOPER, spec, emptyList(), fr = true)
        assertTrue(prompt.contains("Outils autorisés : aucun"))
        assertFalse(prompt.contains("read_screen"))
    }

    @Test
    fun `prompt - une competence trop longue est coupee proprement`() {
        val long = "A".repeat(500) + " " + "B".repeat(900) + " FIN"
        val prompt = SpecialistPrompts.build(
            Specialist.REVIEWER,
            registry.spec(Specialist.REVIEWER).copy(skills = listOf("longue")),
            listOf(skill("longue", instructions = long)),
            fr = true,
        )
        assertTrue(prompt.contains("…"))
        assertFalse(prompt.contains("FIN"))
    }

    @Test
    fun `prompt - budget total respecte avec plusieurs competences`() {
        val big = "X".repeat(NexusSkill.MAX_INSTRUCTIONS - 10)
        val skills = listOf(
            skill("une", titleFr = "Première", instructions = big),
            skill("deux", titleFr = "Deuxième", instructions = big),
            skill("trois", titleFr = "Troisième", instructions = big),
        )
        val prompt = SpecialistPrompts.build(
            Specialist.PLANNER,
            registry.spec(Specialist.PLANNER).copy(skills = skills.map { it.id }),
            skills,
            fr = true,
        )
        assertTrue(prompt.contains("Première"))
        assertFalse(prompt.contains("Troisième"), "le budget total doit couper les competences en trop")
        assertTrue(prompt.length < 4_000, "prompt trop long : ${prompt.length}")
    }

    @Test
    fun `prompt - aucun secret ni cle ne fuite`() {
        val spec = registry.spec(Specialist.REVIEWER)
        val skills = spec.skills.mapNotNull { SkillCatalog.byId(it) }
        val prompt = SpecialistPrompts.build(Specialist.REVIEWER, spec, skills, fr = true)

        assertFalse(Regex("AIza[0-9A-Za-z_\\-]{10,}").containsMatchIn(prompt))
        assertFalse(Regex("sk-[A-Za-z0-9]{10,}").containsMatchIn(prompt))
        assertFalse(prompt.contains("Bearer "))
    }

    @Test
    fun `clip - coupe a un mot et signale la troncature`() {
        assertTrue(SpecialistPrompts.clip("court", 100) == "court")
        val clipped = SpecialistPrompts.clip("mot ".repeat(100), 50)
        assertTrue(clipped.endsWith("…"))
        assertTrue(clipped.length <= 50)
        assertFalse(clipped.contains("  "))
    }
}
