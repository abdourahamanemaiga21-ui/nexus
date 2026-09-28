package com.nexus.assistant.ai

import com.nexus.assistant.core.NexusContext

/**
 * Passerelle entre le cerveau Nexus (core/) et la couche IA (ai/).
 * Traduit un NexusContext en requête neutralisée, en filtrant : jamais
 * toutes les données disponibles ne partent vers le réseau.
 *
 * L'historique est borné (par défaut 8 derniers tours) et la mémoire
 * permanente de Phase L pourra fournir un contexte riche ici sans toucher
 * ni au cerveau ni aux fournisseurs.
 */
object ContextBridge {

    /** Nombre de tours d'historique max transmis à l'IA. */
    private const val MAX_HISTORY_TURNS = 8

    fun toAIRequest(context: NexusContext, maxHistoryTurns: Int = MAX_HISTORY_TURNS): AIRequest =
        AIRequest(
            userMessage = context.userInput.trim(),
            history = context.recentMessages(maxHistoryTurns).map { turn ->
                AIRequest.Turn(fromUser = turn.fromUser, text = turn.text)
            },
            nexusStateLabel = context.currentState.name,
            sessionHint = context.sessionId,
        )
}
