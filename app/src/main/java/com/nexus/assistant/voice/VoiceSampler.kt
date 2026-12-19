package com.nexus.assistant.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.max

/**
 * Capture d'un court échantillon audio pour l'enrôlement vocal (Partie 7).
 *
 * Le micro est pris par Nexus **uniquement pendant l'enrôlement**, écran des
 * réglages ouvert et aucune reconnaissance en cours : aucun conflit possible
 * avec le moteur STT, qui reste le seul propriétaire du micro pendant une
 * conversation.
 *
 * Aucune exception ne remonte : un micro refusé, occupé ou absent rend null, et
 * l'enrôlement le dit à l'utilisateur au lieu d'inventer un profil.
 */
interface VoiceSampler {
    /** true si l'appareil peut fournir un échantillon (micro autorisé et utilisable). */
    val isAvailable: Boolean

    /** Échantillon mono normalisé (-1..1) de [seconds] secondes, ou null. */
    fun capture(seconds: Float): FloatArray?
}

/** Implémentation AudioRecord (aucune dépendance, permission vérifiée). */
class AndroidVoiceSampler(
    private val appContext: Context,
    private val permissionChecker: (String) -> Int,
) : VoiceSampler {

    override val isAvailable: Boolean
        get() = permissionChecker(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
            runCatching {
                AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ) > 0
            }.getOrDefault(false)

    @SuppressLint("MissingPermission") // vérifié par isAvailable
    override fun capture(seconds: Float): FloatArray? {
        if (!isAvailable) return null
        val totalSamples = (seconds * SAMPLE_RATE).toInt().coerceIn(SAMPLE_RATE / 4, SAMPLE_RATE * 10)
        val minBuffer = runCatching {
            AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        }.getOrDefault(-1)
        if (minBuffer <= 0) return null

        var recorder: AudioRecord? = null
        return try {
            recorder = createRecorder(minBuffer)
            if (recorder == null) return null
            val out = FloatArray(totalSamples)
            val buffer = ShortArray(BUFFER_SAMPLES)
            var offset = 0
            recorder.startRecording()
            val deadline = System.currentTimeMillis() + ((seconds + 0.5f) * 1000).toLong()
            while (offset < totalSamples && System.currentTimeMillis() < deadline) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read <= 0) continue
                val count = minOf(read, totalSamples - offset)
                for (i in 0 until count) out[offset + i] = buffer[i] / 32768f
                offset += count
            }
            if (offset < totalSamples / 2) null else out.copyOf(offset)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createRecorder(minBuffer: Int): AudioRecord? {
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        for (source in sources) {
            val candidate = try {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    max(minBuffer, BUFFER_SAMPLES * 2),
                )
            } catch (_: Exception) {
                null
            }
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) return candidate
            runCatching { candidate?.release() }
        }
        return null
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val BUFFER_SAMPLES = 320
    }
}
