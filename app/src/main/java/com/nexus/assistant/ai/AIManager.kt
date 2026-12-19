package com.nexus.assistant.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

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
 * borne le temps d'attente, bascule vite et retourne un [AiResult] propre que
 * NexusBrain transforme en NexusResponse.
 *
 * Trois garde-fous contre les attentes interminables :
 *
 *  1. **Budget par fournisseur** ([timeoutMillis]) : un fournisseur qui
 *     dépasse son délai devient une erreur [AIError.TIMEOUT] récupérable.
 *  2. **Bascule rapide sur lenteur** ([hedgeDelayMillis]) : si le premier
 *     fournisseur n'a rien donné au bout de ce délai, le suivant est lancé
 *     **en parallèle** — le premier résultat utilisable gagne, les autres
 *     sont annulés. Une lenteur ne coûte donc plus l'attente complète.
 *  3. **Budget total** ([totalBudgetMillis]) : plafond absolu du tour, quel
 *     que soit le nombre de fournisseurs. Au-delà, on répond avec la
 *     dernière erreur connue au lieu de faire patienter l'utilisateur.
 *
 * MISSING_KEY et AUTH ne déclenchent pas de bascule : changer de fournisseur
 * ne répare ni une clé absente ni une clé refusée (on répond tout de suite).
 * Une réussite obtenue via un autre fournisseur que le primaire est marquée
 * [AIReply.usedFallback].
 *
 * Aucune dépendance Android : testable en JVM pur avec des fakes.
 */
class AIManager(
    private val primary: AIProvider,
    private val fallbacks: List<AIProvider> = emptyList(),
    /** Budget maximum d'un appel à UN fournisseur. */
    private val timeoutMillis: Long = 20_000,
    /** Au-delà de ce délai sans réponse, le fournisseur suivant démarre. */
    private val hedgeDelayMillis: Long = 4_000,
    /** Plafond absolu d'un tour complet, tous fournisseurs confondus. */
    private val totalBudgetMillis: Long = 35_000,
) : AIOrchestrator {

    /** Fournisseurs candidats, dans l'ordre : primaire puis fallbacks disponibles. */
    private fun candidates(): List<AIProvider> =
        (listOf(primary) + fallbacks).filter { it.isAvailable }

    override suspend fun complete(request: AIRequest): AiResult = coroutineScope {
        val chain = candidates()
        if (chain.isEmpty()) {
            return@coroutineScope AiResult.failure(AIError.UNKNOWN, primary.id)
        }

        // Chaque fournisseur annonce son résultat dans ce canal ; l'ordre
        // d'arrivée décide, pas l'ordre de la liste.
        val outcomes = Channel<Outcome>(Channel.UNLIMITED)
        val jobs = chain.mapIndexed { index, provider ->
            launch {
                // Lancement échelonné : le suivant démarre même si le
                // précédent n'a pas encore échoué (bascule sur lenteur).
                if (index > 0) delay(hedgeDelayMillis * index)
                val result = try {
                    withTimeout(timeoutMillis) { provider.complete(request) }
                } catch (e: TimeoutCancellationException) {
                    AiResult.failure(AIError.TIMEOUT, provider.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AiResult.failure(AIError.UNKNOWN, provider.id)
                }
                outcomes.send(Outcome(index, provider, result))
            }
        }

        var lastFailure: AiResult.Failure? = null
        var received = 0

        val winner = withTimeoutOrNull(totalBudgetMillis) {
            var found: Outcome? = null
            while (found == null) {
                val outcome = outcomes.receive()
                received++
                when (val result = outcome.result) {
                    is AiResult.Success -> found = outcome
                    is AiResult.Failure -> {
                        lastFailure = result
                        // Clé absente/refusée : inutile de faire patienter.
                        // Tous les candidats en échec : plus rien à attendre.
                        if (!result.error.isFallbackCandidate || received >= chain.size) break
                    }
                }
            }
            found
        }

        // Dès qu'on a une réponse (ou une raison d'arrêter), les fournisseurs
        // encore en vol sont annulés : sinon le tour attendrait le plus lent
        // d'entre eux, ce qui est exactement le problème visé.
        jobs.forEach { it.cancel() }

        when {
            winner != null -> {
                val reply = winner.result as AiResult.Success
                if (winner.provider === primary) {
                    reply
                } else {
                    reply.copy(reply = reply.reply.copy(usedFallback = true))
                }
            }
            lastFailure != null -> lastFailure!!
            else -> AiResult.failure(AIError.TIMEOUT, primary.id)
        }
    }

    /** Résultat arrivé d'un fournisseur, avec sa position dans la chaîne. */
    private data class Outcome(val index: Int, val provider: AIProvider, val result: AiResult)
}
