package com.nexus.assistant.voice

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat

/**
 * Activation vocale (« wake word ») — écoute continue du mot-clé « Nexus ».
 *
 * Android n'offre pas d'API wake word système ; on implémente la détection
 * par [SpeechRecognizer] en boucle partielle : chaque résultat partiel est
 * comparé au mot-clé, et à la détection on ouvre l'application sur l'écran
 * de conversation (l'écoute fine et la réponse sont gérées par la session
 * vocale existante). Service premier plan discret, activé depuis les
 * réglages — jamais de démarrage caché.
 */
class WakeWordService : android.app.Service() {

    private var recognizer: SpeechRecognizer? = null

    private val listener = object : RecognitionListener {
        override fun onPartialResults(partialResults: Bundle?) {
            val words = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty().joinToString(" ").lowercase()
            if (WAKE_WORDS.any { words.contains(it) }) {
                WakeWordState.lastTrigger = System.currentTimeMillis()
                openApp()
            }
        }

        override fun onResults(results: Bundle?) = restart()
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onError(error: Int) = restart()
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun startListeningLoop() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        stopRecognizer()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(listener)
            startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                },
            )
        }
    }

    private fun restart() {
        handler?.removeCallbacks(loop)
        handler?.postDelayed(loop, 400)
    }

    private val loop = Runnable { startListeningLoop() }

    private var handler: android.os.Handler? = null

    private fun stopRecognizer() {
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
    }

    private fun openApp() {
        try {
            startActivity(
                packageManager.getLaunchIntentForPackage(packageName)
                    ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Exception) {
        }
    }

    override fun onCreate() {
        super.onCreate()
        handler = android.os.Handler(android.os.Looper.getMainLooper())
        running = true
        WakeWordState.enabled = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        com.nexus.assistant.android.NotificationHelper.ensureChannels(this)
        val notification = com.nexus.assistant.android.NotificationHelper.wakeWordNotification(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID, notification)
        }
        startListeningLoop()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        WakeWordState.enabled = false
        handler?.removeCallbacks(loop)
        stopRecognizer()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): android.os.IBinder? = null

    companion object {
        private const val ID = 2
        val WAKE_WORDS = listOf("nexus", "néxus", "next up")

        @Volatile
        var running: Boolean = false
            private set

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, WakeWordService::class.java))
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            try { context.stopService(Intent(context, WakeWordService::class.java)) } catch (_: Exception) {}
        }
    }
}

/** État partagé de l'activation vocale (diagnostic + anti-rebond). */
object WakeWordState {
    @Volatile var enabled: Boolean = false
    @Volatile var lastTrigger: Long = 0
}
