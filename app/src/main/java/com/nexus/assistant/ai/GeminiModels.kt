package com.nexus.assistant.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Modèles JSON de l'API Gemini (generateContent). Dérivés de la référence
 * officielle v1beta : contents[].parts[].text, systemInstruction,
 * generationConfig, error.status/message. La clé API ne figure JAMAIS dans
 * le corps : elle transite par l'en-tête x-goog-api-key.
 */
object GeminiJson {
    /** ignoreUnknownKeys : l'API ajoute des champs sans casser les vieux clients. */
    val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
}

@Serializable
data class GeminiRequest(
    val contents: List<GeminiContent>,
    @SerialName("systemInstruction") val systemInstruction: GeminiContent? = null,
    @SerialName("generationConfig") val generationConfig: GeminiGenerationConfig? = null,
)

@Serializable
data class GeminiContent(
    val role: String? = null,
    val parts: List<GeminiPart>,
)

@Serializable
data class GeminiPart(val text: String)

@Serializable
data class GeminiGenerationConfig(
    val temperature: Double? = null,
    @SerialName("maxOutputTokens") val maxOutputTokens: Int? = null,
)

@Serializable
data class GeminiResponse(
    val candidates: List<GeminiCandidate>? = null,
    @SerialName("promptFeedback") val promptFeedback: GeminiPromptFeedback? = null,
    val error: GeminiErrorBody? = null,
)

@Serializable
data class GeminiCandidate(
    val content: GeminiContent? = null,
    @SerialName("finishReason") val finishReason: String? = null,
)

@Serializable
data class GeminiPromptFeedback(
    @SerialName("blockReason") val blockReason: String? = null,
)

@Serializable
data class GeminiErrorBody(
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null,
)
