package com.nexus.assistant.voice

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Détection de parole : un son bref ou faible ne doit pas interrompre Nexus. */
class VoiceActivityDetectorTest {

    private fun detector() = VoiceActivityDetector(threshold = 0.16f, minSpeechMillis = 260, hangoverMillis = 600)

    @Test
    fun `un bruit bref ne declenche pas`() {
        val vad = detector()
        assertFalse(vad.update(0.9f, 0))
        assertFalse(vad.update(0.9f, 100)) // 100 ms : trop court
        assertFalse(vad.update(0.0f, 150))
        assertFalse(vad.isSpeaking)
    }

    @Test
    fun `un niveau faible ne declenche pas`() {
        val vad = detector()
        (0..20).forEach { i -> assertFalse(vad.update(0.10f, i * 40L)) }
        assertFalse(vad.isSpeaking)
    }

    @Test
    fun `une voix soutenue declenche une seule fois`() {
        val vad = detector()
        var triggers = 0
        (0..15).forEach { i ->
            if (vad.update(0.5f, i * 40L)) triggers++
        }
        assertTrue(vad.isSpeaking)
        kotlin.test.assertEquals(1, triggers, "l'interruption ne doit être signalée qu'une fois")
    }

    @Test
    fun `le silence prolonge termine la prise de parole`() {
        val vad = detector()
        (0..15).forEach { i -> vad.update(0.5f, i * 40L) }
        assertTrue(vad.isSpeaking)

        // Pause courte (respiration) : toujours considéré comme parlant.
        vad.update(0.0f, 800)
        assertTrue(vad.isSpeaking)

        // Silence long : terminé.
        vad.update(0.0f, 2_000)
        assertFalse(vad.isSpeaking)
    }

    @Test
    fun `reset remet le detecteur a zero`() {
        val vad = detector()
        (0..15).forEach { i -> vad.update(0.5f, i * 40L) }
        assertTrue(vad.isSpeaking)
        vad.reset()
        assertFalse(vad.isSpeaking)
        var triggers = 0
        (0..15).forEach { i ->
            if (vad.update(0.5f, i * 40L)) triggers++
        }
        kotlin.test.assertEquals(1, triggers)
    }
}
