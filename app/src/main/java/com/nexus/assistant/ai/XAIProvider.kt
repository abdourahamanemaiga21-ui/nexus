package com.nexus.assistant.ai

/**
 * Fournisseur xAI NON implémenté (réservé à une phase ultérieure).
 * Il se déclare indisponible et refuse tout appel : il ne prétend
 * jamais fonctionner, même honnêteté que les outils indisponibles.
 */
class XAIProvider : AIProvider {
    override val id: String = "xai"
    override val isAvailable: Boolean = false

    override suspend fun complete(request: AIRequest): AiResult =
        AiResult.failure(AIError.UNKNOWN, id)
}
