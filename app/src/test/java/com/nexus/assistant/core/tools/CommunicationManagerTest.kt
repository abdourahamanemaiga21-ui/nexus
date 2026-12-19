package com.nexus.assistant.core.tools

import com.nexus.assistant.core.NexusAction
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.ToolResult
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Phase H — tests JVM de CommunicationManager : appels (composeur), SMS
 * préparés, e-mail, contacts (ambiguïtés jamais tranchées), permission.
 */
class CommunicationManagerTest {

    /** Composeur factice. */
    private class FakeDialer : DialerLauncher {
        val dialed = mutableListOf<String>()
        var calls = mutableListOf<String>()
        override fun dial(number: String): ToolResult {
            dialed += number
            return ToolResult.Success("J'ai ouvert le composeur avec le numéro.")
        }
        override fun call(number: String): ToolResult {
            calls += number
            return ToolResult.Success("appel direct")
        }
    }

    /** SMS factice : envoi réel ET composeur, pour distinguer les deux chemins. */
    private class FakeSms : SmsLauncher {
        val composed = mutableListOf<Pair<String, String>>()
        val sent = mutableListOf<Pair<String, String>>()

        override fun compose(recipientAddress: String, body: String): ToolResult {
            composed += recipientAddress to body
            return ToolResult.Success("J'ai préparé le SMS.")
        }

        override fun send(recipientAddress: String, body: String): ToolResult {
            sent += recipientAddress to body
            return ToolResult.Success("SMS envoyé à $recipientAddress.")
        }
    }

    /** E-mail factice. */
    private class FakeEmail : EmailLauncher {
        val composed = mutableListOf<Triple<String, String, String>>()
        override fun compose(to: String, subject: String, body: String): ToolResult {
            composed += Triple(to, subject, body)
            return ToolResult.Success("J'ai préparé l'e-mail.")
        }
    }

    /** Contacts factice : carnet programmé. */
    private class FakeContacts(
        private val book: Map<String, List<String>> = emptyMap(),
        private val permissionMissing: Boolean = false,
    ) : ContactResolver {
        override fun find(query: String): ContactResolver.Match {
            if (permissionMissing) return ContactResolver.Match.PermissionMissing
            val wanted = ActionParsers.normalizeName(query)
            val hits = book.filterKeys { ActionParsers.normalizeName(it).contains(wanted) }
            return when {
                hits.isEmpty() -> ContactResolver.Match.None
                hits.size > 1 -> ContactResolver.Match.Ambiguous(query, hits.keys.toList())
                else -> {
                    val numbers = hits.values.first()
                    val name = hits.keys.first()
                    if (numbers.size > 1) {
                        ContactResolver.Match.MultipleNumbers(
                            name,
                            numbers.map { ContactNumber(it) },
                        )
                    } else {
                        ContactResolver.Match.Unique(name, numbers.first())
                    }
                }
            }
        }
    }

    private suspend fun CommunicationManager.exec(
        intent: NexusIntent,
        params: Map<String, String>,
    ): ToolResult = execute(NexusAction(intent, name, params))

    // --- Appel -------------------------------------------------------------------

    @Test
    fun `sans gateway l outil est indisponible`(): Unit = runBlocking {
        val result = CommunicationManager(null).exec(NexusIntent.CALL, mapOf("contact" to "maman"))
        assertIs<ToolResult.Unavailable>(result)
    }

    @Test
    fun `numero explicite ouvre le composeur pre-rempli`(): Unit = runBlocking {
        val dialer = FakeDialer()
        val tool = CommunicationManager(dialer, FakeSms(), FakeEmail(), FakeContacts())
        val result = tool.exec(NexusIntent.CALL, mapOf("number" to "76 12 34 56"))
        assertIs<ToolResult.Success>(result)
        assertEquals(listOf("76 12 34 56"), dialer.dialed)
        assertTrue(dialer.calls.isEmpty(), "pas d'appel direct en Phase H")
    }

    @Test
    fun `contact unique est resolu vers le composeur`(): Unit = runBlocking {
        val dialer = FakeDialer()
        val tool = CommunicationManager(dialer, FakeSms(), FakeEmail(), FakeContacts(mapOf("Maman" to listOf("+221770000000"))))
        val result = tool.exec(NexusIntent.CALL, mapOf("contact" to "maman"))
        assertIs<ToolResult.Success>(result)
        assertEquals(listOf("+221770000000"), dialer.dialed)
    }

    @Test
    fun `contact introuvable produit NOT_FOUND`(): Unit = runBlocking {
        val tool = CommunicationManager(FakeDialer(), FakeSms(), FakeEmail(), FakeContacts())
        val result = tool.exec(NexusIntent.CALL, mapOf("contact" to "personne"))
        assertIs<ToolResult.NotFound>(result)
    }

    @Test
    fun `plusieurs contacts demandent lequel sans choisir`(): Unit = runBlocking {
        val dialer = FakeDialer()
        val tool = CommunicationManager(
            dialer, FakeSms(), FakeEmail(),
            FakeContacts(mapOf("Maman" to listOf("+221771111111"), "Maman Travail" to listOf("+221772222222"))),
        )
        val result = tool.exec(NexusIntent.CALL, mapOf("contact" to "maman"))
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(result.message.contains("plusieurs"))
        assertTrue(dialer.dialed.isEmpty())
    }

    @Test
    fun `plusieurs numeros demandent lequel sans choisir`(): Unit = runBlocking {
        val dialer = FakeDialer()
        val tool = CommunicationManager(
            dialer, FakeSms(), FakeEmail(),
            FakeContacts(mapOf("Papa" to listOf("+221771111111", "+221772222222"))),
        )
        val result = tool.exec(NexusIntent.CALL, mapOf("contact" to "papa"))
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(result.message.contains("plusieurs numéros"))
        assertTrue(dialer.dialed.isEmpty())
    }

    @Test
    fun `permission contacts absente produit PERMISSION_REQUIRED`(): Unit = runBlocking {
        val tool = CommunicationManager(
            FakeDialer(), FakeSms(), FakeEmail(),
            FakeContacts(permissionMissing = true),
        )
        val result = tool.exec(NexusIntent.CALL, mapOf("contact" to "maman"))
        assertIs<ToolResult.PermissionRequired>(result)
        assertTrue(result.permission.contains("READ_CONTACTS"))
    }

    /** Carnet avec libellés : « appelle le numéro Orange de Maman ». */
    private class LabeledContacts : ContactResolver {
        val queries = mutableListOf<String>()
        override fun find(query: String): ContactResolver.Match {
            queries += query
            return ContactResolver.Match.MultipleNumbers(
                "Maman",
                listOf(
                    ContactNumber("+221771111111", "Orange"),
                    ContactNumber("+221772222222", "Malitel"),
                ),
            )
        }
    }

    @Test
    fun `appelle le numero Orange d un contact avec plusieurs numeros`(): Unit = runBlocking {
        val dialer = FakeDialer()
        val contacts = LabeledContacts()
        val tool = CommunicationManager(dialer, FakeSms(), FakeEmail(), contacts)
        val result = tool.exec(NexusIntent.CALL, mapOf("contact" to "le numéro Orange de Maman"))
        assertIs<ToolResult.Success>(result)
        // CommunicationManager ouvre le composeur (DialerLauncher.dial).
        assertEquals(listOf("+221771111111"), dialer.dialed)
        // Le libellé est retiré du nom avant la recherche du contact.
        assertEquals(listOf("Maman"), contacts.queries)
    }

    @Test
    fun `libelle inconnu - tous les numeros sont annonces`(): Unit = runBlocking {
        val dialer = FakeDialer()
        val tool = CommunicationManager(dialer, FakeSms(), FakeEmail(), LabeledContacts())
        val result = tool.exec(NexusIntent.CALL, mapOf("contact" to "le numéro Moov de Maman"))
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(result.message.contains("Orange"), result.message)
        assertTrue(result.message.contains("Malitel"), result.message)
        assertTrue(dialer.calls.isEmpty())
    }

    @Test
    fun `contact vide produit INVALID_INPUT`(): Unit = runBlocking {
        val tool = CommunicationManager(FakeDialer())
        val result = tool.exec(NexusIntent.CALL, emptyMap())
        assertIs<ToolResult.InvalidInput>(result)
    }

    // --- SMS -------------------------------------------------------------------------

    @Test
    fun `SMS a un numero pre-remplit le composeur SMS`(): Unit = runBlocking {
        val sms = FakeSms()
        val tool = CommunicationManager(FakeDialer(), sms, FakeEmail(), FakeContacts())
        val result = tool.exec(NexusIntent.SMS, mapOf("recipient" to "770000000", "body" to "j'arrive"))
        assertIs<ToolResult.Success>(result)
        assertEquals(listOf("770000000" to "j'arrive"), sms.composed)
    }

    @Test
    fun `SMS a un contact unique est resolu`(): Unit = runBlocking {
        val sms = FakeSms()
        val tool = CommunicationManager(FakeDialer(), sms, FakeEmail(), FakeContacts(mapOf("Papa" to listOf("+221770000000"))))
        val result = tool.exec(NexusIntent.SMS, mapOf("recipient" to "papa", "body" to "coucou"))
        assertIs<ToolResult.Success>(result)
        assertEquals(listOf("+221770000000" to "coucou"), sms.composed)
    }

    @Test
    fun `SMS sans gateway SMS est indisponible`(): Unit = runBlocking {
        val tool = CommunicationManager(FakeDialer(), null, FakeEmail(), FakeContacts())
        val result = tool.exec(NexusIntent.SMS, mapOf("recipient" to "770000000"))
        assertIs<ToolResult.Unavailable>(result)
    }

    @Test
    fun `SMS sans destinataire produit INVALID_INPUT`(): Unit = runBlocking {
        val tool = CommunicationManager(FakeDialer(), FakeSms())
        val result = tool.exec(NexusIntent.SMS, emptyMap())
        assertIs<ToolResult.InvalidInput>(result)
    }

    // --- E-mail ------------------------------------------------------------------------

    @Test
    fun `email valide pre-remplit le client mail`(): Unit = runBlocking {
        val email = FakeEmail()
        val tool = CommunicationManager(FakeDialer(), FakeSms(), email, FakeContacts())
        val result = tool.exec(NexusIntent.EMAIL, mapOf("to" to "a@b.com", "subject" to "Salut", "body" to "Contenu"))
        assertIs<ToolResult.Success>(result)
        assertEquals(1, email.composed.size)
        assertEquals("a@b.com", email.composed.first().first)
    }

    @Test
    fun `email adresse invalide refuse`(): Unit = runBlocking {
        val tool = CommunicationManager(FakeDialer(), FakeSms(), FakeEmail())
        val result = tool.exec(NexusIntent.EMAIL, mapOf("to" to "pas-un-email"))
        assertIs<ToolResult.InvalidInput>(result)
    }

    @Test
    fun `email sans gateway est indisponible`(): Unit = runBlocking {
        val tool = CommunicationManager(FakeDialer(), FakeSms(), null)
        val result = tool.exec(NexusIntent.EMAIL, mapOf("to" to "a@b.com"))
        assertIs<ToolResult.Unavailable>(result)
    }
}
