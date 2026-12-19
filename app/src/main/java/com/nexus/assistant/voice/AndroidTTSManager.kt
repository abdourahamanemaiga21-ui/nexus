package com.nexus.assistant.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * TTS réel via [TextToSpeech] (API native Android, aucune dépendance).
 *
 * - Contexte application uniquement : aucune fuite d'Activity possible.
 * - Français demandé au moteur ; si aucune voix française n'existe, on parle
 *   quand même avec la voix disponible (jamais de crash, limitation documentée).
 * - La fin de lecture est garantie double : listener natif + watchdog (si le
 *   moteur ne renvoie jamais DONE, on termine nous-mêmes) — pas de SPEAKING éternel.
 */
class AndroidTTSManager(appContext: Context) : TTSManager {

    private val main = Handler(Looper.getMainLooper())

    override var onFinished: (() -> Unit)? = null

    private var speaking = false
    private var initStatus: Int = TextToSpeech.ERROR
    private var watchdog: Runnable? = null

    private val engine = TextToSpeech(appContext) { status ->
        initStatus = status
    }

    init {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { /* speaking déjà true */ }
            override fun onDone(utteranceId: String?) = finish()
            @Deprecated("Ancien contrat Android, toujours invoqué par certains moteurs.")
            override fun onError(utteranceId: String?) = finish()
            override fun onError(utteranceId: String?, errorCode: Int) = finish()
        })
    }

    override val isReady: Boolean
        get() = initStatus == TextToSpeech.SUCCESS

    override fun speak(text: String): Boolean {
        if (text.isBlank() || initStatus != TextToSpeech.SUCCESS) return false

        // Le texte d'interface passe par SpokenText : markdown retiré, symboles
        // prononçables. C'est ce qui évite la lecture « machine ». Si la
        // préparation vide le texte, on lit l'original plutôt que rien.
        // La préparation est protégée : elle s'exécute avant le try/catch de
        // la synthèse, donc une exception y aurait fermé l'application au
        // moment même où Nexus commence à répondre.
        val spoken = try {
            SpokenText.forSpeech(text).ifBlank { text }
        } catch (e: Throwable) {
            runCatching { com.nexus.assistant.CrashLog.mark("tts : ${e::class.java.simpleName}: ${e.message}") }
            text
        }

        applyProfile()
        speaking = true
        armWatchdog(spoken.length)
        return try {
            val result = engine.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
            if (result == TextToSpeech.SUCCESS) {
                true
            } else {
                finish() // moteur refusant : ne pas rester en SPEAKING
                false
            }
        } catch (e: Exception) {
            finish()
            false
        }
    }

    // --- Profil vocal ---------------------------------------------------------

    /** Voix choisie par l'utilisateur (null = voix par défaut du moteur). */
    private var selectedVoice: Voice? = null
    private var rate: Float = 1f
    private var pitch: Float = 1f

    /**
     * Voix réellement installées, français d'abord puis les autres, triées par
     * qualité décroissante. Les voix non francophones restent proposées : sur
     * certains appareils, ce sont les seules voix naturelles disponibles.
     */
    override fun availableVoices(): List<TtsVoice> = try {
        engine.voices
            ?.map { voice -> voice.toInfo() }
            ?.sortedWith(
                compareByDescending<TtsVoice> { it.locale.startsWith("fr", ignoreCase = true) }
                    .thenByDescending { it.quality },
            )
            .orEmpty()
    } catch (e: Exception) {
        emptyList()
    }

    override fun selectVoice(id: String): Boolean = try {
        val voice = engine.voices?.firstOrNull { it.name == id } ?: return false
        selectedVoice = voice
        engine.voice = voice
        true
    } catch (e: Exception) {
        false
    }

    override fun setSpeechRate(rate: Float) {
        this.rate = rate.coerceIn(MIN_RATE, MAX_RATE)
    }

    override fun setSpeechPitch(pitch: Float) {
        this.pitch = pitch.coerceIn(MIN_PITCH, MAX_PITCH)
    }

    /** Applique langue/voix/débit/hauteur avant chaque phrase lue. */
    private fun applyProfile() {
        try {
            if (selectedVoice == null) engine.setLanguage(Locale.FRENCH)
        } catch (e: Exception) { /* voix par défaut */ }
        try {
            engine.setSpeechRate(rate)
            engine.setPitch(pitch)
        } catch (e: Exception) { /* moteur sans réglage */ }
    }

    /** Convertit une voix du moteur en donnée affichable par l'UI. */
    private fun Voice.toInfo(): TtsVoice {
        val code = try {
            locale.toLanguageTag()
        } catch (e: Exception) {
            locale.toString()
        }
        // « fr-fr-x-frd-local » → « frd-local » : libellé court et lisible.
        val shortName = name
            .split('-')
            .dropWhile { it.length <= 2 || it.equals("x", ignoreCase = true) }
            .joinToString("-")
            .ifBlank { name }
        return TtsVoice(
            id = name,
            label = "$shortName · $code",
            locale = code,
            quality = quality,
            networkRequired = try { isNetworkConnectionRequired } catch (e: Exception) { false },
        )
    }

    override fun stop() {
        try {
            engine.stop()
        } catch (e: Exception) { /* moteur déjà arrêté */ }
        // stop() déclenche normalement onStop ; par sécurité certains moteurs
        // ne le font pas : finish() est idempotent.
        if (speaking) finish()
    }

    override fun isSpeaking(): Boolean = speaking

    override fun release() {
        disarmWatchdog()
        speaking = false
        try {
            engine.stop()
            engine.shutdown()
        } catch (e: Exception) { /* déjà libéré */ }
    }

    /** Termine la lecture courante et notifie la session (une seule fois). */
    private fun finish() {
        disarmWatchdog()
        if (speaking) {
            speaking = false
            onFinished?.invoke()
        }
    }

    /** Filet : si le moteur ne renvoie jamais DONE, on termine nous-mêmes. */
    private fun armWatchdog(length: Int) {
        disarmWatchdog()
        val timeout = (length * 90L + 5_000L).coerceAtMost(30_000L)
        watchdog = Runnable { if (speaking) finish() }.also {
            main.postDelayed(it, timeout)
        }
    }

    private fun disarmWatchdog() {
        watchdog?.let { main.removeCallbacks(it) }
        watchdog = null
    }

    private companion object {
        const val UTTERANCE_ID = "nexus_response"
        const val MIN_RATE = 0.5f
        const val MAX_RATE = 1.6f
        const val MIN_PITCH = 0.7f
        const val MAX_PITCH = 1.4f
    }
}
