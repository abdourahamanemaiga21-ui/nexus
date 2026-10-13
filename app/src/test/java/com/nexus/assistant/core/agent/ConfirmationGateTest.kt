package com.nexus.assistant.core.agent

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Phase 12 — porte de confirmation : elle doit répondre à un oui/non, et
 * surtout ne jamais laisser un agent suspendu si l'utilisateur ne voit pas la
 * demande (téléphone posé, notification manquée).
 */
class ConfirmationGateTest {

    @Test
    fun `la reponse utilisateur debloque l attente`() = runTest {
        val gate = ConfirmationGate()
        var answer: Boolean? = null
        val job = launch { answer = gate.await() }
        while (!gate.hasPending) yield()
        gate.resolve(true)
        job.join()
        assertTrue(answer == true)
    }

    @Test
    fun `un refus annule l action`() = runTest {
        val gate = ConfirmationGate()
        var answer: Boolean? = null
        val job = launch { answer = gate.await() }
        while (!gate.hasPending) yield()
        gate.resolve(false)
        job.join()
        assertFalse(answer == true)
    }

    @Test
    fun `sans reponse l action est annulee apres le delai`() = runTest {
        val gate = ConfirmationGate(timeoutMillis = 1_000)
        val result = gate.await()
        assertFalse(result)
        assertNull(gate.let { if (it.hasPending) true else null })
    }
}
