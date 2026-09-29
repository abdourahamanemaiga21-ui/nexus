package com.nexus.assistant.voice

/**
 * Pont entre la session vocale et la conversation existante : implémenté par
 * [com.nexus.assistant.ui.ChatViewModel] pour que la voix emprunte exactement
 * le même chemin que le texte (même historique, même cerveau, même
 * anti-concurrence). Aucun appel IA direct depuis la voix.
 */
interface VoiceChatBridge {
    /**
     * Soumet le texte reconnu à la conversation commune, comme une frappe
     * clavier validée. [callback] est invoqué exactement une fois :
     *  - true  : une réponse Nexus est disponible ([lastAssistantText])
     *  - false : échec (message déjà affiché dans la conversation, [lastError])
     */
    fun submit(text: String, callback: (success: Boolean) -> Unit)

    /** Dernier texte de l'assistant (pour lecture TTS), null si absent. */
    val lastAssistantText: String?

    /** Dernier message d'erreur lisible, null si aucun. */
    val lastError: String?
}
