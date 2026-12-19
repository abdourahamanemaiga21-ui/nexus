package com.nexus.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/**
 * Échange HTTP brut, isolé pour la testabilité : entrée (clé, corps JSON,
 * timeout), sortie (code + texte). Les tests injectent un échange factice :
 * aucun test n'appelle le vrai réseau. La clé n'est jamais loggée ni
 * incluse dans le corps.
 */
fun interface HttpExchange {
    fun exchange(key: String, body: String, timeoutMillis: Long): HttpWire
}

/** Réponse HTTP brute d'un fournisseur, sans aucune donnée de clé. */
data class HttpWire(val code: Int, val body: String)

/**
 * Fournisseur Gemini réellement implémenté : appel HTTP POST à
 * https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent
 * avec la clé en en-tête x-goog-api-key (jamais dans l'URL ni dans le corps).
 *
 * HTTP via HttpURLConnection : aucun client lourd, conforme à la contrainte
 * « pas de dépendance inutilement lourde ». Toutes les échappatoires d'erreur
 * demandées sont mappées vers [AIError] : clé absente, réseau, timeout,
 * HTTP 4xx/5xx, quota, réponse vide, JSON invalide.
 */
class GeminiProvider(
    private val keyProvider: ApiKeyProvider,
    private val network: NetworkChecker? = null,
    private val timeoutMillis: Long = 30_000,
    // gemini-2.5-flash n'est plus disponible pour les nouveaux comptes API ;
    // flash-lite-latest est le plus rapide mesure (1,4 s vs 3,3 s pour 3.8) ;
    // 3.8-flash reste monté en repli par AIManager via MainActivity.
    private val model: String = "gemini-flash-lite-latest",
    private val http: HttpExchange? = null,
) : AIProvider {

    override val id: String = "gemini"
    override val isAvailable: Boolean = true

    override suspend fun complete(request: AIRequest): AiResult {
        val key = keyProvider.getApiKey(id)
            ?: return AiResult.failure(AIError.MISSING_KEY, id)

        if (network?.isOnline() == false) {
            return AiResult.failure(AIError.NO_NETWORK, id)
        }

        val body = buildRequestBody(request)
        return withContext(Dispatchers.IO) {
            // Deux reprises automatiques sur les pannes passagères (5xx,
            // connexion coupée, délai) AVANT de conclure quoi que ce soit :
            // c'est ce qui évite le faux « IA hors ligne ».
            AiRetry.withRetries(
                // Les reprises tiennent dans la moitié du budget du fournisseur :
                // au-delà, c'est l'orchestrateur qui bascule sur un autre moteur.
                budgetMillis = (timeoutMillis / 2).coerceAtLeast(1_500),
                shouldRetry = { wire -> wire == null || AiRetry.isTransientCode(wire.code) },
                onIOException = { null },
            ) { _ ->
                val exchange = http
                    ?: HttpExchange { key0, body0, timeout0 -> rawExchange(key0, body0, timeout0) }
                try {
                    exchange.exchange(key, body, timeoutMillis)
                } catch (e: SocketTimeoutException) {
                    null
                } catch (e: UnknownHostException) {
                    null
                } catch (e: IOException) {
                    null
                } catch (e: Exception) {
                    null
                }
            }.let { wire ->
                when {
                    wire != null -> mapHttp(wire)
                    // Le service n'a pas répondu : « hors ligne » UNIQUEMENT si
                    // le réseau est vraiment absent. Sinon, c'est le service
                    // qui est injoignable — jamais la connexion de l'utilisateur.
                    network?.isOnline() == false -> AiResult.failure(AIError.NO_NETWORK, id)
                    else -> AiResult.failure(AIError.CONNECTION_FAILED, id)
                }
            }
        }
    }

    /** Construit le JSON de requête à partir du modèle neutralisé. */
    internal fun buildRequestBody(request: AIRequest): String {
        val imagePart: GeminiPart? = request.imageBase64?.let { data ->
            GeminiPart(
                inlineData = GeminiInlineData(
                    mimeType = request.imageMime ?: "image/jpeg",
                    data = data,
                ),
            )
        }
        val contents = buildList {
            request.history.forEach { turn ->
                add(GeminiContent(role = if (turn.fromUser) "user" else "model", parts = listOf(GeminiPart(text = turn.text))))
            }
            val userParts = buildList {
                request.imageBase64?.let { add(imagePart!!) }
                add(GeminiPart(text = request.userMessage))
            }
            add(GeminiContent(role = "user", parts = userParts))
        }
        val systemText = request.systemPrompt
            ?: com.nexus.assistant.ai.prompts.NexusPrompts.systemPrompt
        val dto = GeminiRequest(
            contents = contents,
            systemInstruction = GeminiContent(
                role = null,
                parts = listOf(GeminiPart(text = systemText)),
            ),
            generationConfig = GeminiGenerationConfig(temperature = 0.7, maxOutputTokens = 1024),
        )
        return GeminiJson.json.encodeToString(GeminiRequest.serializer(), dto)
    }

    /** Traduit une réponse HTTP brute en résultat typé. */
    internal fun mapHttp(wire: HttpWire): AiResult = when {
        wire.code == 429 -> AiResult.failure(AIError.QUOTA, id)
        wire.code == 401 || wire.code == 403 -> AiResult.failure(AIError.AUTH, id)
        // 404 = modèle inconnu pour cette clé : la clé est bonne, le modèle
        // non. Le dire précisément évite de renvoyer l'utilisateur vérifier
        // une clé qui n'a rien de cassé.
        wire.code == 404 -> AiResult.failure(AIError.MODEL_UNAVAILABLE, id)
        wire.code !in 200..299 -> AiResult.failure(AIError.HTTP, id)
        else -> parseSuccess(wire.body)
    }

    /** Extrait le texte du premier candidat ; distingue vide / invalide / bloqué. */
    internal fun parseSuccess(raw: String): AiResult {
        val parsed = try {
            GeminiJson.json.decodeFromString(GeminiResponse.serializer(), raw)
        } catch (e: SerializationException) {
            return AiResult.failure(AIError.INVALID_RESPONSE, id)
        } catch (e: IllegalArgumentException) {
            return AiResult.failure(AIError.INVALID_RESPONSE, id)
        }

        parsed.error?.let { return AiResult.failure(AIError.HTTP, id) }
        parsed.promptFeedback?.blockReason?.let { return AiResult.failure(AIError.EMPTY_RESPONSE, id) }

        val text = parsed.candidates
            ?.firstOrNull()
            ?.content
            ?.parts
            ?.mapNotNull { part -> part.text?.takeIf { it.isNotBlank() } }
            ?.joinToString(separator = "")
            ?.trim()
            .orEmpty()

        return if (text.isEmpty()) {
            AiResult.failure(AIError.EMPTY_RESPONSE, id)
        } else {
            AiResult.success(AIReply(text = text, provider = id, model = model))
        }
    }

    /** Implémentation HTTP réelle (HttpURLConnection, pas de client lourd). */
    private fun rawExchange(key: String, body: String, timeoutMillis: Long): HttpWire {
        var connection: HttpURLConnection? = null
        try {
            val url = URL("$BASE_URL/models/$model:generateContent")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = timeoutMillis.toInt()
                readTimeout = timeoutMillis.toInt()
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", key)
                setRequestProperty("Accept", "application/json")
            }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = connection.responseCode
            val responseText = readStream(
                if (code in 200..299) connection.inputStream else connection.errorStream
            )
            return HttpWire(code, responseText)
        } finally {
            connection?.disconnect()
        }
    }

    private fun readStream(stream: java.io.InputStream?): String =
        stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""

    private companion object {
        const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    }
}
