package com.nexus.assistant.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Contrat consommé par NexusBrain : l'IA produit un résultat typé à partir
 * d'une requête neutralisée. Dépendre de cette interface (et non de la classe
 * concrète) permet de tester le cerveau avec un orchestrateur factice.
 */
interface AIOrchestrator {
    suspend fun complete(request: AIRequest): AiResult
}

/**
 * Chef d'orchestre IA de Nexus : choisit le fournisseur, envoie la requête,
 * gère timeout et erreurs, déclenche le fallback et retourne un [AiResult]
 * propre que NexusBrain transforme en NexusResponse.
 *
 * - Chaque fournisseur dispose d'un budget [timeoutMillis] ; un dépassement
 *   devient une erreur [AIError.TIMEOUT] récupérable par fallback.
 * - MISSING_KEY et AUTH ne déclenchent pas de fallback : changer de
 *   fournisseur ne répare pas une clé absente ou refusée.
 * - Une réussite obtenue via un fallback est marquée [AIReply.usedFallback].
 *
 * Aucune dépendance Android : testable en JVM pur avec des fakes.
 */
class AIManager(
    private val primary: AIProvider,
    private val fallbacks: List<AIProvider> = emptyList(),
    private val timeoutMillis: Long = 45_000,
) : AIOrchestrator {

    /** Fournisseurs candidats, dans l'ordre : primaire puis fallbacks disponibles. */
    private fun candidates(): List<AIProvider> =
        (listOf(primary) + fallbacks).filter { it.isAvailable }

    override suspend fun complete(request: AIRequest): AiResult {
        val chain = candidates()
        if (chain.isEmpty()) {
            return AiResult.failure(AIError.UNKNOWN, primary.id)
        }

        var lastFailure: AiResult.Failure? = null
        for (provider in chain) {
            val result = try {
                withTimeout(timeoutMillis) { provider.complete(request) }
            } catch (e: TimeoutCancellationException) {
                AiResult.failure(AIError.TIMEOUT, provider.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AiResult.failure(AIError.UNKNOWN, provider.id)
            }

            when (result) {
                is AiResult.Success -> {
                    // Réussite obtenue via un fallback : on le signale.
                    return if (provider === primary) result
                    else result.copy(reply = result.reply.copy(usedFallback = true))
                }
                is AiResult.Failure -> {
                    lastFailure = result
                    if (!result.error.isFallbackCandidate) break
                    // Sinon : tenter le fournisseur suivant.
                }
            }
        }
        return lastFailure ?: AiResult.failure(AIError.UNKNOWN, primary.id)
    }
}
