package com.nexus.assistant.core.tools

import com.nexus.assistant.core.ToolResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * « Appelle Maman » doit réellement marcher : le nom part vers le carnet
 * d'adresses et seuls ses résultats sont crus. Règle verrouillée ici :
 * aucun numéro n'est jamais inventé, aucun contact n'est choisi à la place
 * de l'utilisateur.
 */
class ContactTargetTest {

    private class FakeContacts(private val match: ContactResolver.Match) : ContactResolver {
        val queries = mutableListOf<String>()
        override fun find(query: String): ContactResolver.Match {
            queries += query
            return match
        }
    }

    @Test
    fun `numero ecrit explicitement - pas de carnet d adresses`() {
        val resolver = FakeContacts(ContactResolver.Match.None)
        val outcome = ContactTarget.resolve("+221 77 000 00 00", resolver)
        val ready = outcome as ContactTarget.Outcome.Ready
        assertEquals("+221 77 000 00 00", ready.number)
        assertTrue(resolver.queries.isEmpty(), "un numéro écrit ne doit pas chercher un contact")
    }

    @Test
    fun `nom de contact unique - pret a appeler`() {
        val resolver = FakeContacts(
            ContactResolver.Match.Unique(displayName = "Maman", address = "+221771112233"),
        )
        val ready = ContactTarget.resolve("Maman", resolver) as ContactTarget.Outcome.Ready
        assertEquals("+221771112233", ready.number)
        assertEquals("Maman", ready.displayName)
        assertEquals(listOf("Maman"), resolver.queries)
    }

    @Test
    fun `nom sans carnet d adresses - aucun numero invente`() {
        val outcome = ContactTarget.resolve("Maman", null) as ContactTarget.Outcome.Unusable
        val message = (outcome.result as ToolResult.InvalidInput).message
        assertTrue(message.contains("numéro"), message)
        // Le texte d'aide cite un numéro en exemple, mais aucun n'est mis en
        // avant comme cible : la résolution est refusée, pas devinée.
        assertTrue(message.contains("donne-moi le numéro"), message)
    }

    @Test
    fun `cible vide - refusee sans appel`() {
        val resolver = FakeContacts(ContactResolver.Match.None)
        val outcome = ContactTarget.resolve("   ", resolver) as ContactTarget.Outcome.Unusable
        assertTrue(outcome.result is ToolResult.InvalidInput)
        assertTrue(resolver.queries.isEmpty())
    }

    @Test
    fun `contacts inconnus - message honnete`() {
        val resolver = FakeContacts(ContactResolver.Match.None)
        val outcome = ContactTarget.resolve("Paul", resolver) as ContactTarget.Outcome.Unusable
        val result = outcome.result
        assertTrue(result is ToolResult.NotFound, "résultat inconnu attendu, pas : $result")
        assertTrue((result as ToolResult.NotFound).message.contains("pas trouvé"))
    }

    @Test
    fun `permission contacts refusee - la permission est demandee`() {
        val resolver = FakeContacts(ContactResolver.Match.PermissionMissing)
        val outcome = ContactTarget.resolve("Maman", resolver) as ContactTarget.Outcome.Unusable
        val result = outcome.result as ToolResult.PermissionRequired
        assertEquals("android.permission.READ_CONTACTS", result.permission)
    }

    @Test
    fun `contact ambigu - on liste sans choisir`() {
        val resolver = FakeContacts(
            ContactResolver.Match.Ambiguous("Maman", listOf("Maman (mobile)", "Mama")),
        )
        val outcome = ContactTarget.resolve("Maman", resolver) as ContactTarget.Outcome.Unusable
        val message = (outcome.result as ToolResult.InvalidInput).message
        assertTrue(message.contains("Maman (mobile)"), message)
        assertTrue(message.contains("Mama"), message)
    }

    // --- Plusieurs numéros : libellés (Orange, Malitel…) -------------------------

    private val labeled = listOf(
        ContactNumber("+221770000001", "Orange"),
        ContactNumber("+221770000002", "Malitel"),
        ContactNumber("+221770000003", null),
    )

    @Test
    fun `plusieurs numeros sans libelle demande - tous les numeros sont annonces`() {
        // Nexus ne choisit plus à la place de l'utilisateur : il annonce tout.
        val resolver = FakeContacts(ContactResolver.Match.MultipleNumbers("Papa", labeled))
        val outcome = ContactTarget.resolve("Papa", resolver) as ContactTarget.Outcome.NeedsNumber
        assertEquals("Papa", outcome.displayName)
        assertEquals(3, outcome.numbers.size)
        val message = ContactMessages.multipleNumbers(outcome.displayName, outcome.numbers)
        assertTrue(message.contains("Orange"), message)
        assertTrue(message.contains("Malitel"), message)
    }

    @Test
    fun `le numero Orange d un contact est celui qui est compose`() {
        val resolver = FakeContacts(ContactResolver.Match.MultipleNumbers("Maman", labeled))
        val ready = ContactTarget.resolve("le numéro Orange de Maman", resolver)
            as ContactTarget.Outcome.Ready
        assertEquals("+221770000001", ready.number)
        assertTrue(ready.displayName.orEmpty().contains("Orange"), ready.displayName.orEmpty())
        assertEquals(listOf("Maman"), resolver.queries)
    }

    @Test
    fun `libelle avec casse et accents differente est reconnu`() {
        // L'utilisateur dicte « Malitél » ou « malitel » : le libellé reste reconnu.
        val resolver = FakeContacts(ContactResolver.Match.MultipleNumbers("Maman", labeled))
        val ready = ContactTarget.resolve("le numéro Malitél de Maman", resolver)
            as ContactTarget.Outcome.Ready
        assertEquals("+221770000002", ready.number)
        assertEquals(listOf("Maman"), resolver.queries)
    }

    @Test
    fun `libelle inexistant - les numeros disponibles sont annonces`() {
        val resolver = FakeContacts(ContactResolver.Match.MultipleNumbers("Maman", labeled))
        val outcome = ContactTarget.resolve("le numéro Moov de Maman", resolver)
            as ContactTarget.Outcome.Unusable
        val message = (outcome.result as ToolResult.InvalidInput).message
        assertTrue(message.contains("Moov"), message)
        assertTrue(message.contains("Orange"), message)
        assertTrue(message.contains("Malitel"), message)
    }

    @Test
    fun `libelle et nom sont separes correctement`() {
        assertEquals("Maman" to "Orange", ContactTarget.splitLabelHint("le numéro Orange de Maman"))
        assertEquals("Maman" to "Orange", ContactTarget.splitLabelHint("Le numéro Orange de Maman"))
        assertEquals("Papa" to "mobile", ContactTarget.splitLabelHint("le mobile de Papa"))
        assertEquals("Maman" to null, ContactTarget.splitLabelHint("Maman"))
    }

}
