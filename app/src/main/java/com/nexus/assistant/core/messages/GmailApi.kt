package com.nexus.assistant.core.messages

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Accès à l'API Gmail officielle — partie PURE (aucun réseau ici).
 *
 * La méthode imposée pour les e-mails est l'API Gmail en arrière-plan avec
 * OAuth : Nexus ne lit pas l'application Gmail à l'écran, il interroge l'API
 * `users.messages` avec le jeton de l'utilisateur. Ce fichier construit les
 * requêtes et relit les réponses ; l'appel HTTP réel est fait côté Android
 * ([com.nexus.assistant.android.AndroidGmailReader]).
 *
 * Tout est testable en JVM sur de vrais extraits de réponses Gmail.
 */
object GmailApi {

    /** Point d'entrée de l'API. */
    const val BASE = "https://gmail.googleapis.com/gmail/v1/users/me"

    /** Endpoint OAuth (échange de code et rafraîchissement de jeton). */
    const val TOKEN_URL = "https://oauth2.googleapis.com/token"

    const val AUTHORIZE_URL = "https://accounts.google.com/o/oauth2/v2/auth"

    /** Portée minimale : lire, envoyer, et modifier l'état « lu ». */
    const val SCOPE = "https://www.googleapis.com/auth/gmail.modify"

    /**
     * Requête Gmail des messages reçus aujourd'hui, non supprimés :
     * « after:<epoch secondes> in:inbox -in:chat ».
     */
    fun todayQuery(nowMillis: Long, zone: ZoneId): String {
        val start = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
            .atStartOfDay(zone).toInstant().epochSecond
        return "after:$start in:inbox -in:chat"
    }

    /** Requête des messages d'une plage de jours (aujourd'hui par défaut). */
    fun queryBetween(fromMillis: Long, zone: ZoneId, extra: String = "in:inbox"): String {
        val start = Instant.ofEpochMilli(fromMillis).atZone(zone)
        val label = "${start.year}/${start.monthValue.toString().padStart(2, '0')}/" +
            start.dayOfMonth.toString().padStart(2, '0')
        return "after:$label $extra"
    }

    /** URL de listing (identifiants des messages). */
    fun listUrl(query: String, maxResults: Int = 25): String =
        "$BASE/messages?q=${enc(query)}&maxResults=$maxResults"

    /** URL d'un message au format complet (en-têtes + corps). */
    fun messageUrl(id: String): String = "$BASE/messages/${enc(id)}?format=full"

    /** URL d'envoi (message brut RFC 822 encodé base64url). */
    fun sendUrl(): String = "$BASE/messages/send"

    // --- Relecture des réponses ----------------------------------------------------

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Identifiants des messages d'une réponse `users.messages.list`. */
    fun parseMessageIds(body: String): List<String> = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val array = root["messages"] as? JsonArray ?: return emptyList()
        array.mapNotNull { element ->
            element.jsonObject["id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        }
    }.getOrDefault(emptyList())

    /**
     * Transforme un message Gmail (`format=full`) en [IncomingMessage].
     * Retourne null si l'essentiel manque : jamais de message inventé.
     */
    fun parseMessage(
        body: String,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): IncomingMessage? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val id = root["id"]?.jsonPrimitive?.content ?: return null
        val threadId = root["threadId"]?.jsonPrimitive?.content
        val payload = root["payload"]?.jsonObject
        val headers = payload?.get("headers") as? JsonArray

        fun header(name: String): String? = headers?.firstOrNull { element ->
            element.jsonObject["name"]?.jsonPrimitive?.content?.equals(name, ignoreCase = true) == true
        }?.jsonObject?.get("value")?.jsonPrimitive?.content

        val from = header("From") ?: return null
        val sender = from.substringBefore('<').trim().trim('"').ifBlank { from }
        val address = Regex("""<([^>]+)>""").find(from)?.groupValues?.get(1)
            ?: from.takeIf { it.contains('@') }?.trim()
        val subject = header("Subject")?.takeIf { it.isNotBlank() }?.let { "« $it »" }
        val dateMillis = maxOf(
            root["internalDate"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L,
            header("Date")?.let { parseMailDate(it) } ?: 0L,
        ).takeIf { it > 0L } ?: nowMillis

        // Seuls les messages du jour courant sont retenus : la demande porte
        // explicitement sur « aujourd'hui ».
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        if (Instant.ofEpochMilli(dateMillis).atZone(zone).toLocalDate() != today) return null

        val text = extractText(payload).ifBlank {
            root["snippet"]?.jsonPrimitive?.content.orEmpty()
        }
        val line = listOfNotNull(subject, text.take(400)).joinToString(" — ").trim()
        if (line.isEmpty()) return null

        return IncomingMessage(
            id = "mail:$id",
            channel = MessageChannel.EMAIL,
            sender = sender,
            replyTo = address,
            timestamp = dateMillis,
            body = line,
            conversation = threadId,
        )
    }

    /** Corps texte d'un message : parcours récursif des parties MIME. */
    private fun extractText(payload: JsonObject?): String {
        if (payload == null) return ""
        val mime = payload["mimeType"]?.jsonPrimitive?.content.orEmpty()
        val data = payload["body"]?.jsonObject?.get("data")?.jsonPrimitive?.content
        if (data != null && (mime.startsWith("text/plain") || mime.isEmpty())) {
            decodeBase64Url(data).takeIf { it.isNotBlank() }?.let { return it }
        }
        val parts = payload["parts"] as? JsonArray
        if (parts != null) {
            // Le texte brut d'abord, le HTML seulement en dernier recours.
            for (part in parts) {
                val candidate = part.jsonObject
                val candidateMime = candidate["mimeType"]?.jsonPrimitive?.content.orEmpty()
                if (candidateMime.startsWith("text/plain")) {
                    val inner = extractText(candidate)
                    if (inner.isNotBlank()) return inner
                }
            }
            for (part in parts) {
                val inner = extractText(part.jsonObject)
                if (inner.isNotBlank()) return stripHtml(inner)
            }
        }
        return ""
    }

    /** HTML résiduel → texte lisible (sans balises ni entités). */
    fun stripHtml(text: String): String =
        text.replace(Regex("""(?is)<(script|style)[^>]*>.*?</\1>"""), " ")
            .replace(Regex("""<[^>]+>"""), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()

    /** Décode le base64url des corps Gmail (padding absent inclus). */
    fun decodeBase64Url(data: String): String = runCatching {
        val normalized = data.replace('-', '+').replace('_', '/')
        val padded = normalized + "=".repeat((4 - normalized.length % 4) % 4)
        String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
    }.getOrDefault("")

    /** Encode un message RFC 822 en base64url pour `messages.send`. */
    fun encodeRaw(rfc822: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(rfc822.toByteArray(Charsets.UTF_8))

    /**
     * Corps JSON de `messages.send` : message brut complet, encodé
     * base64url, avec le fil d'origine pour que la réponse reste dans la
     * conversation.
     */
    fun buildSendBody(to: String, subject: String, body: String, threadId: String? = null): String {
        val rfc822 = buildString {
            append("To: ").append(to).append("\r\n")
            append("Subject: ").append(subject.ifBlank { "Re:" }).append("\r\n")
            append("Content-Type: text/plain; charset=UTF-8\r\n")
            append("\r\n")
            append(body)
        }
        val raw = encodeRaw(rfc822)
        return buildString {
            append("{")
            append("\"raw\":\"").append(raw).append("\"")
            if (!threadId.isNullOrBlank()) {
                append(",\"threadId\":\"").append(escape(threadId)).append("\"")
            }
            append("}")
        }
    }

    /** `access_token` d'une réponse OAuth, ou null. */
    fun parseAccessToken(body: String): String? = jsonField(body, "access_token")

    /** `refresh_token` d'une réponse OAuth, ou null. */
    fun parseRefreshToken(body: String): String? = jsonField(body, "refresh_token")

    /** Message d'erreur OAuth lisible (« invalid_grant »…), ou null. */
    fun parseError(body: String): String? = jsonField(body, "error_description")
        ?: jsonField(body, "error")

    private fun jsonField(body: String, name: String): String? = runCatching {
        json.parseToJsonElement(body).jsonObject[name]?.jsonPrimitive?.content
            ?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** URL d'autorisation OAuth 2.0 avec PKCE (aucun secret dans l'app). */
    fun authorizeUrl(
        clientId: String,
        redirectUri: String,
        codeChallenge: String,
        state: String,
    ): String = buildString {
        append(AUTHORIZE_URL)
        append("?client_id=").append(enc(clientId))
        append("&redirect_uri=").append(enc(redirectUri))
        append("&response_type=code")
        append("&scope=").append(enc(SCOPE))
        append("&access_type=offline")
        append("&prompt=consent")
        append("&code_challenge=").append(enc(codeChallenge))
        append("&code_challenge_method=S256")
        append("&state=").append(enc(state))
    }

    /** Corps de la requête d'échange de code (OAuth 2.0 PKCE). */
    fun codeExchangeBody(
        clientId: String,
        code: String,
        redirectUri: String,
        codeVerifier: String,
    ): String = formFields(
        "client_id" to clientId,
        "code" to code,
        "code_verifier" to codeVerifier,
        "grant_type" to "authorization_code",
        "redirect_uri" to redirectUri,
    )

    /** Corps du rafraîchissement de jeton (lecture en arrière-plan). */
    fun refreshBody(clientId: String, refreshToken: String): String = formFields(
        "client_id" to clientId,
        "refresh_token" to refreshToken,
        "grant_type" to "refresh_token",
    )

    private fun formFields(vararg pairs: Pair<String, String>): String =
        pairs.joinToString("&") { (key, value) -> "$key=${enc(value)}" }

    private fun escape(text: String): String =
        text.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun enc(text: String): String =
        java.net.URLEncoder.encode(text, "UTF-8")

    /** Date d'un en-tête `Date:` (RFC 822/1123), en millisecondes. */
    fun parseMailDate(raw: String): Long? {
        val patterns = listOf(
            "EEE, d MMM yyyy HH:mm:ss Z",
            "EEE, d MMM yyyy HH:mm:ss z",
            "d MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss Z",
        )
        val cleaned = raw.replace(Regex("""\s+\([^)]*\)"""), "").trim()
        for (pattern in patterns) {
            val parsed = runCatching {
                java.text.SimpleDateFormat(pattern, java.util.Locale.US)
                    .apply { isLenient = true }
                    .parse(cleaned)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    /** Élément JSON d'un niveau, pour les tests et les appels suivants. */
    fun jsonObjectOf(body: String): JsonObject? = runCatching {
        json.parseToJsonElement(body).jsonObject
    }.getOrNull()

    /** Représentation compacte d'un élément, utile aux diagnostics. */
    fun elementText(element: JsonElement?): String? =
        (element as? JsonPrimitive)?.content
}
