package com.nexus.assistant.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * Modèles JSON de l'API « OpenAI-compatible » (/chat/completions), utilisée
 * par Groq et xAI. La clé ne figure JAMAIS dans le corps : elle transite par
 * l'en-tête `Authorization: Bearer …`.
 *
 * `content` d'un message est un [JsonElement] : une simple chaîne pour un
 * message texte, ou un tableau de parties (texte + image) pour la vision.
 */
object OpenAiJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
}

@Serializable
data class OpenAiRequest(
    val model: String,
    val messages: List<OpenAiMessage>,
    /**
     * null = champ omis du corps. Certains services (Claude 4.7+) refusent
     * une température différente de 1 et répondraient 400 sur chaque tour.
     */
    val temperature: Double? = 0.7,
    @SerialName("max_tokens") val maxTokens: Int = 1024,
)

@Serializable
data class OpenAiMessage(
    val role: String,
    val content: JsonElement,
)

@Serializable
data class OpenAiResponse(
    val choices: List<OpenAiChoice>? = null,
    val error: OpenAiError? = null,
)

@Serializable
data class OpenAiChoice(
    val message: OpenAiMessageOut? = null,
    @SerialName("finish_reason") val finishReason: String? = null,
)

@Serializable
data class OpenAiMessageOut(
    val role: String? = null,
    val content: String? = null,
)

@Serializable
data class OpenAiError(
    val message: String? = null,
    val type: String? = null,
    val code: String? = null,
)
