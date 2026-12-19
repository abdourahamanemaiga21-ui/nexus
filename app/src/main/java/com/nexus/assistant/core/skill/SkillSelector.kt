package com.nexus.assistant.core.skill

import com.nexus.assistant.core.Words
import com.nexus.assistant.core.agent.SpecialistSpec

/**
 * Sélection déterministe des compétences d'un spécialiste.
 *
 * Règles (volontairement simples et vérifiables) :
 *  1. les compétences déclarées par la fiche du rôle, dans leur ordre — elles
 *     forment le socle et ne dépendent pas des mots de l'utilisateur ;
 *  2. les compétences du rôle dont un mot-clé apparaît dans la demande passent
 *     devant les autres (tri stable : l'ordre de la fiche reste l'arbitre) ;
 *  3. s'il reste une place (ou si le socle est déjà plein), UNE compétence
 *     hors socle déclenchée par la demande est ajoutée — ou prend la dernière
 *     place du socle. La demande précise prime, le prompt ne grossit pas ;
 *  4. plafond global [maxSkills] : un prompt ne grossit pas avec la demande.
 *
 * Aucune sélection aléatoire, aucun score flottant : deux appels identiques
 * choisissent les mêmes compétences, ce qui rend le comportement testable.
 */
class SkillSelector(
    private val catalog: List<NexusSkill> = SkillCatalog.all,
    private val maxSkills: Int = DEFAULT_MAX_SKILLS,
) {

    /** Compétences à appliquer pour [spec] sur la demande [input]. */
    fun forRole(spec: SpecialistSpec, input: String): List<NexusSkill> {
        if (maxSkills <= 0) return emptyList()
        val byId = catalog.associateBy { it.id }
        val base = spec.skills.mapNotNull { byId[it] }
        val baseIds = base.map { it.id }.toSet()

        // Tri stable : une competence declenchee passe devant, les autres
        // gardent l'ordre de la fiche du role.
        val selected = base
            .sortedByDescending { skill -> if (matches(skill, input)) 1 else 0 }
            .take(maxSkills)

        val outside = catalog.firstOrNull { it.id !in baseIds && matches(it, input) }
            ?: return selected
        return if (selected.size < maxSkills) {
            selected + outside
        } else {
            selected.take(maxSkills - 1) + outside
        }
    }

    /**
     * Mot entier (frontières Unicode, casse et accents ignorés) : « api » ne
     * se déclenche plus dans « rapide » ni dans « capitale ». Voir [Words].
     */
    private fun matches(skill: NexusSkill, input: String): Boolean =
        input.isNotBlank() && Words.containsAny(input, skill.keywords)

    companion object {
        /** Deux compétences suffisent : une de socle, une déclenchée. */
        const val DEFAULT_MAX_SKILLS = 2
    }
}
