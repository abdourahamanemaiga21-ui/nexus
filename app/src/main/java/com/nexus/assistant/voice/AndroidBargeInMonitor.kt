package com.nexus.assistant.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import kotlin.math.sqrt

/**
 * Surveillance réelle du micro pendant la synthèse vocale : un [AudioRecord]
 * lit des trames courtes, [VoiceActivityDetector] décide si l'utilisateur a
 * repris la parole, et le callback est délivré sur le thread principal.
 *
 * Choix techniques assumés :
 *  - source `VOICE_RECOGNITION` (conçue pour la reconnaissance, moins sensible
 *    au bruit de fond que `MIC`) ;
 *  - annulation d'écho matérielle demandée quand l'appareil la propose
 *    ([AcousticEchoCanceler]) : sans elle, le micro entend la voix de Nexus ;
 *  - le suivi du niveau de lecture (RMS pendant la synthèse) sert de plancher
 *    adaptatif : il faut parler plus fort que Nexus pour l'interrompre, ce qui
 *    évite que la propre voix de Nexus déclenche l'arrêt.
 *
 * Aucun crash possible : toute erreur d'audio désactive simplement la
 * surveillance (le bouton STOP et le micro restent disponibles).
 */
class AndroidBargeInMonitor(private val appContext: Context) : BargeInMonitor {

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var record: AudioRecord? = null
    @Volatile private var thread: Thread? = null
    @Volatile private var running = false
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    override val isAvailable: Boolean = try {
        AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ) > 0
    } catch (e: Exception) {
        false
    }

    @SuppressLint("MissingPermission") // l'appelant a déjà vérifié RECORD_AUDIO
    override fun start(onSpeech: () -> Unit) {
        if (running || !isAvailable) return
        val minBuffer = try {
            AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        } catch (e: Exception) {
            return
        }
        if (minBuffer <= 0) return

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer * 2, FRAME_SAMPLES * 2),
            )
        } catch (e: Exception) {
            null
        }
        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder?.release() }
            return
        }

        // Annulation d'écho / suppression de bruit si l'appareil les propose.
        try {
            echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.also {
                if (it.enabled) it.enabled = true else null
            }
            noiseSuppressor = NoiseSuppressor.create(recorder.audioSessionId)?.also {
                if (it.enabled) it.enabled = true else null
            }
        } catch (_: Exception) {
            // Effets indisponibles : la détection par niveau prend le relais.
        }

        record = recorder
        running = true
        val detector = VoiceActivityDetector()
        thread = Thread {
            val buffer = ShortArray(FRAME_SAMPLES)
            val start = System.currentTimeMillis()
            // Plancher adaptatif : niveau moyen de ce que le micro entend
            // (ici, principalement la voix de Nexus) sur les premières trames.
            var floor = 0f
            var frames = 0
            try {
                recorder.startRecording()
                while (running) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read <= 0) continue
                    val rms = rms(buffer, read)
                    frames++
                    val played = frames <= FLOOR_FRAMES
                    if (played) {
                        floor = if (frames == 1) rms else floor * 0.8f + rms * 0.2f
                        continue
                    }
                    // Il faut dépasser à la fois le seuil absolu et le niveau
                    // ambiant (voix de Nexus) pour être considéré comme parlant.
                    val effective = if (rms > floor * ECHO_RATIO) rms else 0f
                    val now = System.currentTimeMillis() - start
                    if (detector.update(effective, now)) {
                        running = false
                        main.post(onSpeech)
                        return@Thread
                    }
                }
            } catch (_: Exception) {
                // Audio coupé : on libère sans bruit.
            } finally {
                releaseAudio()
            }
        }.also { it.name = "nexus-bargein"; it.start() }
    }

    override fun stop() {
        val wasRunning = running
        running = false
        thread?.let { runCatching { it.join(120) } }
        thread = null
        if (wasRunning) releaseAudio()
    }

    override fun dispose() = stop()

    /** Libère micro + effets audio (idempotent). */
    private fun releaseAudio() {
        runCatching { record?.stop() }
        runCatching { record?.release() }
        record = null
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
    }

    /** RMS normalisé 0..1 d'une trame PCM 16 bits. */
    private fun rms(buffer: ShortArray, length: Int): Float {
        var sum = 0.0
        for (i in 0 until length) {
            val v = buffer[i] / 32768.0
            sum += v * v
        }
        return sqrt(sum / length).toFloat()
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        /** ~20 ms de trame : réactivité de l'interruption. */
        const val FRAME_SAMPLES = 320
        /** Trames servant à mesurer le niveau ambiant (voix de Nexus). */
        const val FLOOR_FRAMES = 8
        /** Marge au-dessus du niveau ambiant pour valider une voix humaine. */
        const val ECHO_RATIO = 2.2f
    }
}
