package com.nexus.assistant.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexus.assistant.core.NexusBrain
import com.nexus.assistant.core.NexusContext
import com.nexus.assistant.core.NexusMessage
import com.nexus.assistant.core.NexusResponse
import com.nexus.assistant.core.NexusState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Écran de conversation : toute la logique passe par [NexusBrain].
 * Aucune chaîne de réponse n'est fabriquée ici.
 */
class ChatViewModel(
    private val brain: NexusBrain = NexusBrain(),
) : ViewModel() {

    data class UiState(
        val messages: List<NexusMessage> = listOf(
            NexusMessage(
                fromUser = false,
                text = "Nexus en ligne. Écris-moi : je reconnais maintenant tes intentions.",
            ),
        ),
        val nexusState: NexusState = NexusState.IDLE,
        /** Réponse en attente de confirmation (action sensible). */
        val pendingConfirmation: NexusResponse? = null,
        val inputEnabled: Boolean = true,
        val error: String? = null,
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val history: MutableList<NexusMessage> = _ui.value.messages.toMutableList()

    fun send(rawInput: String) {
        val input = rawInput.trim()
        if (input.isEmpty() || !_ui.value.inputEnabled) return

        addUserMessage(input)
        _ui.update { it.copy(nexusState = NexusState.THINKING, inputEnabled = false, pendingConfirmation = null) }

        viewModelScope.launch {
            val context = NexusContext(
                userInput = input,
                history = history.toList(),
                currentState = NexusState.THINKING,
            )
            val response = runCatching { brain.process(input, context) }
                .onFailure { failure -> emitError(failure) }
                .getOrNull() ?: return@launch

            emitResponse(response)
        }
    }

    /** Confirme une action sensible : exécution via le cerveau uniquement. */
    fun confirmPendingAction() {
        val pending = _ui.value.pendingConfirmation ?: return
        _ui.update { it.copy(nexusState = NexusState.EXECUTING, inputEnabled = false, pendingConfirmation = null) }
        viewModelScope.launch {
            val response = runCatching { brain.executePending(pending) }
                .onFailure { failure -> emitError(failure) }
                .getOrNull() ?: return@launch
            emitResponse(response)
        }
    }

    fun cancelPendingAction() {
        val pending = _ui.value.pendingConfirmation ?: return
        addNexusMessage("Action annulée, rien n'a été exécuté.")
        _ui.update { it.copy(nexusState = NexusState.IDLE, inputEnabled = true, pendingConfirmation = null) }
    }

    private fun emitResponse(response: NexusResponse) {
        addNexusMessage(response.text)
        _ui.update {
            it.copy(
                nexusState = response.state,
                inputEnabled = true,
                pendingConfirmation = if (response.requiresConfirmation) response else null,
            )
        }
    }

    private fun emitError(failure: Throwable) {
        addNexusMessage("Erreur interne : ${failure.message ?: "inconnue"}")
        _ui.update { it.copy(nexusState = NexusState.IDLE, inputEnabled = true, error = failure.message) }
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
