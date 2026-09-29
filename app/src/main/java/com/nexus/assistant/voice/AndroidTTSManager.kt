package com.nexus.assistant.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
        // Repli silencieux si le français manque : la voix par défaut suffit.
        try {
            engine.setLanguage(Locale.FRENCH)
        } catch (e: Exception) { /* voix par défaut */ }

        speaking = true
        armWatchdog(text.length)
        return try {
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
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
    }
}
