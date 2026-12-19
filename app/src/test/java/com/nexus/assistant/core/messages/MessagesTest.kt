package com.nexus.assistant.core.messages

import com.nexus.assistant.core.local.LocalIntent
import com.nexus.assistant.core.local.LocalIntentEngine
import com.nexus.assistant.core.local.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Partie 4 — lecture des messages et réponses PROPOSÉES.
 *
 * Règles verrouillées : une seule application à la fois, aucune réponse
 * inventée, et rien n'est envoyé sans validation de l'utilisateur.
 */
class MessagesTest {

    private val zone = java.time.ZoneId.of("Africa/Dakar")
    private val now = java.time.LocalDateTime.of(2026, 9, 16, 11, 0)
        .atZone(zone).toInstant().toEpochMilli()

    private fun message(
        id: String,
        sender: String,
        body: String,
        channel: MessageChannel = MessageChannel.WHATSAPP,
        replyTo: String? = sender,
        minutesAgo: Long = 30,
    ) = IncomingMessage(
        id = id,
        channel = channel,
        sender = sender,
        replyTo = replyTo,
        timestamp = now - minutesAgo * 60_000,
        body = body,
        conversation = sender,
    )

    @Test
    fun `le prompt cite chaque message avec son identifiant`() {
        val prompt = MessagesDigest.prompt(
            listOf(
                message("wa:1", "Maman", "Tu viens déjeuner ?"),
                message("wa:2", "Awa", "Merci pour hier !"),
            ),
        )
        assertTrue(prompt.contains("[id=wa:1]"), prompt)
        assertTrue(prompt.contains("[id=wa:2]"), prompt)
        assertTrue(prompt.contains("REPONSE"), prompt)
    }

    @Test
    fun `les reponses proposees sont rattachees au bon message`() {
        val messages = listOf(
            message("wa:1", "Maman", "Tu viens déjeuner ?"),
            message("wa:2", "Awa", "Merci pour hier !"),
        )
        val aiText = """
            1. Maman demande si tu viens déjeuner.
            [REPONSE:wa:1|Oui, j'arrive vers 13h.]
            2. Awa te remercie pour hier.
            [REPONSE:wa:2|Avec plaisir, à bientôt !]
        """.trimIndent()
        val digest = MessagesDigest.parse(aiText, messages)
        assertEquals(2, digest.replies.size)
        assertEquals("Maman", digest.replies.first().sender)
        assertEquals("Oui, j'arrive vers 13h.", digest.replies.first().body)
        assertTrue(digest.summary.contains("Maman"), digest.summary)
        assertFalse(digest.summary.contains("REPONSE"), "les marqueurs sont retirés de l'affichage")
        assertTrue(digest.withoutProposal.isEmpty())
    }

    @Test
    fun `un identifiant inconnu ne cree aucune reponse`() {
        val messages = listOf(message("wa:1", "Maman", "Tu viens ?"))
        val digest = MessagesDigest.parse("[REPONSE:wa:999|Bonjour]", messages)
        assertTrue(digest.replies.isEmpty())
        assertEquals(1, digest.withoutProposal.size)
    }

    @Test
    fun `un message sans proposition est dit tel quel`() {
        val messages = listOf(
            message("wa:1", "Maman", "Tu viens ?"),
            message("wa:2", "Awa", "Coucou"),
        )
        val digest = MessagesDigest.parse("[REPONSE:wa:1|Oui]", messages)
        assertEquals(1, digest.replies.size)
        assertEquals(listOf("Awa"), digest.withoutProposal.map { it.sender })
        val rendered = MessagesDigest.render(digest)
        assertTrue(rendered.contains("pas de réponse proposée"), rendered)
        assertTrue(rendered.contains("confirmer"), rendered)
    }

    @Test
    fun `la confirmation annonce ce qui partira et par quel canal`() {
        val messages = listOf(message("sms:1", "+221770000000", "Bonjour", MessageChannel.SMS))
        val digest = MessagesDigest.parse("[REPONSE:sms:1|Bonjour, je vous rappelle.]", messages)
        val confirmation = MessagesDigest.confirmation(digest)
        assertTrue(confirmation.contains("SMS"), confirmation)
        assertTrue(confirmation.contains("+221770000000"), confirmation)
    }

    @Test
    fun `sans destination la reponse n est pas envoyable`() {
        val messages = listOf(message("wa:1", "Inconnu", "Bonjour", replyTo = null))
        val digest = MessagesDigest.parse("[REPONSE:wa:1|Bonjour]", messages)
        assertFalse(digest.replies.single().sendable)
    }

    @Test
    fun `repli sans IA - les messages lus sont montres sans reponse inventee`() {
        val digest = MessagesDigest.listed(
            listOf(message("wa:1", "Maman", "Tu viens déjeuner ?")),
        )
        assertTrue(digest.replies.isEmpty())
        assertTrue(digest.summary.contains("Tu viens déjeuner ?"), digest.summary)
        val rendered = MessagesDigest.render(digest)
        assertTrue(rendered.contains("aucune réponse"), rendered)
    }

    @Test
    fun `rapport d envoi - succes et echecs dits separement`() {
        val reply = ProposedReply("wa:1", "Maman", MessageChannel.WHATSAPP, "Maman", "Oui")
        val report = MessagesDigest.sentReport(listOf(reply), emptyList())
        assertTrue(report.contains("Envoyé"), report)
        val withFailure = MessagesDigest.sentReport(
            emptyList(),
            listOf(reply to "bouton d'envoi introuvable"),
        )
        assertTrue(withFailure.contains("Échec"), withFailure)
        assertTrue(withFailure.contains("bouton d'envoi introuvable"), withFailure)
    }

    // --- Gmail (API officielle) -------------------------------------------------------

    private val gmailListJson = """
        {"messages":[{"id":"18f1","threadId":"t1"},{"id":"18f2","threadId":"t2"}],"resultSizeEstimate":2}
    """.trimIndent()

    private val gmailMessageJson = """
        {
          "id":"18f1",
          "threadId":"t1",
          "internalDate":"1789551600000",
          "snippet":"Bonjour, peux-tu confirmer la réunion ?",
          "payload":{
            "mimeType":"multipart/alternative",
            "headers":[
              {"name":"From","value":"Awa Diallo <awa@example.com>"},
              {"name":"Subject","value":"Réunion de demain"},
              {"name":"Date","value":"Wed, 16 Sep 2026 09:00:00 +0000"}
            ],
            "parts":[
              {"mimeType":"text/plain","body":{"data":"Qm9uam91ciwgY29uZmlybWVzIHR1IGxhIHLDqXVuaW9uID8"}},
              {"mimeType":"text/html","body":{"data":"PGI+Qm9uam91cjwvYj4="}}
            ]
          }
        }
    """.trimIndent()

    @Test
    fun `la liste gmail donne les identifiants`() {
        assertEquals(listOf("18f1", "18f2"), GmailApi.parseMessageIds(gmailListJson))
    }

    @Test
    fun `un message gmail est converti en message lisible`() {
        val parsed = GmailApi.parseMessage(
            gmailMessageJson,
            nowMillis = 1_789_556_000_000L, // 2026-09-16 vers 09h en UTC
            zone = java.time.ZoneId.of("UTC"),
        )
        val message = assertNotNull(parsed)
        assertEquals(MessageChannel.EMAIL, message.channel)
        assertEquals("Awa Diallo", message.sender)
        assertEquals("awa@example.com", message.replyTo)
        assertTrue(message.body.contains("Réunion de demain"), message.body)
        assertTrue(message.body.contains("Bonjour, confirmes tu la réunion ?"), message.body)
    }

    @Test
    fun `un message d hier n est pas retenu`() {
        val parsed = GmailApi.parseMessage(
            gmailMessageJson,
            nowMillis = 1_789_700_000_000L, // deux jours plus tard
            zone = java.time.ZoneId.of("UTC"),
        )
        assertNull(parsed)
    }

    @Test
    fun `le corps d envoi gmail reste dans le fil d origine`() {
        val body = GmailApi.buildSendBody("awa@example.com", "Re:", "D'accord pour 10h.", "t1")
        assertTrue(body.contains("\"raw\""), body)
        assertTrue(body.contains("\"threadId\":\"t1\""), body)
        assertFalse(body.contains("\n"), "le corps JSON tient sur une ligne")
    }

    @Test
    fun `les URLs gmail sont celles de l API officielle`() {
        assertTrue(GmailApi.listUrl("after:123 in:inbox").startsWith("https://gmail.googleapis.com/gmail/v1/users/me/messages"))
        assertTrue(GmailApi.messageUrl("18f1").contains("/messages/18f1?format=full"))
        assertTrue(GmailApi.sendUrl().endsWith("/messages/send"))
        assertTrue(GmailApi.todayQuery(now, zone).contains("after:"))
    }

    @Test
    fun `l URL d autorisation ne contient aucun secret et demande offline`() {
        val url = GmailApi.authorizeUrl(
            clientId = "1234.apps.googleusercontent.com",
            redirectUri = "com.nexus.assistant.oauth:/callback",
            codeChallenge = "challenge",
            state = "state",
        )
        assertTrue(url.contains("access_type=offline"), url)
        assertTrue(url.contains("code_challenge_method=S256"), url)
        assertFalse(url.contains("client_secret"), url)
    }

    // --- WhatsApp (accessibilité) ------------------------------------------------------

    @Test
    fun `la liste des conversations donne les messages du jour`() {
        val lines = listOf(
            "WhatsApp",
            "Rechercher",
            "Maman",
            "Tu viens déjeuner ?",
            "10:42",
            "Awa",
            "Merci pour hier !",
            "09:15",
            "Groupe Bureau",
            "Réunion annulée",
            "hier",
        )
        val messages = WhatsAppScreenParser.parse(lines, MessageChannel.WHATSAPP, now, zone)
        assertEquals(listOf("Maman", "Awa"), messages.map { it.sender })
        assertTrue(messages.first().body.contains("déjeuner"))
        assertTrue(messages.none { it.sender == "Groupe Bureau" }, "un message d'hier est ignoré")
    }

    @Test
    fun `une conversation ouverte exclut mes propres messages`() {
        val lines = listOf(
            "Awa",
            "en ligne",
            "Aujourd'hui",
            "Bonjour, tu es disponible ?",
            "09:12",
            "Toi : Je regarde et je te dis",
            "09:14",
            "Ce serait pour demain matin",
            "09:15",
        )
        val messages = WhatsAppScreenParser.parse(lines, MessageChannel.WHATSAPP, now, zone)
        val bodies = messages.map { it.body }
        assertTrue(bodies.any { it.contains("Bonjour, tu es disponible") }, bodies.toString())
        assertTrue(bodies.any { it.contains("demain matin") }, bodies.toString())
        assertTrue(bodies.none { it.contains("Je regarde et je te dis") }, "mes messages sont exclus")
    }

    @Test
    fun `les libelles d interface ne deviennent jamais des messages`() {
        val lines = listOf("Appels", "Statuts", "Communautés", "Paramètres", "Archiver")
        assertTrue(WhatsAppScreenParser.parse(lines, MessageChannel.WHATSAPP, now, zone).isEmpty())
    }

    // --- Reconnaissance locale -----------------------------------------------------------

    @Test
    fun `la consigne whatsapp devient un intent messages whatsapp`() {
        val intent = LocalIntentEngine.match(
            "vérifie les messages WhatsApp d'aujourd'hui et propose des réponses",
            Locale.FR,
        )
        val messages = assertIs<LocalIntent.Messages>(intent)
        assertEquals(MessageChannel.WHATSAPP, messages.channel)
    }

    @Test
    fun `la consigne sms et la consigne mail sont distinguees`() {
        val sms = assertIs<LocalIntent.Messages>(
            LocalIntentEngine.match("lis mes SMS d'aujourd'hui", Locale.FR),
        )
        assertEquals(MessageChannel.SMS, sms.channel)
        val mail = assertIs<LocalIntent.Messages>(
            LocalIntentEngine.match("vérifie mes mails", Locale.FR),
        )
        assertEquals(MessageChannel.EMAIL, mail.channel)
    }
}
