package com.nexus.assistant.core.agent

import com.nexus.assistant.ai.AIError
import com.nexus.assistant.ai.AIReply
import com.nexus.assistant.ai.AiResult
import com.nexus.assistant.core.skill.SkillCatalog

/**
 * Résultat d'un tour de spécialiste : ce qui est affiché, ce qui a été
 * appliqué, et ce qui n'a PAS pu être fait.
 *
 * [limitations] n'est pas décoratif : c'est la ligne « Limites : … » que le
 * prompt exige et que [SpecialistReply] relit. Un spécialiste qui n'a pas pu
 * vérifier quelque chose doit le dire, au lieu de laisser croire que tout a
 * été contrôlé.
 */
data class SpecialistOutcome(
    val role: Specialist,
    /** Texte affichable, déjà débarrassé de la ligne « Limites : ». */
    val text: String,
    /** Identifiants des compétences réellement appliquées. */
    val skillIds: List<String> = emptyList(),
    val limitations: List<String> = emptyList(),
    /** true si rien d'exploitable n'a été produit (panne, réponse vide). */
    val incomplete: Boolean = false,
    val providerId: String = "",
    val usedFallback: Boolean = false,
    val error: AIError? = null,
) {

    /** Ligne de traçabilité ajoutée à l'écran (jamais lue à voix haute). */
    fun report(fr: Boolean): String {
        val titles = skillIds.map { id -> SkillCatalog.byId(id)?.title(fr) ?: id }
        val head = "🤖 " + role.label(fr)
        val skills = if (titles.isEmpty()) "" else {
            (if (fr) " · compétences : " else " · skills: ") + titles.joinToString(", ")
        }
        val limits = if (limitations.isEmpty()) "" else {
            "\n" + (if (fr) "Limites : " else "Limits: ") +
                limitations.joinToString(" ; ").take(MAX_LIMITS_CHARS)
        }
        val status = if (incomplete) {
            "\n" + (if (fr) "Statut : tâche incomplète." else "Status: incomplete task.")
        } else {
            ""
        }
        return head + skills + limits + status
    }

    /**
     * Vue `AiResult` pour la santé IA existante (même pastille, mêmes
     * diagnostics) : un échec de spécialiste n'est pas un succès déguisé.
     */
    fun toAiResult(): AiResult = error?.let { AiResult.failure(it, providerId.ifBlank { "nexus" }) }
        ?: AiResult.success(
            AIReply(
                text = text,
                provider = providerId.ifBlank { "nexus" },
                usedFallback = usedFallback,
            ),
        )

    companion object {
        /** Plafond de la ligne de limites : trois lignes d'écran, pas plus. */
        const val MAX_LIMITS_CHARS = 240
    }
}

/**
 * Relecture de la réponse d'un spécialiste : sépare le texte affichable de la
 * ligne « Limites : … » exigée par le prompt.
 *
 * Le format est tolérant (français ou anglais, puce éventuelle) mais ne
 * fabrique jamais de limite : sans ligne explicite, [Parsed.limitations] est
 * vide et l'appelant ne prétend rien.
 */
object SpecialistReply {

    private val LIMITS_LINE = Regex(
        """(?im)^[ \t>*\-•]*(?:limites?|limits?|non[ \t]+v[ée]rifi[ée]s?)[ \t]*:[ \t*]*(.+)$""",
    )

    data class Parsed(val text: String, val limitations: List<String>)

    fun parse(raw: String): Parsed {
        val matches = LIMITS_LINE.findAll(raw).toList()
        if (matches.isEmpty()) return Parsed(raw.trim(), emptyList())

        val last = matches.last()
        val limitations = last.groupValues[1]
            .split(';', '·', '|')
            .map { it.trim().trim('-', '*', '•', '.') }
            .filter { it.isNotEmpty() && !it.equals("aucune", true) && !it.equals("none", true) }
            .map { it.take(SpecialistOutcome.MAX_LIMITS_CHARS) }

        val cleaned = raw.removeRange(last.range)
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        return Parsed(cleaned, limitations)
    }
}
