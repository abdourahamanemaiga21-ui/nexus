package com.nexus.assistant.ai

/**
 * Fournisseur Groq NON implémenté (réservé à une phase ultérieure).
 * Il se déclare indisponible et refuse tout appel : il ne prétend
 * jamais fonctionner, même honnêteté que les outils indisponibles.
 */
class GroqProvider : AIProvider {
    override val id: String = "groq"
    override val isAvailable: Boolean = false

    override suspend fun complete(request: AIRequest): AiResult =
        AiResult.failure(AIError.UNKNOWN, id)
}
