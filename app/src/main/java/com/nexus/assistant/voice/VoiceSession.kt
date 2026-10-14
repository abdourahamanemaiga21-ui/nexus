package com.nexus.assistant.voice

import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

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
    /**
     * Surveillance du micro pendant la synthèse : dès que l'utilisateur
     * reprend la parole, Nexus se tait et écoute (interruption vocale).
     * [NoBargeInMonitor] = pas d'interruption vocale (appareil sans micro).
     */
    private val bargeIn: BargeInMonitor = NoBargeInMonitor,
) {

    /**
     * Conversation continue activée (comme un appel téléphonique) : après
     * chaque réponse parlée, l'écoute reprend toute seule, sans que
     * l'utilisateur ait à toucher le moindre bouton.
     */
    private val _conversation = kotlinx.coroutines.flow.MutableStateFlow(false)
    val conversation: kotlinx.coroutines.flow.StateFlow<Boolean> = _conversation

    /** Portée des temporisations vocales (annulée à la libération). */
    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate,
    )

    /** Pauses silencieuses consécutives en conversation continue. */
    private var silentTurns: Int = 0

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

    /** Démarre (ou reprend) la conversation continue et écoute immédiatement. */
    fun startConversation(): Boolean {
        _conversation.value = true
        silentTurns = 0
        return startListening()
    }

    /** Interrompt la conversation continue : Nexus redevient à la demande. */
    fun stopConversation() {
        _conversation.value = false
        stopBargeIn()
        if (_state.value == VoiceState.LISTENING) speechEngine.stopListening()
    }

    /**
     * Démarre une session d'écoute. Interrompt proprement toute session en cours
     * (TTS en lecture → arrêt ; écoute déjà active → no-op).
     * Retourne false avec un message utilisateur si le micro est refusé ou
     * le moteur indisponible — l'application reste utilisable en texte.
     */
    fun startListening(): Boolean {
        _error.value = null

        // Jamais parler et écouter en même temps : le micro doit être libre
        // pour la reconnaissance, donc la surveillance d'interruption s'arrête.
        stopBargeIn()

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

    /**
     * Réécoute aussitôt pour une réponse courte (« oui » / « non ») pendant
     * que le tour attend une confirmation. Le verrou « réponse en préparation »
     * est volontairement ignoré : c'est ce même tour qui attend, donc le
     * prochain résultat final sera intercepté comme une réponse — envoyé au
     * cerveau par le chemin normal, qui reconnaît oui/non.
     */
    fun listenForConfirmation() {
        if (_state.value == VoiceState.LISTENING) return // déjà à l'écoute
        if (!speechEngine.hasMicrophonePermission) return
        if (!speechEngine.isAvailable) return
        _partial.value = ""
        speechEngine.startListening()
    }

    /** Arrêt manuel de l'écoute (l'utilisateur a appuyé pour couper le micro). */
    fun stopListening() {
        if (_state.value == VoiceState.LISTENING) {
            speechEngine.stopListening() // ListeningStopped ramènera à IDLE
        }
    }

    /** Arrête la lecture TTS en cours (retour IDLE via le callback TTS). */
    fun stopSpeaking() {
        stopBargeIn()
        if (_state.value == VoiceState.SPEAKING) tts.stop()
    }

    /** Permission refusée côté UI : message clair, état stable, jamais de boucle de demande. */
    fun onMicrophoneDenied() {
        fail("Le microphone n'est pas autorisé. Autorise-le dans les réglages pour parler à Nexus.")
    }

    /** Annulation totale : STT + TTS + état, sans événements résiduels. */
    fun cancel() {
        _conversation.value = false
        stopBargeIn()
        speechEngine.cancelListening()
        tts.stop()
        processing = false
        silentTurns = 0
        _partial.value = ""
        _level.value = 0f
        _state.value = VoiceState.IDLE
    }

    /** À appeler à la destruction du ViewModel : aucune fuite de ressources. */
    fun release() {
        speechEngine.listener = null
        tts.onFinished = null
        cancel()
        scope.cancel()
        bargeIn.dispose()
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
                    onSilentTurn()
                    return
                }
                silentTurns = 0
                processing = true
                _state.value = VoiceState.THINKING
                // Chemin unique : le texte reconnu entre dans la conversation
                // commune exactement comme une frappe clavier.
                bridge.submit(text) { success ->
                    processing = false
                    if (success) {
                        val spoken = bridge.lastAssistantText
                        if (spoken != null) {
                            _state.value = VoiceState.SPEAKING
                            tts.speak(spoken)
                            // Si le TTS est indisponible, on ne reste pas en SPEAKING.
                            if (!tts.isSpeaking()) {
                                _state.value = VoiceState.IDLE
                                onSpeakingEnded()
                            } else {
                                startBargeIn()
                            }
                        } else {
                            _state.value = VoiceState.IDLE
                            onSpeakingEnded()
                        }
                    } else {
                        // Échec IA (réseau, quota...) : message déjà affiché
                        // dans la conversation par le ChatViewModel.
                        _state.value = VoiceState.ERROR
                        _error.value = bridge.lastError ?: "Une erreur est survenue. Réessaie."
                        _state.value = VoiceState.IDLE
                        // En conversation continue, on prévient en plus que la
                        // boucle s'arrête (sans effacer l'erreur réelle).
                        if (_conversation.value) {
                            endConversation(
                                "${_error.value} Conversation en pause : touche le micro pour reprendre.",
                            )
                        }
                    }
                }
            }

            is VoiceEvent.SttError -> {
                processing = false
                if (event.noSpeech) {
                    // Personne n'a parlé : en conversation continue on réécoute
                    // une fois, puis on rend la main (jamais de boucle d'écoute).
                    _error.value = event.userMessage
                    _state.value = VoiceState.IDLE
                    onSilentTurn()
                } else {
                    fail(event.userMessage)
                    endConversation(null)
                }
            }

            is VoiceEvent.ListeningStopped -> {
                _partial.value = ""
                _level.value = 0f
                if (_state.value == VoiceState.LISTENING) _state.value = VoiceState.IDLE
            }

            is VoiceEvent.TtsFinished -> {
                stopBargeIn()
                if (_state.value == VoiceState.SPEAKING) {
                    _state.value = VoiceState.IDLE
                    onSpeakingEnded()
                }
            }

            is VoiceEvent.TtsError -> {
                // La réponse reste visible dans la conversation ; la voix échoue
                // sans casser le flux : retour IDLE.
                stopBargeIn()
                _error.value = event.userMessage
                if (_state.value == VoiceState.SPEAKING) {
                    _state.value = VoiceState.IDLE
                    onSpeakingEnded()
                }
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

    // --- Interruption vocale (barge-in) ------------------------------------

    /**
     * Surveille le micro pendant que Nexus parle. Désactivé si le micro n'est
     * pas autorisé ou si l'appareil ne sait pas surveiller : dans ce cas, il
     * reste toujours le bouton STOP et le bouton micro.
     */
    private fun startBargeIn() {
        if (!bargeIn.isAvailable) return
        if (!speechEngine.hasMicrophonePermission) return
        bargeIn.start { onUserStartedSpeaking() }
    }

    private fun stopBargeIn() = bargeIn.stop()

    /**
     * L'utilisateur a repris la parole pendant la réponse : Nexus se tait
     * immédiatement et écoute — jamais parler et écouter en même temps.
     * Appelé sur le thread principal par le moniteur.
     */
    private fun onUserStartedSpeaking() {
        if (_state.value != VoiceState.SPEAKING) return
        // tts.stop() route l'événement de fin, ce qui libère l'état.
        tts.stop()
        if (_state.value == VoiceState.SPEAKING) _state.value = VoiceState.IDLE
        _partial.value = ""
        startListening()
    }

    /** Fin d'une réponse parlée : en conversation continue, on réécoute. */
    private fun onSpeakingEnded() {
        if (!_conversation.value) return
        scope.launch {
            kotlinx.coroutines.delay(CONVERSATION_PAUSE_MS)
            if (_conversation.value && _state.value == VoiceState.IDLE) startListening()
        }
    }

    /** Tour silencieux (rien reconnu) : une relance, puis on rend la main. */
    private fun onSilentTurn() {
        if (!_conversation.value) return
        silentTurns++
        if (silentTurns >= MAX_SILENT_TURNS) {
            endConversation(
                "Conversation terminée : je n'ai rien entendu. Touche le micro pour reprendre.",
            )
            return
        }
        onSpeakingEnded()
    }

    /** Sort de la conversation continue avec un message optionnel. */
    private fun endConversation(message: String?) {
        _conversation.value = false
        silentTurns = 0
        stopBargeIn()
        if (message != null) _error.value = message
    }

    private companion object {
        /** Petite pause avant de réécouter : évite de couper la fin du souffle. */
        const val CONVERSATION_PAUSE_MS = 350L

        /** Tours silencieux tolérés avant de sortir de la conversation continue. */
        const val MAX_SILENT_TURNS = 2
    }
}
