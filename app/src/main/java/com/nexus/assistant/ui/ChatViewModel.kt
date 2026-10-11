package com.nexus.assistant.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexus.assistant.core.NexusBrain
import com.nexus.assistant.core.NexusContext
import com.nexus.assistant.core.NexusCortex
import com.nexus.assistant.core.NexusMessage
import com.nexus.assistant.core.NexusResponse
import com.nexus.assistant.core.NexusState
import com.nexus.assistant.voice.SpeechEngine
import com.nexus.assistant.voice.TTSManager
import com.nexus.assistant.voice.VoiceChatBridge
import com.nexus.assistant.voice.VoiceSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Écran de conversation : toute la logique passe par [NexusBrain].
 * Aucune chaîne de réponse n'est fabriquée ici.
 *
 * Cycle d'états : IDLE → THINKING → (SPEAKING/EXECUTING) → IDLE, avec ERROR
 * en cas d'échec — jamais de THINKING éternel : [send] est bloqué tant qu'une
 * requête est en cours, et [cancel] rétablit toujours un état stable.
 *
 * Concurrence (stratégie Phase F) : un seul traitement à la fois — envoyer
 * pendant une requête est refusé (le champ reste actif pour rédiger, le
 * bouton n'émet rien). Les réponses ne peuvent donc jamais se mélanger.
 * L'historique est couplé à l'UI : toute recomposition Compose le conserve
 * (le ViewModel survit à l'Activity). La persistance Phase L se branchera
 * ici sans changer le contrat.
 *
 * Phase G — voix : [ChatViewModel] implémente [VoiceChatBridge], la session
 * vocale soumet donc le texte reconnu via exactement le même [send] que le
 * clavier (même historique, même cerveau, même anti-concurrence). La session
 * est optionnelle (null en tests sans voix) et libérée dans [onCleared].
 */
class ChatViewModel(
    private val brain: NexusCortex = NexusBrain(),
    speechEngine: SpeechEngine? = null,
    tts: TTSManager? = null,
) : ViewModel(), VoiceChatBridge {

    data class UiState(
        val messages: List<NexusMessage> = listOf(
            NexusMessage(
                fromUser = false,
                text = "Nexus en ligne. Écris-moi : je gère tes demandes locales et tes questions.",
            ),
        ),
        val nexusState: NexusState = NexusState.IDLE,
        /** Réponse en attente de confirmation (action sensible). */
        val pendingConfirmation: NexusResponse? = null,
        /**
         * Champ toujours éditable ; le traitement est gardé par [busy].
         * Conservé pour compat UI (boutons Activer/Désactiver selon l'état).
         */
        val inputEnabled: Boolean = true,
        /** true pendant un traitement : tout nouvel envoi est refusé. */
        val busy: Boolean = false,
        /** Dernière erreur interne (message sanitizé), hors conversation. */
        val error: String? = null,
        /**
         * Permission runtime manquante signalée par un outil Phase H :
         * la UI peut proposer d'ouvrir les réglages de l'application.
         */
        val permissionNeeded: String? = null,
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    /** Historique couplé à l'UI : source unique, jamais dupliqué. */
    private val history: MutableList<NexusMessage> = _ui.value.messages.toMutableList()

    /** Traitement en cours (envoi ou exécution) : un seul à la fois. */
    private var currentJob: Job? = null

    /**
     * Session vocale (Phase G) : créée seulement si moteurs fournis —
     * les tests sans voix passent un seul paramètre et n'importent rien d'Android.
     */
    val voice: VoiceSession? = speechEngine?.let { engine ->
        tts?.let { manager -> VoiceSession(engine, manager, this) }
    }

    // Flux vocaux exposés à l'UI (neutres si session absente en tests).
    val voiceState: kotlinx.coroutines.flow.StateFlow<com.nexus.assistant.voice.VoiceState> =
        voice?.state ?: MutableStateFlow(com.nexus.assistant.voice.VoiceState.IDLE)
    val voicePartial: kotlinx.coroutines.flow.StateFlow<String> =
        voice?.partial ?: MutableStateFlow("")
    val voiceError: kotlinx.coroutines.flow.StateFlow<String?> =
        voice?.error ?: MutableStateFlow(null)

    // --- Pont voix → conversation (VoiceChatBridge) -------------------------

    private var pendingVoiceCallback: ((Boolean) -> Unit)? = null
    private var voiceReplyText: String? = null
    private var voiceErrorText: String? = null

    override val lastAssistantText: String?
        get() = voiceReplyText

    override val lastError: String?
        get() = voiceErrorText

    /**
     * Soumission vocale : le texte reconnu suit exactement le chemin clavier.
     * Le callback est garanti invoqué exactement une fois, quel que soit
     * l'issue (réponse, échec, annulation, envoi refusé) — la session vocale
     * ne peut jamais rester bloquée en THINKING.
     */
    override fun submit(text: String, callback: (Boolean) -> Unit) {
        pendingVoiceCallback = callback
        voiceReplyText = null
        voiceErrorText = null
        send(text)
    }

    /** Termine la soumission vocale (callback unique, champs déjà renseignés). */
    private fun completeVoice(success: Boolean) {
        val callback = pendingVoiceCallback ?: return
        pendingVoiceCallback = null
        callback(success)
    }

    /**
     * Phase H : « Oui » / « Non » (texte ou voix) pendant une confirmation
     * pilotent le mécanisme Phase D existant — aucun nouveau système. Toute
     * autre entrée annule implicitement la demande en attente : la question
     * resterait sinon sans réponse cohérente dans la conversation.
     */
    private fun confirmationAnswerOrNull(input: String): Boolean? {
        if (_ui.value.pendingConfirmation == null) return null
        val normalized = input
            .lowercase()
            .removePrefix("nexus")
            .trim()
            .trim('!', '.', ',', '?', ' ')
        val yes = listOf("oui", "ouais", "yes", "confirme", "confirmes", "vas-y", "vas y", "go", "d'accord", "daccord", "ok")
        val no = listOf("non", "no", "annule", "annules", "stop", "refuse", "pas maintenant")
        return when {
            normalized in yes -> true
            normalized in no -> false
            else -> null // entrée quelconque : traitée normalement (annule la demande)
        }
    }

    fun send(rawInput: String) {
        val input = rawInput.trim()
        if (input.isEmpty() || _ui.value.busy) {
            // Comportement texte inchangé (no-op) ; la voix, elle, doit toujours
            // recevoir sa réponse pour ne pas rester bloquée.
            if (input.isEmpty()) {
                voiceErrorText = "Texte vide."
                completeVoice(false)
            } else if (_ui.value.busy) {
                voiceErrorText = "Une requête est déjà en cours."
                completeVoice(false)
            }
            return
        }

        // Phase H : réponse directe à une confirmation en attente (voix ou texte).
        when (confirmationAnswerOrNull(input)) {
            true -> {
                addUserMessage(input)
                confirmPendingAction()
                return
            }
            false -> {
                addUserMessage(input)
                cancelPendingAction()
                return
            }
            null -> Unit // pas de confirmation en attente (ou réponse non oui/non)
        }

        // Historique SANS le message courant : l'entrée part dans userInput,
        // le reste part dans history (évite le doublon côté IA).
        val context = NexusContext(
            userInput = input,
            history = history.toList(),
            currentState = NexusState.THINKING,
        )
        addUserMessage(input)
        _ui.update { it.copy(nexusState = NexusState.THINKING, busy = true, pendingConfirmation = null) }
        currentJob = viewModelScope.launch {
            val response = runCatching { brain.process(input, context) }
                .onFailure { failure -> emitFailure(failure) }
                .getOrNull() ?: return@launch

            emitResponse(response)
        }
    }

    /**
     * Annule la requête en cours (IA ou exécution). Sans crash : l'annulation
     * est relâchée, l'état revient à IDLE et un message lisible est affiché.
     */
    fun cancel() {
        val job = currentJob ?: return
        job.cancel()
        currentJob = null
        _ui.update {
            it.copy(
                nexusState = NexusState.IDLE,
                busy = false,
                inputEnabled = true,
                pendingConfirmation = null,
                permissionNeeded = null,
            )
        }
        addNexusMessage("Requête annulée.")
        voiceErrorText = "Requête annulée."
        completeVoice(false)
    }

    /** Confirme une action sensible : exécution via le cerveau uniquement. */
    fun confirmPendingAction() {
        val pending = _ui.value.pendingConfirmation ?: return
        if (_ui.value.busy) return
        _ui.update { it.copy(nexusState = NexusState.EXECUTING, busy = true, pendingConfirmation = null) }
        currentJob = viewModelScope.launch {
            val response = runCatching { brain.executePending(pending) }
                .onFailure { failure -> emitFailure(failure) }
                .getOrNull() ?: return@launch

            emitResponse(response)
        }
    }

    fun cancelPendingAction() {
        val pending = _ui.value.pendingConfirmation ?: return
        addNexusMessage("Action annulée, rien n'a été exécuté.")
        _ui.update {
            it.copy(nexusState = NexusState.IDLE, busy = false, pendingConfirmation = null, permissionNeeded = null)
        }
    }

    /**
     * Phase H : réponse de l'utilisateur à la demande runtime d'une permission
     * signalée par un outil. Refus → message clair, réglages proposés via la
     * barre UI ; accord → l'utilisateur relance simplement sa demande.
     */
    fun onPermissionResult(permission: String, granted: Boolean) {
        _ui.update { it.copy(permissionNeeded = null) }
        if (!granted) {
            addNexusMessage(
                "D'accord, je n'utiliserai pas cette permission. Tu pourras l'accorder depuis les réglages si tu changes d'avis.",
            )
        }
    }

    /** Ferme la barre de permission sans action. */
    fun dismissPermission() {
        _ui.update { it.copy(permissionNeeded = null) }
    }

    private fun emitResponse(response: NexusResponse) {
        currentJob = null
        // Une réponse d'erreur sans texte lisible ne crée jamais de bulle vide.
        val display = response.text.ifBlank { "Une erreur est survenue. Réessaie." }
        addNexusMessage(display)
        val shownState = if (response.state == NexusState.SPEAKING) NexusState.IDLE else response.state
        _ui.update {
            it.copy(
                nexusState = shownState,
                busy = false,
                inputEnabled = true,
                pendingConfirmation = if (response.requiresConfirmation) response else null,
                permissionNeeded = response.permissionNeeded,
            )
        }
        // Voix : une vraie réponse sera lue ; une erreur (ou un texte vide)
        // n'est jamais envoyée au TTS — la session reçoit false + le message.
        if (pendingVoiceCallback != null) {
            if (response.isError || response.text.isBlank()) {
                voiceErrorText = display
                completeVoice(false)
            } else {
                voiceReplyText = response.text
                completeVoice(true)
            }
        }
    }

    /**
     * Échec sortant du cerveau (bug, régression) : message générique affiché,
     * détail technique conservé uniquement dans [UiState.error] — jamais une
     * stack trace ni un message d'exception brut dans la conversation.
     */
    private fun emitFailure(failure: Throwable) {
        currentJob = null
        if (failure is CancellationException) return // annulation : déjà gérée
        addNexusMessage("Une erreur interne est survenue. Réessaie.")
        _ui.update {
            it.copy(
                nexusState = NexusState.ERROR,
                busy = false,
                inputEnabled = true,
                error = failure.message ?: "inconnue",
            )
        }
        voiceErrorText = "Une erreur interne est survenue. Réessaie."
        completeVoice(false)
    }

    private fun addUserMessage(text: String) {
        val message = NexusMessage(fromUser = true, text = text)
        history.add(message)
        _ui.update { it.copy(messages = it.messages + message) }
    }

    private fun addNexusMessage(text: String) {
        val message = NexusMessage(fromUser = false, text = text)
        history.add(message)
        _ui.update { it.copy(messages = it.messages + message) }
    }

    /**
     * Destruction du ViewModel : la session vocale (STT + TTS) est libérée —
     * aucune fuite de ressources ni de callback résiduel.
     */
    override fun onCleared() {
        voice?.release()
        pendingVoiceCallback = null
        super.onCleared()
    }
}
