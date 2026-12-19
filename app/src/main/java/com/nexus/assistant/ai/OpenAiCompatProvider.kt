package com.nexus.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/**
 * Fournisseur « OpenAI-compatible » réel : un seul code pour tous les services
 * qui exposent POST /chat/completions (Groq, xAI, OpenAI, OpenRouter, Mistral,
 * DeepSeek, Cerebras, Anthropic). La clé part en en-tête
 * `Authorization: Bearer`, jamais dans le corps ni les logs.
 *
 * Deux comportements qui évitent de casser quand un service renomme ses
 * modèles : [models] est une liste de candidats essayés dans l'ordre, et le
 * modèle qui a répondu une fois est réutilisé directement ensuite. Un refus
 * « modèle inconnu / déprécié » (HTTP 400/404) fait passer au candidat suivant
 * au lieu de faire échouer la réponse.
 *
 * HTTP via HttpURLConnection : aucune dépendance lourde, mêmes règles que
 * [GeminiProvider] (timeout, réseau, quota, JSON invalide, clé absente).
 */
class OpenAiCompatProvider(
    override val id: String,
    private val baseUrl: String,
    private val models: List<String>,
    private val keyProvider: ApiKeyProvider,
    private val network: NetworkChecker? = null,
    private val timeoutMillis: Long = 30_000,
    /** Ce service sait-il lire une image (vision) ? Sinon, réponse honnête. */
    private val supportsVision: Boolean = false,
    private val http: HttpExchange? = null,
    /**
     * Température du corps de requête. null = champ omis (certains services
     * refusent toute valeur différente de 1 et répondraient 400 à chaque tour).
     */
    private val temperature: Double? = 0.7,
) : AIProvider {

    override val isAvailable: Boolean = true

    /** Modèle validé par un premier succès (évite de re-tester à chaque tour). */
    @Volatile
    private var workingModel: String? = null

    override suspend fun complete(request: AIRequest): AiResult {
        val key = keyProvider.getApiKey(id)
            ?: return AiResult.failure(AIError.MISSING_KEY, id)

        if (network?.isOnline() == false) {
            return AiResult.failure(AIError.NO_NETWORK, id)
        }
        if (request.imageBase64 != null && !supportsVision) {
            return AiResult.failure(AIError.VISION_UNSUPPORTED, id)
        }

        val candidates = buildList {
            workingModel?.let { add(it) }
            addAll(models)
        }.distinct()
        if (candidates.isEmpty()) return AiResult.failure(AIError.UNKNOWN, id)

        return withContext(Dispatchers.IO) {
            var last: AiResult = AiResult.failure(AIError.HTTP, id)
            for (model in candidates) {
                val body = buildRequestBody(request, model)
                // Reprises automatiques sur les pannes passagères (5xx, délai,
                // liaison coupée) : un jusqu'au-bout du service ne doit pas
                // faire croire que l'utilisateur est hors ligne.
                val exchange = http ?: HttpExchange { key0, body0, timeout0 ->
                    rawExchange(key0, body0, timeout0)
                }
                val wire: HttpWire? = AiRetry.withRetries(
                    // Reprises bornées par la moitié du budget du fournisseur.
                    budgetMillis = (timeoutMillis / 2).coerceAtLeast(1_500),
                    shouldRetry = { w -> w == null || AiRetry.isTransientCode(w.code) },
                    onIOException = { null },
                ) { _ ->
                    try {
                        exchange.exchange(key, body, timeoutMillis)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
                if (wire == null) {
                    return@withContext if (network?.isOnline() == false) {
                        AiResult.failure(AIError.NO_NETWORK, id)
                    } else {
                        AiResult.failure(AIError.CONNECTION_FAILED, id)
                    }
                }

                last = mapHttp(wire, model)
                if (last is AiResult.Failure && isModelRejection(wire)) continue
                if (last is AiResult.Success) workingModel = model
                return@withContext last
            }
            // Tous les modèles candidats ont été refusés par le service :
            // ce n'est ni la clé ni le réseau, c'est le modèle. Le dire
            // précisément (au lieu d'un « erreur HTTP » muet).
            if (last is AiResult.Failure && last.error == AIError.HTTP) {
                AiResult.failure(AIError.MODEL_UNAVAILABLE, id)
            } else {
                last
            }
        }
    }

    /**
     * Corps JSON de la requête. [model] est passé explicitement pour pouvoir
     * réessayer un autre candidat. La vision n'est ajoutée que si le service
     * la supporte (une image sur un modèle texte serait rejetée).
     */
    internal fun buildRequestBody(request: AIRequest, model: String): String {
        val system = request.systemPrompt
            ?: com.nexus.assistant.ai.prompts.NexusPrompts.systemPrompt
        val messages = buildList {
            add(OpenAiMessage(role = "system", content = JsonPrimitive(system)))
            request.history.forEach { turn ->
                add(
                    OpenAiMessage(
                        role = if (turn.fromUser) "user" else "assistant",
                        content = JsonPrimitive(turn.text),
                    ),
                )
            }
            add(OpenAiMessage(role = "user", content = userContent(request)))
        }
        val dto = OpenAiRequest(
            model = model,
            messages = messages,
            temperature = temperature,
            maxTokens = 1024,
        )
        return OpenAiJson.json.encodeToString(OpenAiRequest.serializer(), dto)
    }

    /** Texte seul, ou texte + image (data URL base64) si la vision est active. */
    private fun userContent(request: AIRequest): kotlinx.serialization.json.JsonElement {
        val text = JsonPrimitive(request.userMessage)
        val image = request.imageBase64?.takeIf { supportsVision } ?: return text
        val mime = request.imageMime ?: "image/jpeg"
        val parts = JsonArray(
            listOf(
                buildJsonObject {
                    put("type", JsonPrimitive("text"))
                    put("text", text)
                },
                buildJsonObject {
                    put("type", JsonPrimitive("image_url"))
                    put(
                        "image_url",
                        buildJsonObject {
                            put("url", JsonPrimitive("data:$mime;base64,$image"))
                        },
                    )
                },
            ),
        )
        return parts
    }

    /**
     * Traduit une réponse HTTP brute en résultat typé. [model] est le modèle
     * réellement demandé : il est reporté dans la réponse pour qu'un test de
     * clé puisse dire quel modèle a effectivement répondu.
     */
    internal fun mapHttp(wire: HttpWire, model: String? = null): AiResult = when {
        wire.code == 429 -> AiResult.failure(AIError.QUOTA, id)
        wire.code == 401 || wire.code == 403 -> AiResult.failure(AIError.AUTH, id)
        // 404 : le modèle demandé n'existe pas pour cette clé (la clé, elle,
        // est acceptée) — erreur de modèle, pas d'authentification.
        wire.code == 404 -> AiResult.failure(AIError.MODEL_UNAVAILABLE, id)
        wire.code !in 200..299 -> AiResult.failure(AIError.HTTP, id)
        else -> parseSuccess(wire.body, model)
    }

    /**
     * true si l'échec vient d'un modèle inconnu / retiré par le service :
     * dans ce cas, tenter le candidat suivant a du sens.
     */
    internal fun isModelRejection(wire: HttpWire): Boolean {
        if (wire.code != 400 && wire.code != 404) return false
        val message = runCatching {
            OpenAiJson.json.decodeFromString(OpenAiResponse.serializer(), wire.body)
                .error?.message.orEmpty()
        }.getOrDefault("")
        val lower = (message.ifEmpty { wire.body }).lowercase()
        if (!lower.contains("model")) return false
        return listOf(
            "not found",
            "does not exist",
            "unknown",
            "decommission",
            "deprecated",
            "no longer supported",
            "invalid model",
        ).any { lower.contains(it) }
    }

    /** Extrait le texte du premier choix ; distingue vide / invalide / erreur. */
    internal fun parseSuccess(raw: String, model: String? = null): AiResult {
        val parsed = try {
            OpenAiJson.json.decodeFromString(OpenAiResponse.serializer(), raw)
        } catch (e: SerializationException) {
            return AiResult.failure(AIError.INVALID_RESPONSE, id)
        } catch (e: IllegalArgumentException) {
            return AiResult.failure(AIError.INVALID_RESPONSE, id)
        }

        parsed.error?.let { return AiResult.failure(AIError.HTTP, id) }
        val text = parsed.choices
            ?.firstOrNull()
            ?.message
            ?.content
            ?.trim()
            .orEmpty()

        return if (text.isEmpty()) {
            AiResult.failure(AIError.EMPTY_RESPONSE, id)
        } else {
            AiResult.success(AIReply(text = text, provider = id, model = model))
        }
    }

    /** Implémentation HTTP réelle (HttpURLConnection, clé en en-tête). */
    private fun rawExchange(key: String, body: String, timeoutMillis: Long): HttpWire {
        var connection: HttpURLConnection? = null
        try {
            val url = URL("$baseUrl/chat/completions")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = timeoutMillis.toInt()
                readTimeout = timeoutMillis.toInt()
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $key")
                setRequestProperty("Accept", "application/json")
            }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val text = readStream(if (code in 200..299) connection.inputStream else connection.errorStream)
            return HttpWire(code, text)
        } finally {
            connection?.disconnect()
        }
    }

    private fun readStream(stream: java.io.InputStream?): String =
        stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
}
