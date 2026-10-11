package com.nexus.assistant.voice

/**
 * Orchestrateur de la session vocale : branché sur le [VoiceChatBridge] (lui-même
 * branché sur le ChatViewModel existant), il ne connaît ni Gemini ni NexusBrain —
 * la voix emprunte exactement le chemin du texte.
 *
 * Machine à états (aucun état ne peut rester bloqué) :
 *   IDLE → LISTENING → (FinalResult) → THINKING (ChatViewModel) → SPEAKING → IDLE
 *   LISTENING → ERROR → IDLE   (erreur STT, permission, moteur indisponible)
 *   THINKING → ERROR → IDLE    (échec IA : remonté par le bridge)
 *   SPEAKING → IDLE            (fin TTS, erreur TTS ou interruption)
 *   SPEAKING → LISTENING       (interruption explicite : nouveau startListening)
 *
 * Concurrence : un seul traitement à la fois ; startListening pendant une
 * session active arrête proprement la précédente (TTS stop, STT cancel).
 */
class VoiceSession(
    private val speechEngine: SpeechEngine,
    private val tts: TTSManager,
    private val bridge: VoiceChatBridge,
) {

    /** État courant exposé à l'UI. */
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(VoiceState.IDLE)
    val state: kotlinx.coroutines.flow.StateFlow<VoiceState> = _state

    /** Dernier texte partiel reconnu (affichage vivant, jamais historisé). */
    private val _partial = kotlinx.coroutines.flow.MutableStateFlow("")
    val partial: kotlinx.coroutines.flow.StateFlow<String> = _partial

    /** Message d'erreur lisible (null si aucun). */
    private val _error = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val error: kotlinx.coroutines.flow.StateFlow<String?> = _error

    /** Niveau micro normalisé 0..1 (dernier RMS reçu) : pilote l'orbe. */
    private val _level = kotlinx.coroutines.flow.MutableStateFlow(0f)
    val level: kotlinx.coroutines.flow.StateFlow<Float> = _level

    /** true entre FinalResult et l'émission de la réponse (protège de la double écoute). */
    private var processing: Boolean = false

    init {
        // Fin de lecture routée par le système d'événements (une seule place
        // gère SPEAKING → IDLE) : fin naturelle comme arrêt manuel.
        tts.onFinished = {
            onVoiceEvent(VoiceEvent.TtsFinished)
        }
        speechEngine.listener = ::onVoiceEvent
    }

    /**
     * Démarre une session d'écoute. Interrompt proprement toute session en cours
     * (TTS en lecture → arrêt ; écoute déjà active → no-op).
     * Retourne false avec un message utilisateur si le micro est refusé ou
     * le moteur indisponible — l'application reste utilisable en texte.
     */
    fun startListening(): Boolean {
        _error.value = null

        // Interruption : Nexus parle → couper la voix avant d'écouter.
        if (_state.value == VoiceState.SPEAKING) tts.stop()

        when {
            !speechEngine.hasMicrophonePermission -> {
                fail("Le microphone n'est pas autorisé.")
                return false
            }
            !speechEngine.isAvailable -> {
                fail("La reconnaissance vocale est indisponible.")
                return false
            }
            _state.value == VoiceState.LISTENING -> return true // déjà en écoute
            processing -> return false // réponse en préparation : pas de double session
        }

        _partial.value = ""
        speechEngine.startListening()
        return true
    }

    /** Arrêt manuel de l'écoute (l'utilisateur a appuyé pour couper le micro). */
    fun stopListening() {
        if (_state.value == VoiceState.LISTENING) {
            speechEngine.stopListening() // ListeningStopped ramènera à IDLE
        }
    }

    /** Arrête la lecture TTS en cours (retour IDLE via le callback TTS). */
    fun stopSpeaking() {
        if (_state.value == VoiceState.SPEAKING) tts.stop()
    }

    /** Permission refusée côté UI : message clair, état stable, jamais de boucle de demande. */
    fun onMicrophoneDenied() {
        fail("Le microphone n'est pas autorisé. Autorise-le dans les réglages pour parler à Nexus.")
    }

    /** Annulation totale : STT + TTS + état, sans événements résiduels. */
    fun cancel() {
        speechEngine.cancelListening()
        tts.stop()
        processing = false
        _partial.value = ""
        _level.value = 0f
        _state.value = VoiceState.IDLE
    }

    /** À appeler à la destruction du ViewModel : aucune fuite de ressources. */
    fun release() {
        speechEngine.listener = null
        tts.onFinished = null
        cancel()
        tts.release()
        speechEngine.dispose()
    }

    // --- Événements du moteur STT ------------------------------------------

    private fun onVoiceEvent(event: VoiceEvent) {
        when (event) {
            is VoiceEvent.ListeningStarted -> {
                _error.value = null
                if (!processing) _state.value = VoiceState.LISTENING
            }

            is VoiceEvent.PartialResult -> {
                _partial.value = event.text
            }

            is VoiceEvent.FinalResult -> {
                _partial.value = ""
                _level.value = 0f
                val text = event.text.trim()
                if (text.isEmpty()) {
                    // Silence ou reconnaissance vide : pas de message fantôme.
                    _state.value = VoiceState.IDLE
                    _error.value = "Je n'ai pas compris."
                    return
                }
                processing = true
                _state.value = VoiceState.THINKING
                // Chemin unique : le texte reconnu entre dans la conversation
                // commune exactement comme une frappe clavier.
                bridge.submit(text) { success ->
                    processing = false
                    if (success) {
                        _state.value = VoiceState.SPEAKING
                        val spoken = bridge.lastAssistantText
                        if (spoken != null) {
                            tts.speak(spoken)
                            // Si le TTS est indisponible, on ne reste pas en SPEAKING.
                            if (!tts.isSpeaking()) _state.value = VoiceState.IDLE
                        } else {
                            _state.value = VoiceState.IDLE
                        }
                    } else {
                        // Échec IA (réseau, quota...) : message déjà affiché
                        // dans la conversation par le ChatViewModel.
                        _state.value = VoiceState.ERROR
                        _error.value = bridge.lastError ?: "Une erreur est survenue. Réessaie."
                        _state.value = VoiceState.IDLE
                    }
                }
            }

            is VoiceEvent.SttError -> {
                processing = false
                fail(event.userMessage)
            }

            is VoiceEvent.ListeningStopped -> {
                _partial.value = ""
                _level.value = 0f
                if (_state.value == VoiceState.LISTENING) _state.value = VoiceState.IDLE
            }

            is VoiceEvent.TtsFinished -> {
                if (_state.value == VoiceState.SPEAKING) _state.value = VoiceState.IDLE
            }

            is VoiceEvent.TtsError -> {
                // La réponse reste visible dans la conversation ; la voix échoue
                // sans casser le flux : retour IDLE.
                _error.value = event.userMessage
                if (_state.value == VoiceState.SPEAKING) _state.value = VoiceState.IDLE
            }

            is VoiceEvent.RmsLevel -> {
                // Volume micro : uniquement pendant l'écoute, remis à zéro ensuite.
                _level.value = if (_state.value == VoiceState.LISTENING) {
                    event.level.coerceIn(0f, 1f)
                } else {
                    0f
                }
            }
        }
    }

    private fun fail(message: String) {
        _error.value = message
        _state.value = VoiceState.ERROR
        _state.value = VoiceState.IDLE
    }
}
