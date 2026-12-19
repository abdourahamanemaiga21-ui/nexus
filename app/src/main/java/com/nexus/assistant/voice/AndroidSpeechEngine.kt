package com.nexus.assistant.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * STT réel via [SpeechRecognizer] (API native Android, aucune dépendance).
 *
 * - Contexte application uniquement : aucune fuite d'Activity possible.
 * - Tous les callbacks natifs sont traduits vers [VoiceEvent].
 * - Les résultats partiels ne créent jamais d'historique.
 * - Aucun crash possible : toute exception interne devient [VoiceEvent.SttError].
 *
 * [permissionChecker] injecté (au lieu d'un appel statique) : testable sans
 * Android et permet à l'UI de fournir le vrai contrôle Manifest.
 */
class AndroidSpeechEngine(
    private val appContext: Context,
    private val permissionChecker: (String) -> Int,
) : SpeechEngine {

    override val isAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    override val hasMicrophonePermission: Boolean
        get() = permissionChecker(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    override var listener: ((VoiceEvent) -> Unit)? = null

    private var recognizer: SpeechRecognizer? = null
    private var listening = false

    /**
     * Remet un événement à l'auditeur sans jamais laisser une exception
     * traverser un rappel système : un plantage dans le traitement d'une
     * phrase ne doit pas fermer l'application.
     */
    private fun emit(event: VoiceEvent) {
        try {
            listener?.invoke(event)
        } catch (e: Throwable) {
            runCatching { com.nexus.assistant.CrashLog.mark("stt : ${e::class.java.simpleName}: ${e.message}") }
        }
    }

    override fun startListening(languageTag: String) {
        if (!hasMicrophonePermission) {
            emit(VoiceEvent.SttError("Le microphone n'est pas autorisé."))
            return
        }
        if (!isAvailable) {
            emit(VoiceEvent.SttError("La reconnaissance vocale est indisponible."))
            return
        }
        // Une seule écoute à la fois : toute précédente est détruite proprement.
        cancelListening()

        val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
        this.recognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                listening = true
                emit(VoiceEvent.ListeningStarted)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (text.isNotBlank()) emit(VoiceEvent.PartialResult(text))
            }

            override fun onResults(results: Bundle?) {
                listening = false
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    emit(VoiceEvent.FinalResult(text))
                } else {
                    emit(VoiceEvent.SttError("Je n'ai pas compris."))
                }
            }

            override fun onBeginningOfSpeech() { /* parole détectée, résultat à venir */ }

            override fun onEndOfSpeech() { /* le résultat arrive */ }
            override fun onRmsChanged(rmsdB: Float) {
                // Volume crête ~10 dB, silence ~-2 dB → normalisé 0..1 pour l'orbe.
                emit(VoiceEvent.RmsLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)))
            }
            override fun onBufferReceived(buffer: ByteArray?) { /* ignoré */ }
            override fun onEvent(eventType: Int, params: Bundle?) { /* ignoré */ }

            override fun onError(error: Int) {
                listening = false
                emit(VoiceEvent.SttError(errorMessage(error), noSpeech = isNoSpeech(error)))
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            // Français par défaut, configurable (architecture multi-langues).
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // Fin de tour pilotée par le moteur : silence franc après la parole.
            // Les valeurs « possibly complete » (souples) et « complete »
            // (stricte) encadrent la détection, et une longueur minimale évite
            // de conclure sur une toux.
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                1_500L,
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                2_000L,
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                900L,
            )
            // Certains moteurs n'écoutent que si l'appelant est identifié.
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
        }
        try {
            recognizer.startListening(intent)
        } catch (e: Exception) {
            listening = false
            emit(VoiceEvent.SttError("La reconnaissance vocale n'a pas pu démarrer."))
        }
    }

    override fun stopListening() {
        if (listening) {
            try {
                recognizer?.stopListening()
            } catch (e: Exception) { /* moteur déjà arrêté */ }
        }
    }

    override fun cancelListening() {
        try {
            recognizer?.destroy()
        } catch (e: Exception) { /* déjà détruit */ }
        recognizer = null
        listening = false
    }

    override fun dispose() = cancelListening()

    /** true quand l'erreur signifie simplement « je n'ai rien entendu ». */
    private fun isNoSpeech(error: Int): Boolean =
        error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT

    /** Messages lisibles, jamais de code brut ni de stack trace. */
    private fun errorMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH -> "Je n'ai pas compris."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Aucune parole détectée."
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "La reconnaissance a mis trop de temps. Réessaie."
        SpeechRecognizer.ERROR_NETWORK -> "La reconnaissance vocale nécessite Internet."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Le microphone n'est pas autorisé."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "La reconnaissance est occupée. Réessaie."
        SpeechRecognizer.ERROR_AUDIO -> "Problème de microphone. Réessaie."
        // Erreurs de session récupérables : en mode appel continu, la session
        // relance l'écoute au lieu d'abandonner la conversation.
        SpeechRecognizer.ERROR_CLIENT -> "La reconnaissance a été interrompue."
        SpeechRecognizer.ERROR_SERVER -> "Le service de reconnaissance a échoué."
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "Trop de requêtes de reconnaissance. Un instant."
        else -> "Une erreur est survenue. Réessaie."
    }
}
