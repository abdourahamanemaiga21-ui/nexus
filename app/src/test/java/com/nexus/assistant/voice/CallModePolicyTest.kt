package com.nexus.assistant.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Politique du mode appel continu : ce qui arrête la conversation, ce qui la
 * laisse ouverte, et à quelle vitesse l'écoute est relancée. 100 % pur Kotlin.
 * Noms de tests ASCII (contrainte FS de l'environnement de build).
 */
class CallModePolicyTest {

    private val policy = CallModePolicy(restartDelayMillis = 120L, maxRestartDelayMillis = 2_000L)

    // --- Mots d'arrêt -------------------------------------------------------

    @Test
    fun `stop coupe la voix`() {
        assertTrue(policy.isStopCommand("stop"))
        assertTrue(policy.isStopCommand("Stop !"))
        assertTrue(policy.isStopCommand("STOP NEXUS"))
        assertTrue(policy.isStopCommand("arrête-toi"))
        assertTrue(policy.isStopCommand("Arrete toi"))
        assertTrue(policy.isStopCommand("tais-toi"))
        assertTrue(policy.isStopCommand("silence"))
        assertTrue(policy.isStopCommand("chut"))
    }

    @Test
    fun `une vraie demande n est pas un stop`() {
        assertFalse(policy.isStopCommand("stop le minuteur"))
        assertFalse(policy.isStopCommand("arrête la musique et ouvre Spotify"))
        assertFalse(policy.isStopCommand("mets une alarme à 7h"))
        assertFalse(policy.isStopCommand("coupe la sonnerie"))
        assertFalse(policy.isStopCommand(""))
        assertFalse(policy.isStopCommand("   "))
    }

    // --- Relances -----------------------------------------------------------

    @Test
    fun `un succes repart tout de suite, un echec ralentit`() {
        assertEquals(120L, policy.retryDelay(0))
        assertEquals(240L, policy.retryDelay(1))
        assertEquals(480L, policy.retryDelay(2))
        assertEquals(960L, policy.retryDelay(3))
        // Plafond : la relance ne disparaît jamais complètement.
        assertEquals(1_920L, policy.retryDelay(4))
        assertEquals(1_920L, policy.retryDelay(12))
    }

    // --- Erreurs fatales ----------------------------------------------------

    @Test
    fun `seul un micro refuse est fatal`() {
        assertTrue(policy.isFatal("Le microphone n'est pas autorisé."))
        assertTrue(policy.isFatal("Le microphone n'est pas autorise."))
    }

    @Test
    fun `les erreurs recuperables ne coupent pas la conversation`() {
        assertFalse(policy.isFatal("La reconnaissance est occupée. Réessaie."))
        assertFalse(policy.isFatal("Aucune parole détectée."))
        assertFalse(policy.isFatal("La reconnaissance vocale nécessite Internet."))
        assertFalse(policy.isFatal("Élément introuvable"))
    }
}
