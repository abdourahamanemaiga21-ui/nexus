package com.nexus.assistant.android

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Telephony
import com.nexus.assistant.ai.SecureApiKeyStore
import com.nexus.assistant.core.ToolResult
import com.nexus.assistant.core.messages.GmailApi
import com.nexus.assistant.core.messages.IncomingMessage
import com.nexus.assistant.core.messages.MessageChannel
import com.nexus.assistant.core.messages.MessageReadResult
import com.nexus.assistant.core.messages.MessageReader
import com.nexus.assistant.core.messages.ProposedReply
import com.nexus.assistant.core.messages.ReplySender
import com.nexus.assistant.core.messages.WhatsAppScreenParser
import com.nexus.assistant.core.tools.SmsLauncher
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId

/**
 * Partie 4 — lecture et réponse aux messages, canal par canal.
 *
 * Méthodes imposées, tenues telles quelles :
 *  - **SMS** : accès natif Android (`ContentResolver` + `READ_SMS`), sans jamais
 *    ouvrir l'application Messages ;
 *  - **Gmail** : API Gmail officielle en arrière-plan, avec OAuth (aucune
 *    lecture à l'écran de l'application Gmail) ;
 *  - **WhatsApp** : service d'accessibilité uniquement, puisqu'aucune API ne
 *    permet la lecture sans passer par l'interface.
 *
 * Aucun message n'est envoyé ici : [AndroidReplySender] n'est appelé qu'après
 * la validation explicite de l'utilisateur.
 */
object AndroidMessages {

    // --- SMS ------------------------------------------------------------------------

    /** Lecture native des SMS reçus aujourd'hui (`Telephony.Sms.Inbox`). */
    class AndroidSmsReader(private val context: Context) : MessageReader {

        override fun canRead(channel: MessageChannel): Boolean =
            channel == MessageChannel.SMS && hasReadSms()

        private fun hasReadSms(): Boolean =
            context.checkSelfPermission(android.Manifest.permission.READ_SMS) ==
                PackageManager.PERMISSION_GRANTED

        override fun readToday(channel: MessageChannel, nowMillis: Long): MessageReadResult {
            if (channel != MessageChannel.SMS) {
                return MessageReadResult.Unavailable("Ce lecteur ne lit que les SMS.")
            }
            if (!hasReadSms()) return MessageReadResult.PermissionMissing("android.permission.READ_SMS")
            val zone = ZoneId.systemDefault()
            val startOfDay = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
                .atStartOfDay(zone).toInstant().toEpochMilli()
            return try {
                val messages = mutableListOf<IncomingMessage>()
                context.contentResolver.query(
                    Telephony.Sms.Inbox.CONTENT_URI,
                    arrayOf(
                        Telephony.Sms._ID,
                        Telephony.Sms.ADDRESS,
                        Telephony.Sms.BODY,
                        Telephony.Sms.DATE,
                        Telephony.Sms.PERSON,
                    ),
                    "${Telephony.Sms.DATE} >= ?",
                    arrayOf(startOfDay.toString()),
                    "${Telephony.Sms.DATE} ASC",
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val address = cursor.getString(1)?.trim().orEmpty()
                        val body = cursor.getString(2)?.trim().orEmpty()
                        val date = cursor.getLong(3)
                        if (body.isEmpty()) continue
                        messages += IncomingMessage(
                            id = "sms:$id",
                            channel = MessageChannel.SMS,
                            // Le numéro est le destinataire fiable pour répondre ;
                            // Nexus n'invente pas de nom de contact.
                            sender = address.ifBlank { "Numéro inconnu" },
                            replyTo = address.takeIf { it.isNotEmpty() },
                            timestamp = date,
                            body = body,
                            conversation = address,
                        )
                    }
                }
                MessageReadResult.Ok(messages)
            } catch (e: SecurityException) {
                MessageReadResult.PermissionMissing("android.permission.READ_SMS")
            } catch (e: Exception) {
                MessageReadResult.Error("lecture des SMS impossible : ${e.javaClass.simpleName}")
            }
        }

    }

    // --- Gmail (API officielle + OAuth) -----------------------------------------------

    /**
     * Compte Gmail : identifiant client OAuth et jeton de rafraîchissement,
     * stockés chiffrés (Android Keystore) comme les clés IA. Le jeton d'accès
     * est renouvelé en arrière-plan, sans jamais redemander l'autorisation.
     */
    class GoogleAccountStore(context: Context) {

        private val keys = SecureApiKeyStore.create(context)

        val configured: Boolean get() = !keys.getApiKey(CLIENT_ID).isNullOrBlank() &&
            !keys.getApiKey(REFRESH_TOKEN).isNullOrBlank()

        val clientId: String? get() = keys.getApiKey(CLIENT_ID)?.takeIf { it.isNotBlank() }

        val refreshToken: String? get() = keys.getApiKey(REFRESH_TOKEN)?.takeIf { it.isNotBlank() }

        fun saveRefreshToken(token: String) {
            if (token.isNotBlank()) keys.saveApiKey(REFRESH_TOKEN, token)
        }

        fun saveClientId(clientId: String) {
            if (clientId.isNotBlank()) keys.saveApiKey(CLIENT_ID, clientId)
        }

        fun saveAccessToken(token: String, expiresAtMillis: Long) {
            keys.saveApiKey(ACCESS_TOKEN, token)
            keys.saveApiKey(ACCESS_EXPIRY, expiresAtMillis.toString())
        }

        /** Jeton d'accès encore valide, ou null (il faudra le rafraîchir). */
        fun cachedAccessToken(nowMillis: Long = System.currentTimeMillis()): String? {
            val token = keys.getApiKey(ACCESS_TOKEN)?.takeIf { it.isNotBlank() } ?: return null
            val expiry = keys.getApiKey(ACCESS_EXPIRY)?.toLongOrNull() ?: return null
            // Marge de 60 s : on ne part jamais avec un jeton qui expire en vol.
            return token.takeIf { expiry - 60_000 > nowMillis }
        }

        fun clear() {
            listOf(CLIENT_ID, REFRESH_TOKEN, ACCESS_TOKEN, ACCESS_EXPIRY, CODE_VERIFIER)
                .forEach { keys.clearApiKey(it) }
        }

        fun saveCodeVerifier(verifier: String) = keys.saveApiKey(CODE_VERIFIER, verifier)

        fun codeVerifier(): String? = keys.getApiKey(CODE_VERIFIER)

        companion object {
            private const val CLIENT_ID = "gmail_client_id"
            private const val REFRESH_TOKEN = "gmail_refresh_token"
            private const val ACCESS_TOKEN = "gmail_access_token"
            private const val ACCESS_EXPIRY = "gmail_access_expiry"
            private const val CODE_VERIFIER = "gmail_code_verifier"
        }
    }

    /**
     * Lecture des e-mails du jour par l'API Gmail, en arrière-plan.
     * Sans compte configuré, la réponse dit exactement quoi faire — Nexus ne
     * prétend jamais avoir lu une boîte qu'il ne peut pas atteindre.
     */
    class AndroidGmailReader(
        private val context: Context,
        private val account: GoogleAccountStore,
    ) : MessageReader {

        override fun canRead(channel: MessageChannel): Boolean =
            channel == MessageChannel.EMAIL && account.configured

        override fun readToday(channel: MessageChannel, nowMillis: Long): MessageReadResult {
            if (channel != MessageChannel.EMAIL) {
                return MessageReadResult.Unavailable("Ce lecteur ne lit que les e-mails.")
            }
            if (!account.configured) {
                return MessageReadResult.NeedsAccount(
                    "Pour lire tes e-mails, j'ai besoin d'un accès Gmail (OAuth). " +
                        "Renseigne l'identifiant client Google et l'autorisation dans les réglages de Nexus : " +
                        "je lis ensuite en arrière-plan avec l'API officielle, sans ouvrir l'application Gmail.",
                )
            }
            val token = accessToken() ?: return MessageReadResult.NeedsAccount(
                "L'autorisation Gmail a expiré. Reconnecte ton compte dans les réglages de Nexus.",
            )
            val zone = ZoneId.systemDefault()
            return try {
                val listBody = get(
                    GmailApi.listUrl(GmailApi.todayQuery(nowMillis, zone), 25),
                    token,
                ) ?: return MessageReadResult.Error("réponse Gmail illisible.")
                val ids = GmailApi.parseMessageIds(listBody)
                val messages = mutableListOf<IncomingMessage>()
                for (id in ids.take(20)) {
                    val messageBody = get(GmailApi.messageUrl(id), token) ?: continue
                    GmailApi.parseMessage(messageBody, nowMillis, zone)?.let { messages += it }
                }
                MessageReadResult.Ok(messages)
            } catch (e: Exception) {
                MessageReadResult.Error("lecture Gmail impossible : ${e.javaClass.simpleName}")
            }
        }

        /** Envoie réellement la réponse dans le fil d'origine. */
        fun send(reply: ProposedReply): ToolResult {
            val token = accessToken() ?: return ToolResult.PermissionRequired(
                "L'autorisation Gmail a expiré : reconnecte ton compte dans les réglages.",
                "oauth:gmail",
            )
            val to = reply.replyTo
                ?: return ToolResult.InvalidInput("Je n'ai pas l'adresse du destinataire.")
            val payload = GmailApi.buildSendBody(
                to = to,
                subject = "Re:",
                body = reply.body,
                threadId = reply.threadId,
            )
            return try {
                val response = post(GmailApi.sendUrl(), token, payload)
                    ?: return ToolResult.Failure("Gmail n'a pas répondu.")
                if (GmailApi.jsonObjectOf(response)?.get("id")?.toString()?.isNotBlank() == true) {
                    ToolResult.Success("E-mail envoyé à $to.")
                } else {
                    ToolResult.Failure(
                        "Gmail a refusé l'envoi.",
                        GmailApi.parseError(response),
                    )
                }
            } catch (e: Exception) {
                ToolResult.Failure("Envoi de l'e-mail impossible.", e.message)
            }
        }

        /** Jeton d'accès, rafraîchi si nécessaire (aucune action utilisateur). */
        private fun accessToken(): String? {
            account.cachedAccessToken()?.let { return it }
            val clientId = account.clientId ?: return null
            val refresh = account.refreshToken ?: return null
            return try {
                val body = post(
                    GmailApi.TOKEN_URL,
                    token = null,
                    payload = GmailApi.refreshBody(clientId, refresh),
                ) ?: return null
                val token = GmailApi.parseAccessToken(body) ?: return null
                val ttl = Regex(""""expires_in"\s*:\s*(\d+)""").find(body)
                    ?.groupValues?.get(1)?.toLongOrNull() ?: 3600L
                account.saveAccessToken(token, System.currentTimeMillis() + ttl * 1000L)
                token
            } catch (_: Exception) {
                null
            }
        }

        private fun get(url: String, token: String): String? = request(url, token, null)

        private fun post(url: String, token: String?, payload: String): String? =
            request(url, token, payload)

        /**
         * Requête HTTP bornée (10 s) avec deux tentatives : un réseau mobile
         * capricieux ne doit pas faire croire à un échec définitif.
         */
        private fun request(url: String, token: String?, body: String?): String? {
            var lastError: Exception? = null
            repeat(2) { attempt ->
                try {
                    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10_000
                        readTimeout = 10_000
                        requestMethod = if (body == null) "GET" else "POST"
                        setRequestProperty("Accept", "application/json")
                        if (token != null) setRequestProperty("Authorization", "Bearer $token")
                        if (body != null) {
                            doOutput = true
                            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                        }
                    }
                    if (body != null) {
                        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    }
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val text = stream?.let { input ->
                        BufferedReader(input.reader()).use { it.readText() }
                    }.orEmpty()
                    connection.disconnect()
                    if (code in 200..299) return text
                    // 4xx : inutile de réessayer, l'erreur est dans le corps.
                    if (code in 400..499) return text.ifBlank { null }
                    lastError = java.io.IOException("HTTP $code")
                } catch (e: Exception) {
                    lastError = e
                }
                if (attempt == 0) Thread.sleep(400)
            }
            lastError?.let { throw it }
            return null
        }
    }

    // --- WhatsApp (accessibilité uniquement) ------------------------------------------

    /**
     * WhatsApp n'expose aucune API de lecture : tout passe par le service
     * d'accessibilité. Nexus ouvre WhatsApp, lit ce qui est affiché, et
     * n'annonce que ce qu'il a réellement lu.
     *
     * Limites assumées (dites à l'utilisateur si besoin) : la lecture dépend de
     * ce que l'écran expose — la liste des conversations donne le dernier
     * message du jour, une conversation ouverte donne les messages du jour de
     * cette conversation.
     */
    class AndroidWhatsAppGateway(
        private val context: Context,
        private val appLauncher: com.nexus.assistant.core.tools.AppLauncher,
    ) : MessageReader, ReplySender {

        private val packageNames = setOf("com.whatsapp", "com.whatsapp.w4b")

        override fun canRead(channel: MessageChannel): Boolean =
            channel == MessageChannel.WHATSAPP && NexusAccessibilityService.Bridge.ready

        override fun readToday(channel: MessageChannel, nowMillis: Long): MessageReadResult {
            if (channel != MessageChannel.WHATSAPP) {
                return MessageReadResult.Unavailable("Ce lecteur ne lit que WhatsApp.")
            }
            val service = NexusAccessibilityService.Bridge.service
                ?: return MessageReadResult.Unavailable(
                    "La lecture WhatsApp passe par le service d'accessibilité de Nexus : " +
                        "active-le dans Réglages → Accessibilité → Nexus, puis redemande.",
                )
            val lines = readWhatsAppLines(service)
                ?: return MessageReadResult.Error("l'écran WhatsApp n'a pas pu être lu.")
            val messages = WhatsAppScreenParser.parse(lines, MessageChannel.WHATSAPP, nowMillis)
            return MessageReadResult.Ok(messages)
        }

        /** Ouvre WhatsApp au besoin, puis lit les lignes de l'écran. */
        private fun readWhatsAppLines(
            service: NexusAccessibilityService,
        ): List<String>? {
            if (service.foregroundPackage() !in packageNames) {
                val target = packageNames.firstOrNull { name ->
                    appLauncher.resolve("WhatsApp").let { resolved ->
                        resolved is com.nexus.assistant.core.tools.AppLauncher.Resolved.Found &&
                            resolved.packageName == name
                    }
                } ?: "com.whatsapp"
                appLauncher.launch(target)
                // Laisser l'application s'afficher : la lecture immédiate ne
                // verrait que l'écran précédent.
                Thread.sleep(1_500)
            }
            val text = service.readScreenText(4_000) ?: return null
            return text.lines()
        }

        /**
         * Réponse WhatsApp : ouvre la conversation, écrit le texte, puis touche
         * le bouton d'envoi. Chaque étape est vérifiée ; un échec est dit, il
         * n'est jamais annoncé comme un envoi.
         */
        override fun send(reply: ProposedReply): ToolResult {
            val service = NexusAccessibilityService.Bridge.service
                ?: return ToolResult.PermissionRequired(
                    "Pour répondre sur WhatsApp, active le service d'accessibilité de Nexus.",
                    "accessibility:whatsapp",
                )
            val conversation = reply.replyTo?.takeIf { it.isNotBlank() }
                ?: return ToolResult.InvalidInput("Je n'ai pas retrouvé la conversation WhatsApp.")
            return try {
                if (service.foregroundPackage() !in packageNames) {
                    appLauncher.launch("com.whatsapp")
                    Thread.sleep(1_500)
                }
                // 1) Ouvrir la conversation par son nom.
                if (!service.tapOn(conversation)) {
                    return ToolResult.NotFound(
                        "Je n'ai pas trouvé la conversation WhatsApp « $conversation » à l'écran.",
                    )
                }
                Thread.sleep(1_200)
                // 2) Écrire la réponse dans le champ de saisie.
                if (!service.typeText(reply.body)) {
                    return ToolResult.Failure("Je n'ai pas pu écrire dans WhatsApp.")
                }
                Thread.sleep(400)
                // 3) Envoyer : bouton « Envoyer »/« Send » (ou la touche Entrée).
                val sent = service.tapOn("Envoyer") || service.tapOn("Send")
                if (sent) {
                    ToolResult.Success("Message WhatsApp envoyé à $conversation.")
                } else {
                    ToolResult.Failure(
                        "Le texte est écrit dans WhatsApp, mais je n'ai pas trouvé le bouton d'envoi : " +
                            "vérifie et envoie-le toi-même.",
                    )
                }
            } catch (e: Exception) {
                ToolResult.Failure("Envoi WhatsApp impossible.", e.message)
            }
        }
    }

    // --- Aiguillage de la lecture ----------------------------------------------------------

    /**
     * Lit le canal demandé et LUI SEUL : « vérifie les messages WhatsApp » ne
     * touche jamais aux SMS ni aux e-mails. Chaque canal garde sa méthode
     * imposée (natif, OAuth, accessibilité).
     */
    class AndroidMessageRouter(
        private val sms: MessageReader,
        private val gmail: MessageReader?,
        private val whatsApp: MessageReader?,
    ) : MessageReader {

        private fun readerFor(channel: MessageChannel): MessageReader? = when (channel) {
            MessageChannel.SMS -> sms
            MessageChannel.EMAIL -> gmail
            MessageChannel.WHATSAPP -> whatsApp
        }

        override fun canRead(channel: MessageChannel): Boolean =
            readerFor(channel)?.canRead(channel) == true

        override fun readToday(channel: MessageChannel, nowMillis: Long): MessageReadResult =
            readerFor(channel)?.readToday(channel, nowMillis)
                ?: MessageReadResult.Unavailable(
                    "La lecture ${channel.label(true)} n'est pas disponible sur cet appareil.",
                )
    }

    // --- Envoi selon le canal ------------------------------------------------------------

    /**
     * Aiguille une réponse validée vers le bon canal : SMS natif, API Gmail, ou
     * accessibilité WhatsApp. Appelé uniquement après confirmation.
     */
    class AndroidReplySender(
        private val sms: SmsLauncher,
        private val gmail: AndroidGmailReader?,
        private val whatsApp: AndroidWhatsAppGateway?,
    ) : ReplySender {

        override fun send(reply: ProposedReply): ToolResult {
            if (!reply.sendable) {
                return ToolResult.InvalidInput(
                    "Je n'ai pas de destination pour ${reply.sender} : dis-moi où répondre.",
                )
            }
            return when (reply.channel) {
                MessageChannel.SMS -> sms.send(reply.replyTo.orEmpty(), reply.body)
                MessageChannel.EMAIL -> gmail?.send(reply)
                    ?: ToolResult.Unavailable("L'envoi d'e-mails n'est pas disponible.")
                MessageChannel.WHATSAPP -> whatsApp?.send(reply)
                    ?: ToolResult.Unavailable("L'envoi WhatsApp n'est pas disponible.")
            }
        }
    }

    /** Uri de la conversation WhatsApp (utile aux tests/diagnostics). */
    internal fun whatsappConversationUri(conversation: String): Uri =
        Uri.parse("https://wa.me/?text=${Uri.encode(conversation)}")
}
