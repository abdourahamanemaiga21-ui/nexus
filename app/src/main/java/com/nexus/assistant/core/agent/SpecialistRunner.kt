package com.nexus.assistant.core.agent

import com.nexus.assistant.ai.AIError
import com.nexus.assistant.ai.AIOrchestrator
import com.nexus.assistant.ai.AIRequest
import com.nexus.assistant.ai.AiResult
import com.nexus.assistant.ai.prompts.SpecialistPrompts
import com.nexus.assistant.core.skill.NexusSkill
import com.nexus.assistant.core.skill.SkillSelector
import kotlinx.coroutines.CancellationException

/**
 * Exécute UN tour de spécialiste sur le moteur IA existant.
 *
 * Contrats :
 *  - l'orchestrateur est fourni par une lambda ([orchestrator]) : la chaîne IA
 *    de Nexus est reconstruite à chaque changement de moteur/clé, le runner ne
 *    garde donc jamais une référence périmée ;
 *  - les erreurs du fournisseur remontent telles quelles ([AIError] typée) :
 *    aucun message inventé, aucune réponse de remplacement ;
 *  - une annulation se propage (jamais avalée) ;
 *  - le prompt est composé ici (rôle + compétences) et **précédé** du prompt
 *    système fourni par l'appelant, qui porte langue, mémoire et écran.
 */
class SpecialistRunner(
    private val orchestrator: () -> AIOrchestrator,
    private val registry: SpecialistRegistry = SpecialistRegistry(),
    private val selector: SkillSelector = SkillSelector(),
) {

    /** Compétences appliquées à ce rôle pour cette demande (mêmes règles qu'ici). */
    fun skillsFor(role: Specialist, input: String): List<NexusSkill> =
        selector.forRole(registry.spec(role), input)

    /** Prompt complet envoyé au modèle (bloc spécialiste + prompt système). */
    fun systemPromptFor(role: Specialist, input: String, basePrompt: String, fr: Boolean): String {
        val spec = registry.spec(role)
        val block = SpecialistPrompts.build(role, spec, selector.forRole(spec, input), fr)
        return if (basePrompt.isBlank()) block else block + "\n\n" + basePrompt
    }

    suspend fun run(
        role: Specialist,
        input: String,
        basePrompt: String,
        fr: Boolean = true,
        history: List<AIRequest.Turn> = emptyList(),
        imageBase64: String? = null,
        imageMime: String? = null,
    ): SpecialistOutcome {
        val spec = registry.spec(role)
        val skills = selector.forRole(spec, input)
        val request = AIRequest(
            userMessage = input,
            history = history,
            nexusStateLabel = "THINKING",
            systemPrompt = systemPromptFor(role, input, basePrompt, fr),
            imageBase64 = imageBase64,
            imageMime = imageMime,
        )

        val result = try {
            orchestrator().complete(request)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            AiResult.failure(AIError.UNKNOWN, "nexus")
        }

        return when (result) {
            is AiResult.Success -> {
                val parsed = SpecialistReply.parse(result.reply.text)
                val text = parsed.text
                SpecialistOutcome(
                    role = role,
                    text = text,
                    skillIds = skills.map { it.id },
                    limitations = parsed.limitations,
                    incomplete = text.isBlank(),
                    providerId = result.reply.provider,
                    usedFallback = result.reply.usedFallback,
                    error = if (text.isBlank()) AIError.EMPTY_RESPONSE else null,
                )
            }

            is AiResult.Failure -> SpecialistOutcome(
                role = role,
                text = result.error.userMessage,
                skillIds = skills.map { it.id },
                limitations = emptyList(),
                incomplete = true,
                providerId = result.provider,
                error = result.error,
            )
        }
    }
}
