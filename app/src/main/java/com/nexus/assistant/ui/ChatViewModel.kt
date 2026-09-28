package com.nexus.assistant.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexus.assistant.core.NexusBrain
import com.nexus.assistant.core.NexusContext
import com.nexus.assistant.core.NexusCortex
import com.nexus.assistant.core.NexusMessage
import com.nexus.assistant.core.NexusResponse
import com.nexus.assistant.core.NexusState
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
 */
class ChatViewModel(
    private val brain: NexusCortex = NexusBrain(),
) : ViewModel() {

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
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    /** Historique couplé à l'UI : source unique, jamais dupliqué. */
    private val history: MutableList<NexusMessage> = _ui.value.messages.toMutableList()

    /** Traitement en cours (envoi ou exécution) : un seul à la fois. */
    private var currentJob: Job? = null

    fun send(rawInput: String) {
        val input = rawInput.trim()
        if (input.isEmpty() || _ui.value.busy) return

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
            )
        }
        addNexusMessage("Requête annulée.")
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
        _ui.update { it.copy(nexusState = NexusState.IDLE, busy = false, pendingConfirmation = null) }
    }

    private fun emitResponse(response: NexusResponse) {
        currentJob = null
        addNexusMessage(response.text)
        val shownState = if (response.state == NexusState.SPEAKING) NexusState.IDLE else response.state
        _ui.update {
            it.copy(
                nexusState = shownState,
                busy = false,
                inputEnabled = true,
                pendingConfirmation = if (response.requiresConfirmation) response else null,
            )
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
}
