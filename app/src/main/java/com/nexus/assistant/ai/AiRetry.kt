package com.nexus.assistant.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException

/**
 * Nouvelles tentatives automatiques avant de déclarer une panne IA.
 *
 * Cause d'origine (corrigée ici) : un simple jusqu'au-bout d'un serveur, une
 * connexion mobile qui bascule ou un 502 passager faisaient afficher « IA hors
 * ligne » alors que la connexion fonctionnait. Désormais, une erreur
 * passagère est **réessayée** (deux fois, avec une attente courte), et une
 * panne n'est annoncée qu'après ces tentatives — et seulement si le réseau
 * est réellement absent pour dire « hors ligne ».
 *
 * 100 % pur Kotlin : testable en JVM sans réseau (attentes accélérées via
 * [backoffMillis]).
 */
object AiRetry {

    /** Nombre total d'essais d'un même fournisseur (1 essai + 2 reprises). */
    const val MAX_ATTEMPTS = 3

    /** Attente avant chaque nouvelle tentative (le premier essai part aussitôt). */
    val backoffMillis: LongArray = longArrayOf(0L, 400L, 1_200L)

    /** Un code HTTP mérite-t-il une nouvelle tentative ? (5xx, 408, 425.) */
    fun isTransientCode(code: Int): Boolean = code == 408 || code == 425 || code in 500..599

    /**
     * Une erreur IA mérite-t-elle une nouvelle tentative auprès du même moteur ?
     *
     * [AIError.TIMEOUT] en est exclu volontairement : un délai dépassé a déjà
     * consommé tout le budget du fournisseur. C'est l'orchestrateur qui prend
     * alors la main en basculant vers un autre moteur — réessayer le même
     * moteur ferait attendre l'utilisateur deux fois pour rien.
     */
    fun isTransient(error: AIError): Boolean = when (error) {
        AIError.HTTP, AIError.CONNECTION_FAILED, AIError.EMPTY_RESPONSE,
        AIError.INVALID_RESPONSE, AIError.UNKNOWN,
        -> true
        // Une clé absente/refusée, un quota atteint, un modèle retiré ou une
        // image refusée ne se réparent pas en réessayant.
        AIError.MISSING_KEY, AIError.AUTH, AIError.QUOTA, AIError.MODEL_UNAVAILABLE,
        AIError.VISION_UNSUPPORTED, AIError.NO_NETWORK, AIError.TIMEOUT,
        -> false
    }

    /**
     * Exécute [block] jusqu'à [attempts] fois. [block] reçoit le numéro d'essai
     * (0, 1, 2…) et [shouldRetry] dit si son résultat mérite une reprise.
     *
     * Une exception d'annulation n'est jamais avalée ; une [IOException] est
     * traitée comme passagère et réessayée.
     */
    suspend fun <T> withRetries(
        attempts: Int = MAX_ATTEMPTS,
        /**
         * Temps réel maximal consacré aux reprises. Au-delà, on rend le
         * dernier résultat sans nouvelle tentative : un fournisseur ne doit
         * jamais dépasser le budget que l'orchestrateur lui a donné.
         */
        budgetMillis: Long = Long.MAX_VALUE,
        shouldRetry: (T) -> Boolean,
        onIOException: () -> T,
        block: suspend (attempt: Int) -> T,
    ): T {
        val startedAt = System.nanoTime()
        fun elapsedMillis(): Long = (System.nanoTime() - startedAt) / 1_000_000

        var last: T? = null
        for (attempt in 0 until attempts.coerceAtLeast(1)) {
            if (attempt > 0) {
                if (elapsedMillis() >= budgetMillis) {
                    @Suppress("UNCHECKED_CAST")
                    return last as T
                }
                val wait = backoffMillis.getOrElse(attempt) { backoffMillis.last() }
                if (wait > 0) delay(wait)
            }
            val result = try {
                block(attempt)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                onIOException()
            } catch (_: Exception) {
                onIOException()
            }
            last = result
            if (!shouldRetry(result)) return result
        }
        @Suppress("UNCHECKED_CAST")
        return last as T
    }
}
