package com.nexus.assistant.core.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpecialistReplyTest {

    @Test
    fun `relecture - sans ligne limites le texte reste intact`() {
        val parsed = SpecialistReply.parse("Voici le correctif.\nIl suffit de deux lignes.")
        assertEquals("Voici le correctif.\nIl suffit de deux lignes.", parsed.text)
        assertEquals(emptyList(), parsed.limitations)
    }

    @Test
    fun `relecture - la ligne limites est retiree du texte affiche`() {
        val parsed = SpecialistReply.parse(
            "Le correctif est pret.\nLimites : je n'ai pas pu compiler ce code.",
        )
        assertEquals("Le correctif est pret.", parsed.text)
        assertEquals(listOf("je n'ai pas pu compiler ce code"), parsed.limitations)
        assertFalse(parsed.text.contains("Limites"))
    }

    @Test
    fun `relecture - plusieurs limites separees`() {
        val parsed = SpecialistReply.parse(
            "Reponse.\nLimites : test non executer ; version non verifiee",
        )
        assertEquals(listOf("test non executer", "version non verifiee"), parsed.limitations)
    }

    @Test
    fun `relecture - aucune limite explicite ne fabrique pas de limite`() {
        assertEquals(emptyList(), SpecialistReply.parse("OK.\nLimites : aucune").limitations)
        assertEquals(emptyList(), SpecialistReply.parse("OK.\nLimits: none").limitations)
    }

    @Test
    fun `relecture - format tolere (anglais, puce, gras)`() {
        assertEquals(listOf("API not verified"), SpecialistReply.parse("Done.\nLimits: API not verified").limitations)
        assertEquals(listOf("non verifie"), SpecialistReply.parse("Fait.\n> Limites : non verifie").limitations)
        assertEquals(listOf("non verifie"), SpecialistReply.parse("Fait.\n**Limites :** non verifie").limitations)
    }

    @Test
    fun `relecture - seules les dernieres limites comptent`() {
        val parsed = SpecialistReply.parse(
            "Exemple de format :\nLimites : ceci est un exemple\n\nVraie reponse.\nLimites : manque la version",
        )
        assertEquals(listOf("manque la version"), parsed.limitations)
        assertTrue(parsed.text.contains("Vraie reponse."))
    }

    @Test
    fun `relecture - texte vide reste vide`() {
        val parsed = SpecialistReply.parse("   \n\n ")
        assertEquals("", parsed.text)
        assertEquals(emptyList(), parsed.limitations)
    }
}
