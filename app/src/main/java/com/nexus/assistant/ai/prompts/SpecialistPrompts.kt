package com.nexus.assistant.ai.prompts

import com.nexus.assistant.core.agent.Specialist
import com.nexus.assistant.core.agent.SpecialistSpec
import com.nexus.assistant.core.skill.NexusSkill

/**
 * Prompt d'un tour spécialiste : rôle + compétences sélectionnées + critères de
 * réussite + outils autorisés, avec des budgets durs.
 *
 * Ce bloc ne remplace PAS le prompt système : `NexusPrompts.buildSystemPrompt`
 * (langue, ton, prénom, mémoire, heure, écran, style parlé) reste ajouté par
 * l'appelant, une seule fois. Ici on n'ajoute que ce qui est propre au rôle,
 * pour éviter de doubler les règles existantes.
 *
 * Les consignes de compétence sont en français (documentation interne) ; en
 * mode anglais, une ligne explicite demande de les appliquer tout en répondant
 * en anglais — la langue de réponse vient du prompt système.
 */
object SpecialistPrompts {

    /** Budget d'une compétence dans le prompt. */
    const val MAX_SKILL_CHARS = NexusSkill.MAX_INSTRUCTIONS

    /** Budget total des compétences (deux compétences tiennent). */
    const val MAX_TOTAL_SKILL_CHARS = 1_800

    fun build(
        role: Specialist,
        spec: SpecialistSpec,
        skills: List<NexusSkill>,
        fr: Boolean,
    ): String {
        val label = role.label(fr)
        val header = if (fr) "MODE SPÉCIALISTE — $label" else "SPECIALIST MODE — $label"
        val skillsBlock = renderSkills(skills, fr)
        val criteria = spec.successCriteria.joinToString("\n") { "- $it" }
        val tools = toolsLine(spec, fr)
        val internal = if (fr) "" else {
            "The internal skill instructions below are written in French: apply them, but answer in English."
        }
        val limitsLine = if (fr) {
            "Termine OBLIGATOIREMENT par une ligne « Limites : … » qui dit ce que tu n'as pas pu " +
                "vérifier ou faire (écris « Limites : aucune » seulement si c'est vrai)."
        } else {
            "ALWAYS end with a line “Limits: …” stating what you could not verify or do " +
                "(write “Limits: none” only if that is true)."
        }
        val honesty = if (fr) {
            "Ne prétends jamais avoir exécuté, compilé, testé ou envoyé quoi que ce soit : sur ce " +
                "téléphone, tu produis du texte et rien d'autre. Pas de LaTeX, formules en symboles Unicode."
        } else {
            "Never claim to have run, compiled, tested or sent anything: on this phone you produce " +
                "text only. No LaTeX, use Unicode symbols for formulas."
        }
        val density = if (fr) {
            "Sois dense : 250 mots maximum hors blocs de code. Pas de préambule, pas de conclusion qui répète la question."
        } else {
            "Be dense: at most 250 words outside code blocks. No preamble, no conclusion repeating the question."
        }

        return listOf(
            header,
            spec.mission,
            internal,
            skillsBlock,
            if (fr) "Critères de réussite (le rapport final doit les couvrir) :\n$criteria"
            else "Success criteria (the final report must cover them):\n$criteria",
            tools,
            honesty,
            limitsLine,
            density,
        )
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
    }

    /** Compétences rendues dans l'ordre, sous budget total. */
    private fun renderSkills(skills: List<NexusSkill>, fr: Boolean): String {
        val blocks = mutableListOf<String>()
        var used = 0
        for (skill in skills) {
            val block = "### ${skill.title(fr)}\n${clip(skill.instructions, MAX_SKILL_CHARS)}"
            if (used + block.length > MAX_TOTAL_SKILL_CHARS) break
            blocks += block
            used += block.length
        }
        if (blocks.isEmpty()) return ""
        val intro = if (fr) "Compétences à appliquer :" else "Skills to apply:"
        return intro + "\n\n" + blocks.joinToString("\n\n")
    }

    /** Outils : la liste blanche est dite au modèle, et rien d'autre n'existe. */
    private fun toolsLine(spec: SpecialistSpec, fr: Boolean): String {
        val names = spec.tools.names()
        return when {
            names.isEmpty() && fr ->
                "Outils autorisés : aucun. Tu ne déclenches aucune action Android ; tu réponds en texte."
            names.isEmpty() ->
                "Allowed tools: none. You trigger no Android action; you answer in text."
            fr ->
                "Outils autorisés : ${names.joinToString(", ")} (lecture seule). Tout autre outil est " +
                    "indisponible pour ce rôle : ne le demande pas."
            else ->
                "Allowed tools: ${names.joinToString(", ")} (read-only). Every other tool is " +
                    "unavailable for this role: do not request it."
        }
    }

    /** Coupe à [max] caractères sans trancher au milieu d'un mot. */
    internal fun clip(text: String, max: Int): String {
        if (text.length <= max) return text
        val window = text.take(max - 1)
        val atSpace = window.lastIndexOf(' ')
        val body = if (atSpace > max / 2) window.substring(0, atSpace) else window
        return body.trimEnd() + "…"
    }
}
