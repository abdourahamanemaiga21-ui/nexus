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
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Surveillance réelle du micro pendant la synthèse vocale : un [AudioRecord]
 * lit des trames courtes et décide si l'utilisateur a repris la parole, puis
 * libère le micro pour que la reconnaissance démarre.
 *
 * Choix techniques assumés :
 *  - source `VOICE_COMMUNICATION` : conçue pour la conversation avec
 *    annulation d'écho intégrée par le système (repli `VOICE_RECOGNITION`
 *    si la surcouche refuse la première) ;
 *  - annulation d'écho et suppression de bruit **réellement activées**
 *    ([AcousticEchoCanceler], [NoiseSuppressor]) quand l'appareil les propose ;
 *  - **plancher adaptatif** : le niveau ambiant (dont la voix de Nexus sortant
 *    du haut-parleur) est suivi en continu par une moyenne glissante, et il
 *    faut le dépasser franchement pour être entendu — c'est ce qui évite que
 *    Nexus s'interrompe tout seul en s'écoutant ;
 *  - seuil **différent pendant la lecture** ([setPlaybackActive]) : la marge
 *    est plus large pendant que Nexus parle, plus fine au repos ;
 *  - la parole doit durer ([MIN_SPEECH_MILLIS]) : un claquement, un
 *    frottement ou une respiration ne coupent pas la voix.
 *
 * Aucun crash possible : toute erreur d'audio désactive simplement la
 * surveillance (le bouton STOP et le micro restent disponibles).
 */
class AndroidBargeInMonitor(private val appContext: Context) : BargeInMonitor {

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var record: AudioRecord? = null
    @Volatile private var thread: Thread? = null
    @Volatile private var running = false

    /** La synthèse vocale est-elle en train de lire ? (seuil plus large). */
    @Volatile private var playbackActive = false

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

    override fun setPlaybackActive(active: Boolean) {
        playbackActive = active
    }

    @SuppressLint("MissingPermission") // l'appelant a déjà vérifié RECORD_AUDIO
    override fun start(onSpeech: (VoiceGate.Features?) -> Unit) {
        if (running || !isAvailable) return
        val minBuffer = try {
            AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        } catch (e: Exception) {
            return
        }
        if (minBuffer <= 0) return

        val recorder = createRecorder(minBuffer) ?: return

        // Audio de l'interruption conservé pour l'empreinte vocale (Partie 7) :
        // l'interruption EST la prise de parole, donc l'échantillon que Nexus
        // possède vraiment (le moteur de reconnaissance, lui, ne donne que du
        // texte).

        // Annulation d'écho / suppression de bruit : la vraie activation, sans
        // condition trompeuse. Un effet refusé est simplement relâché.
        try {
            echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.also { canceler ->
                canceler.enabled = true
            }
            noiseSuppressor = NoiseSuppressor.create(recorder.audioSessionId)?.also { suppressor ->
                suppressor.enabled = true
            }
        } catch (_: Exception) {
            // Effets indisponibles : le seuil adaptatif prend le relais.
        }

        record = recorder
        running = true
        thread = Thread {
            val buffer = ShortArray(FRAME_SAMPLES)
            // Plancher de bruit : initialisé par un court amorçage, puis suivi en continu.
            var floor = FLOOR_SEED
            var frames = 0
            var speechSince = -1L
            // Trames de la prise de parole en cours (empreinte vocale).
            val captured = ArrayList<FloatArray>()
            val start = System.currentTimeMillis()
            try {
                recorder.startRecording()
                while (running) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read <= 0) continue
                    val rms = rms(buffer, read)
                    frames++
                    val now = System.currentTimeMillis() - start

                    if (frames <= WARMUP_FRAMES) {
                        // Amorçage : on mesure ce que le micro entend vraiment
                        // ici (bruit de fond + début de la voix de Nexus).
                        floor = max(floor, rms)
                        continue
                    }

                    // Marge requise : plus large pendant la lecture TTS (la voix
                    // sortante passe par le micro même avec l'annulation d'écho).
                    val ratio = if (playbackActive) PLAYBACK_RATIO else IDLE_RATIO
                    val loud = rms > ABSOLUTE_MIN && rms > floor * ratio

                    if (loud) {
                        if (speechSince < 0L) speechSince = now
                        // L'empreinte se construit sur l'audio réellement capté
                        // depuis le début de la prise de parole.
                        if (captured.size < MAX_CAPTURE_FRAMES) {
                            captured += FloatArray(read) { i -> buffer[i] / 32768f }
                        }
                        if (now - speechSince >= MIN_SPEECH_MILLIS) {
                            running = false
                            val features = runCatching {
                                VoiceGate.features(joinCaptured(captured), SAMPLE_RATE)
                            }.getOrNull()
                            main.post { onSpeech(features) }
                            return@Thread
                        }
                    } else {
                        speechSince = -1L
                        captured.clear()
                        // Le plancher suit lentement l'ambiance : un bruit
                        // durablement plus fort (ventilo, ventilateur) ne
                        // déclenche pas l'interruption, une voix si.
                        floor = if (rms < floor) floor * 0.96f + rms * 0.04f
                        else floor * 0.995f + rms * 0.005f
                        floor = floor.coerceAtLeast(FLOOR_SEED)
                    }
                }
            } catch (_: Exception) {
                // Audio coupé : on libère sans bruit.
            } finally {
                releaseAudio()
            }
        }.also { it.name = "nexus-bargein"; it.start() }
    }

    /**
     * Crée l'AudioRecord : `VOICE_COMMUNICATION` d'abord (annulation d'écho du
     * système), puis `VOICE_RECOGNITION` en repli, puis le micro brut.
     */
    @SuppressLint("MissingPermission")
    private fun createRecorder(minBuffer: Int): AudioRecord? {
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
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
                    max(minBuffer * 2, FRAME_SAMPLES * 2),
                )
            } catch (_: Exception) {
                null
            }
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            runCatching { candidate?.release() }
        }
        return null
    }

    override fun stop() {
        val wasRunning = running
        running = false
        thread?.let { runCatching { it.join(150) } }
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

    /** Concatène les trames captées en un seul échantillon mono. */
    private fun joinCaptured(frames: List<FloatArray>): FloatArray {
        val total = frames.sumOf { it.size }
        val out = FloatArray(total)
        var offset = 0
        for (frame in frames) {
            frame.copyInto(out, offset)
            offset += frame.size
        }
        return out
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

        /** Trames d'amorçage servant à mesurer le niveau réel du lieu. */
        const val WARMUP_FRAMES = 12

        /** Parole soutenue minimale avant de conclure « il parle ». */
        const val MIN_SPEECH_MILLIS = 240L

        /** Marge au-dessus du plancher pendant que Nexus parle (écho résiduel). */
        const val PLAYBACK_RATIO = 2.4f

        /** Marge au repos : plus fine, l'utilisateur n'a pas à crier. */
        const val IDLE_RATIO = 1.7f

        /** Niveau minimal absolu : un silence numérique ne déclenche rien. */
        const val ABSOLUTE_MIN = 0.008f

        /** Plancher de départ (bruit de fond très calme). */
        const val FLOOR_SEED = 0.004f

        /** ~2 s d'audio conservés pour l'empreinte vocale (mémoire bornée). */
        const val MAX_CAPTURE_FRAMES = 100
    }
}
