package com.nexus.assistant.core.skill

import com.nexus.assistant.core.agent.SpecialistRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Catalogue de compétences : ce qui doit être vrai pour TOUTES les entrées,
 * pas seulement pour une. Un test générique attrape une compétence ajoutée
 * plus tard sans budget ni critère.
 *
 * Convention du projet : noms de tests ASCII.
 */
class SkillCatalogTest {

    @Test
    fun `catalogue - dix competences uniques et completes`() {
        val all = SkillCatalog.all
        assertEquals(10, all.size)
        assertEquals(all.size, all.map { it.id }.toSet().size, "identifiants dupliques")
        all.forEach { skill ->
            assertTrue(skill.id.isNotBlank())
            assertTrue(skill.titleFr.isNotBlank() && skill.titleEn.isNotBlank())
            assertTrue(skill.summaryFr.isNotBlank() && skill.summaryEn.isNotBlank())
            assertTrue(skill.successCriteria.isNotEmpty(), "sans critere : ${skill.id}")
            assertTrue(skill.sourceEcc.isNotBlank(), "sans attribution : ${skill.id}")
            assertEquals("MIT", skill.licence)
        }
    }

    @Test
    fun `catalogue - chaque competence tient dans le budget de prompt`() {
        SkillCatalog.all.forEach { skill ->
            assertTrue(
                skill.instructions.length <= NexusSkill.MAX_INSTRUCTIONS,
                "${skill.id} depasse ${NexusSkill.MAX_INSTRUCTIONS} caracteres " +
                    "(${skill.instructions.length})",
            )
            assertTrue(skill.instructions.length > 80, "${skill.id} est trop vague")
        }
    }

    @Test
    fun `catalogue - acces par identifiant`() {
        assertNotNull(SkillCatalog.byId("verification"))
        assertEquals("securite", SkillCatalog.byId("securite")?.id)
        assertNull(SkillCatalog.byId("inexistante"))
    }

    @Test
    fun `catalogue - mots cles declenchent la bonne competence`() {
        assertEquals(
            listOf("verification"),
            SkillCatalog.triggeredBy("vérifie ce code avant de livrer").map { it.id },
        )
        // « fuite » et « clé » declenchent la securite en premier (ordre du catalogue).
        val security = SkillCatalog.triggeredBy("il y a une fuite de clé API ?").map { it.id }
        assertEquals("securite", security.first())
        assertTrue(security.contains("securite"))
        // Insensible a la casse.
        assertTrue(SkillCatalog.triggeredBy("TDD sur cette fonction").any { it.id == "tdd" })
    }

    @Test
    fun `catalogue - chaque competence est rattachee a au moins un role`() {
        val referenced = SpecialistRegistry().all().flatMap { it.skills }.toSet()
        val orphans = SkillCatalog.all.map { it.id }.filterNot { it in referenced }
        assertEquals(emptyList(), orphans, "competences sans role : $orphans")
    }

    @Test
    fun `catalogue - sous chaine ne declenche aucune competence`() {
        // 0.1.6 : « api » se déclenchait dans « rapide » et « capitale »,
        // « doc » dans « document », « plan » dans « planning ».
        assertFalse(
            SkillCatalog.triggeredBy("c'est rapide").any { it.id == "recherche-doc" },
            "« rapide » ne doit pas déclencher la recherche-doc",
        )
        assertFalse(
            SkillCatalog.triggeredBy("une capitale paisible").any { it.id == "recherche-doc" },
            "« capitale » ne doit pas déclencher la recherche-doc",
        )
        assertFalse(
            SkillCatalog.triggeredBy("je lis ce document").any { it.id == "recherche-doc" },
            "« document » ne doit pas déclencher la recherche-doc",
        )
        assertFalse(
            SkillCatalog.triggeredBy("un planning de trois jours").any { it.id == "planification" },
            "« planning » ne doit pas déclencher la planification",
        )
        assertFalse(
            SkillCatalog.triggeredBy("la peinture est rouge et verte").any { it.id == "tdd" },
            "« rouge » / « vert » ne doivent pas déclencher le TDD",
        )
    }

    @Test
    fun `catalogue - mot entier declenche quand meme`() {
        assertTrue(
            SkillCatalog.triggeredBy("quelle api utiliser pour cet écran ?")
                .any { it.id == "recherche-doc" },
        )
        assertTrue(
            SkillCatalog.triggeredBy("fais un test unitaire de cette classe")
                .any { it.id == "tdd" },
            "l'expression multi-mots « test unitaire » doit fonctionner",
        )
        assertFalse(
            SkillCatalog.triggeredBy("un colis arrive demain").isNotEmpty(),
            "le catalogue ne contient aucune compétence « colis »",
        )
    }

    @Test
    fun `catalogue - une demande sans mot cle ne declenche rien`() {
        assertEquals(emptyList(), SkillCatalog.triggeredBy("bonjour, ça va ?"))
        assertEquals(emptyList(), SkillCatalog.triggeredBy("   "))
    }
}
