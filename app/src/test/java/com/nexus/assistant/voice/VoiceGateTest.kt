package com.nexus.assistant.voice

import com.nexus.assistant.core.local.VoiceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/**
 * Tests de l'empreinte vocale (Partie 7) sur des signaux synthétiques :
 * aucun micro, aucun Android, résultat déterministe.
 */
class VoiceGateTest {

    private val sampleRate = 16_000

    /** Son périodique proche d'une voyelle : fondamentale + harmoniques. */
    private fun voice(
        fundamental: Float,
        seconds: Float = 1.2f,
        amplitude: Float = 0.35f,
    ): FloatArray {
        val count = (seconds * sampleRate).toInt()
        return FloatArray(count) { i ->
            val t = i.toFloat() / sampleRate
            val value = sin(2 * PI * fundamental * t) +
                0.5 * sin(2 * PI * fundamental * 2 * t) +
                0.25 * sin(2 * PI * fundamental * 3 * t)
            (amplitude * value / 1.75).toFloat()
        }
    }

    @Test
    fun `empreinte exploitable sur un son voise`() {
        val features = VoiceGate.features(voice(130f), sampleRate)
        assertNotNull(features)
        assertEquals(130f, features!!.pitchHz, 8f)
        assertTrue(features.centroidHz > 0f)
        assertTrue(features.energy > 0f)
    }

    @Test
    fun `silence et echantillon trop court ne produisent pas d'empreinte inventee`() {
        assertNull(VoiceGate.features(FloatArray(sampleRate), sampleRate))
        assertNull(VoiceGate.features(voice(130f, seconds = 0.05f), sampleRate))
        assertNull(VoiceGate.features(voice(130f), sampleRate = 0))
    }

    @Test
    fun `enrolement puis verification de la meme voix`() {
        val profile = VoiceGate.enroll(listOf(voice(130f), voice(132f), voice(128f)), sampleRate)
        assertNotNull(profile)
        val verdict = VoiceGate.check(profile, VoiceGate.features(voice(131f), sampleRate))
        assertTrue("même voix refusée : $verdict", verdict.sameSpeaker)
        assertFalse(verdict.failOpen)
        assertTrue("score trop bas : ${verdict.score}", verdict.score >= VoiceGate.DEFAULT_THRESHOLD)
    }

    @Test
    fun `une voix franchement differente est refusee`() {
        val profile = VoiceGate.enroll(listOf(voice(120f), voice(122f)), sampleRate)!!
        val verdict = VoiceGate.check(profile, VoiceGate.features(voice(230f), sampleRate))
        assertFalse("voix différente acceptée : $verdict", verdict.sameSpeaker)
        assertTrue(verdict.score < VoiceGate.DEFAULT_THRESHOLD)
    }

    @Test
    fun `le niveau du micro ne change pas l'identite`() {
        val profile = VoiceGate.enroll(listOf(voice(150f, amplitude = 0.20f)), sampleRate)!!
        val quiet = VoiceGate.check(profile, VoiceGate.features(voice(150f, amplitude = 0.08f), sampleRate))
        val loud = VoiceGate.check(profile, VoiceGate.features(voice(150f, amplitude = 0.60f), sampleRate))
        assertTrue(quiet.sameSpeaker)
        assertTrue(loud.sameSpeaker)
    }

    @Test
    fun `sans profil ou sans echantillon le filtre ne bloque jamais`() {
        val noProfile = VoiceGate.check(null, VoiceGate.features(voice(130f), sampleRate))
        assertTrue(noProfile.sameSpeaker)
        assertTrue(noProfile.failOpen)

        val noSample = VoiceGate.check(
            VoiceProfile(pitchHz = 130f, centroidHz = 900f),
            features = null,
        )
        assertTrue(noSample.sameSpeaker)
        assertTrue(noSample.failOpen)
    }

    @Test
    fun `un profil d'une version anterieure est neutre, pas rejete`() {
        // Profil enregistré avant l'ajout de l'empreinte : pitchHz = 0.
        val legacy = VoiceProfile(pitch = 0.4f, energy = 0.2f, samples = 2)
        val verdict = VoiceGate.check(legacy, VoiceGate.features(voice(180f), sampleRate))
        assertTrue("un ancien profil ne doit pas bloquer Nexus", verdict.sameSpeaker)
        assertTrue(verdict.failOpen)
    }
}
