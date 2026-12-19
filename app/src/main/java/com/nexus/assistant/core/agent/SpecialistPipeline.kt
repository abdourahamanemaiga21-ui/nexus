package com.nexus.assistant.core.agent

import com.nexus.assistant.ai.AIError
import com.nexus.assistant.ai.AIRequest
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coordination de plusieurs spécialistes sur UNE mission.
 *
 * Trois étapes au maximum, dans cet ordre :
 *  1. [Specialist.PLANNER] — découpe l'objectif en étapes vérifiables ;
 *  2. [Specialist.DEVELOPER] — produit la réponse à partir du plan ;
 *  3. [Specialist.REVIEWER] — relit la réponse (sécurité, exactitude) et dit
 *     ce qui reste à vérifier.
 *
 * Garde-fous :
 *  - budget total [deadlineMillis] : au-delà, la mission s'arrête et rend les
 *    étapes déjà obtenues ([Result.aborted] = true) — jamais une attente
 *    infinie ni une réponse inventée ;
 *  - une étape en échec arrête la suite, mais le rapport dit où et pourquoi ;
 *  - les textes transmis d'une étape à l'autre sont bornés
 *    ([MAX_CONTEXT_CHARS]) : un plan ou une réponse géante ne fait pas
 *    exploser la requête suivante ;
 *  - l'annulation de l'appelant n'est jamais avalée.
 *
 * Le pipeline n'exécute AUCUNE action Android : il ne fait que produire du
 * texte. Les gestes restent dans [AgentRunner], derrière confirmation.
 */
class SpecialistPipeline(
    private val runner: SpecialistRunner,
    private val deadlineMillis: Long = DEFAULT_DEADLINE_MILLIS,
    private val maxStages: Int = MAX_STAGES,
) {

    data class Result(
        val goal: String,
        val stages: List<SpecialistOutcome>,
        /** Réponse finale (étape DEVELOPER, sinon dernière étape disponible). */
        val finalText: String,
        /** Relecture de l'étape REVIEWER, vide si elle n'a pas eu lieu. */
        val verification: String,
        val incomplete: Boolean,
        /** true si le budget total a été dépassé. */
        val aborted: Boolean,
        val error: AIError? = null,
    ) {
        /** Bandeau de mission, court et factuel. */
        fun header(fr: Boolean): String {
            val steps = stages.size
            return when {
                aborted -> if (fr) {
                    "🤖 Mission interrompue après $steps étape(s) : délai dépassé. Voici ce qui a été obtenu."
                } else {
                    "🤖 Mission stopped after $steps step(s): time budget exceeded. Here is what was produced."
                }
                steps == 0 -> if (fr) {
                    "🤖 Mission : aucune étape n'a pu être exécutée."
                } else {
                    "🤖 Mission: no step could be run."
                }
                incomplete -> if (fr) {
                    "🤖 Mission partielle : $steps étape(s) sur ${SpecialistPipeline.MAX_STAGES}. Les manques sont dits ci-dessous."
                } else {
                    "🤖 Partial mission: $steps of ${SpecialistPipeline.MAX_STAGES} steps. Gaps are stated below."
                }
                else -> if (fr) {
                    "🤖 Mission — $steps étapes : plan, réponse, vérification."
                } else {
                    "🤖 Mission — $steps steps: plan, answer, review."
                }
            }
        }
    }

    suspend fun mission(
        goal: String,
        fr: Boolean = true,
        basePrompt: String = "",
        history: List<AIRequest.Turn> = emptyList(),
    ): Result {
        val stages = mutableListOf<SpecialistOutcome>()

        val finished = withTimeoutOrNull(deadlineMillis) {
            val plan = runner.run(Specialist.PLANNER, goal, basePrompt, fr, history)
            stages += plan
            if (plan.error != null || plan.text.isBlank()) return@withTimeoutOrNull false

            val answer = runner.run(
                Specialist.DEVELOPER,
                answerInput(goal, plan, fr),
                basePrompt,
                fr,
                history,
            )
            stages += answer
            if (answer.error != null || answer.text.isBlank()) return@withTimeoutOrNull false

            if (maxStages >= MAX_STAGES) {
                stages += runner.run(
                    Specialist.REVIEWER,
                    reviewInput(goal, answer, fr),
                    basePrompt,
                    fr,
                    history,
                )
            }
            true
        }

        val aborted = finished == null
        // Seules les étapes RÉUSSIES portent du texte affichable : une étape en
        // échec contient le message d'erreur, pas une réponse.
        val answer = stages.firstOrNull { it.role == Specialist.DEVELOPER && it.error == null }
        val review = stages.firstOrNull { it.role == Specialist.REVIEWER && it.error == null }
        val failure = stages.firstOrNull { it.error != null }?.error
        val incomplete = aborted ||
            stages.isEmpty() ||
            stages.any { it.incomplete } ||
            (maxStages >= MAX_STAGES && review == null) ||
            (review?.error != null)

        return Result(
            goal = goal,
            stages = stages.toList(),
            finalText = (answer ?: stages.lastOrNull { it.error == null })?.text.orEmpty(),
            verification = review?.text.orEmpty(),
            incomplete = incomplete,
            aborted = aborted,
            error = when {
                failure != null -> failure
                aborted -> AIError.TIMEOUT
                else -> null
            },
        )
    }

    private fun answerInput(goal: String, plan: SpecialistOutcome, fr: Boolean): String = buildString {
        appendLine(goal)
        appendLine()
        appendLine(if (fr) "Plan proposé à exécuter :" else "Plan to execute:")
        appendLine(plan.text.take(MAX_CONTEXT_CHARS))
        appendLine()
        append(if (fr) "Rédige maintenant la réponse finale demandée." else "Now write the requested final answer.")
    }

    private fun reviewInput(goal: String, answer: SpecialistOutcome, fr: Boolean): String = buildString {
        appendLine(if (fr) "Objectif : $goal" else "Goal: $goal")
        appendLine()
        appendLine(if (fr) "Réponse à vérifier :" else "Answer to review:")
        appendLine(answer.text.take(MAX_CONTEXT_CHARS))
        appendLine()
        append(
            if (fr) {
                "Relis cette réponse : erreurs, sécurité, promesses non tenues, points non vérifiés. " +
                    "Ne la réécris pas entièrement ; dis ce qui doit être corrigé et ce qui reste à vérifier."
            } else {
                "Review this answer: mistakes, security, unkept promises, unverified points. " +
                    "Do not rewrite it entirely; say what must be fixed and what remains unverified."
            },
        )
    }

    companion object {
        const val MAX_STAGES = 3
        const val DEFAULT_DEADLINE_MILLIS = 90_000L
        /** Texte transmis d'une étape à l'autre. */
        const val MAX_CONTEXT_CHARS = 2_500
    }
}
