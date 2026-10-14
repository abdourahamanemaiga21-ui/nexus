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
 *
 * Anti-boucle (correctif) : les redémarrages sont **retardés progressivement**
 * quand la reconnaissance échoue en rafale (moteur occupé, micro pris par une
 * autre app, réseau...), au lieu de relancer toutes les 400 ms en boucle
 * serrée. Le mot-clé déclenché une fois libère immédiatement le micro (le
 * reconnaisseur est détruit **avant** d'ouvrir l'app) : la session vocale de
 * l'application peut donc écouter sans attendre.
 */
class WakeWordService : android.app.Service() {

    private var recognizer: SpeechRecognizer? = null

    /** Échecs consécutifs : sert à espacer les redémarrages. */
    private var failures: Int = 0

    /** Empêche deux déclenchements pour une même phrase. */
    private var triggerHandled: Boolean = false

    private val listener = object : RecognitionListener {
        override fun onPartialResults(partialResults: Bundle?) {
            val words = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty().joinToString(" ").lowercase()
            if (!triggerHandled && WAKE_WORDS.any { words.contains(it) }) {
                triggerHandled = true
                failures = 0
                WakeWordState.lastTrigger = System.currentTimeMillis()
                // Micro rendu AVANT d'ouvrir l'app : la session vocale de
                // l'application doit pouvoir démarrer son écoute tout de suite.
                stopRecognizer()
                handler?.removeCallbacks(loop)
                openApp()
            }
        }

        override fun onResults(results: Bundle?) = restart(failed = false)
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onError(error: Int) = restart(failed = true)
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun startListeningLoop() {
        if (paused) return
        // Micro refusé, moteur de reconnaissance occupé, service système
        // indisponible : jamais un plantage — on réessaiera avec attente.
        try {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) return
            stopRecognizer()
            triggerHandled = false
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(listener)
                startListening(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    },
                )
            }
        } catch (_: Exception) {
            restart(failed = true)
        }
    }

    /**
     * Programme la reprise de l'écoute. Un succès repart vite (400 ms) ; chaque
     * échec consécutif ajoute de l'attente, jusqu'à [MAX_BACKOFF_MILLIS].
     */
    private fun restart(failed: Boolean) {
        if (failed) failures = (failures + 1).coerceAtMost(6) else failures = 0
        val delay = if (failed) {
            (BASE_RESTART_MILLIS * (1L shl minOf(failures, 3))).coerceAtMost(MAX_BACKOFF_MILLIS)
        } else {
            BASE_RESTART_MILLIS
        }
        handler?.removeCallbacks(loop)
        handler?.postDelayed(loop, delay)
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
        instance = this
        WakeWordState.enabled = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Le service ne doit jamais faire tomber l'application : un échec de
        // mise au premier plan (permission, type de service restreint) arrête
        // le service, pas Nexus.
        return try {
            com.nexus.assistant.android.NotificationHelper.ensureChannels(this)
            val notification = com.nexus.assistant.android.NotificationHelper.wakeWordNotification(this)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(ID, notification)
            }
            startListeningLoop()
            START_STICKY
        } catch (_: Exception) {
            running = false
            stopSelf()
            START_NOT_STICKY
        }
    }

    override fun onDestroy() {
        running = false
        instance = null
        WakeWordState.enabled = false
        handler?.removeCallbacks(loop)
        stopRecognizer()
        super.onDestroy()
    }

    /**
     * Suspend l'écoute (Nexus passe au premier plan) : le micro est rendu à la
     * session vocale de l'application, qui gère la conversation. Sans cela, les
     * deux moteurs se disputeraient le micro — l'un des deux échouerait en
     * boucle, ce qui donnait l'impression d'une activation qui clignote.
     */
    fun pauseListening() {
        paused = true
        handler?.removeCallbacks(loop)
        stopRecognizer()
    }

    /** Reprend l'écoute (Nexus repasse en arrière-plan). */
    fun resumeListening() {
        paused = false
        triggerHandled = false
        failures = 0
        handler?.removeCallbacks(loop)
        handler?.post(loop)
    }

    private var paused: Boolean = false

    override fun onBind(intent: Intent?): android.os.IBinder? = null

    companion object {
        private const val ID = 2

        /** Reprise rapide après une écoute terminée normalement. */
        private const val BASE_RESTART_MILLIS = 400L

        /** Plafond d'attente entre deux tentatives après des échecs répétés. */
        private const val MAX_BACKOFF_MILLIS = 4_000L

        val WAKE_WORDS = listOf("nexus", "néxus", "next up")

        @Volatile
        var running: Boolean = false
            private set

        /** Instance vivante du service (null quand il ne tourne pas). */
        @Volatile
        private var instance: WakeWordService? = null

        /** Suspend l'écoute pendant que l'application est au premier plan. */
        fun pause() {
            instance?.pauseListening()
        }

        /** Reprend l'écoute quand l'application passe en arrière-plan. */
        fun resume() {
            instance?.resumeListening()
        }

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
