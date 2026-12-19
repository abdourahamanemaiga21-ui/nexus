package com.nexus.assistant.core.skill

import com.nexus.assistant.core.agent.Specialist
import com.nexus.assistant.core.agent.SpecialistRegistry
import com.nexus.assistant.core.agent.SpecialistSpec
import com.nexus.assistant.core.agent.ToolGrant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SkillSelectorTest {

    private val registry = SpecialistRegistry()

    private fun spec(vararg skills: String) = SpecialistSpec(
        specialist = Specialist.DEVELOPER,
        mission = "test",
        skills = skills.toList(),
        tools = ToolGrant.NONE,
        successCriteria = listOf("critere"),
    )

    @Test
    fun `selection - le socle du role passe en premier et respecte le plafond`() {
        val selector = SkillSelector(maxSkills = 2)
        val chosen = selector.forRole(registry.spec(Specialist.DEVELOPER), "écris une fonction")
        // DEVELOPER : kotlin-android, erreurs-silencieuses, analyse-avant-action
        assertEquals(listOf("kotlin-android", "erreurs-silencieuses"), chosen.map { it.id })
    }

    @Test
    fun `selection - un mot cle ajoute une competence hors socle`() {
        val selector = SkillSelector(maxSkills = 2)
        val chosen = selector.forRole(spec("planification"), "vérifie ce code")
        assertEquals(listOf("planification", "verification"), chosen.map { it.id })
    }

    @Test
    fun `selection - une competence deja dans le socle n est pas dupliquee`() {
        val selector = SkillSelector(maxSkills = 3)
        val chosen = selector.forRole(spec("verification"), "vérifie ce code")
        assertEquals(listOf("verification"), chosen.map { it.id })
    }

    @Test
    fun `selection - la competence du role declenchee passe devant`() {
        val chosen = SkillSelector(maxSkills = 2).forRole(
            registry.spec(Specialist.DEVELOPER),
            "ce module a plusieurs couches",
        )
        // « module » / « couche » declenchent android-architecture, qui passe
        // devant le socle generique sans en doubler la taille.
        assertEquals(listOf("android-architecture", "kotlin-android"), chosen.map { it.id })
    }

    @Test
    fun `selection - une competence hors socle prend la derniere place`() {
        val chosen = SkillSelector(maxSkills = 2).forRole(
            registry.spec(Specialist.DEVELOPER),
            "vérifie ce code avant de livrer",
        )
        // « vérifie » n'est pas dans le socle du développeur : il prend la
        // dernière place, sans dépasser le plafond.
        assertEquals(listOf("kotlin-android", "verification"), chosen.map { it.id })
    }

    @Test
    fun `selection - plafond zero ne selectionne rien`() {
        assertEquals(emptyList(), SkillSelector(maxSkills = 0).forRole(spec("tdd"), "test"))
    }

    @Test
    fun `selection - identifiant inconnu ignore sans planter`() {
        // Aucun mot cle dans la demande : seul le socle valide reste.
        val chosen = SkillSelector().forRole(spec("inexistante", "tdd"), "bonjour")
        assertEquals(listOf("tdd"), chosen.map { it.id })
    }

    @Test
    fun `selection - une sous chaine n ajoute aucune competence`() {
        val selector = SkillSelector(maxSkills = 2)
        val chosen = selector.forRole(spec("planification"), "c'est rapide")
        assertEquals(listOf("planification"), chosen.map { it.id })
    }

    @Test
    fun `selection - un mot entier ajoute la competence hors socle`() {
        val selector = SkillSelector(maxSkills = 2)
        val chosen = selector.forRole(spec("planification"), "quelle api utiliser ?")
        assertEquals(listOf("planification", "recherche-doc"), chosen.map { it.id })
    }

    @Test
    fun `selection - deterministe sur deux appels identiques`() {
        val selector = SkillSelector()
        val input = "vérifie et corrige ce code"
        val a = selector.forRole(registry.spec(Specialist.REVIEWER), input).map { it.id }
        val b = selector.forRole(registry.spec(Specialist.REVIEWER), input).map { it.id }
        assertEquals(a, b)
        assertTrue(a.isNotEmpty())
    }
}
