package com.nexus.assistant.core.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chantier 1 (0.1.4) — extraction du lien et troncature du texte de page.
 * Fonctions pures : aucun Android, aucun réseau.
 */
class WebTextTest {

    // --- extractFirstUrl ------------------------------------------------------

    @Test
    fun `trouve le lien puis retire le point final`() {
        assertEquals(
            "https://exemple.com/article",
            WebText.extractFirstUrl("Résume cet article https://exemple.com/article."),
        )
    }

    @Test
    fun `retire la parenthese fermante collee au lien`() {
        assertEquals(
            "https://exemple.com/page",
            WebText.extractFirstUrl("lis ça (https://exemple.com/page) et dis-moi"),
        )
    }

    @Test
    fun `retire la ponctuation finale multiple`() {
        assertEquals(
            "https://exemple.com/a?b=1",
            WebText.extractFirstUrl("« https://exemple.com/a?b=1… »"),
        )
    }

    @Test
    fun `sans lien renvoie null`() {
        assertNull(WebText.extractFirstUrl("Résume cet article, sans lien."))
        assertNull(WebText.extractFirstUrl(""))
        assertNull(WebText.extractFirstUrl("fichier://etc/passwd"))
    }

    @Test
    fun `plusieurs liens prend le premier`() {
        assertEquals(
            "https://premier.com/x",
            WebText.extractFirstUrl("compare https://premier.com/x et https://second.com/y"),
        )
    }

    @Test
    fun `accepte http simple`() {
        assertEquals("http://exemple.com", WebText.extractFirstUrl("ouvre http://exemple.com"))
    }

    // --- truncateAtSentence --------------------------------------------------

    @Test
    fun `texte court inchange et non tronque`() {
        val page = WebText.truncateAtSentence("Une phrase courte.", 12_000)
        assertEquals("Une phrase courte.", page.text)
        assertFalse(page.truncated)
    }

    @Test
    fun `texte long coupe a la fin d'une phrase`() {
        val text = "Première phrase assez longue pour compter. " +
            "Deuxième phrase encore longue, elle aussi. " +
            "Troisième phrase qui dépasse la limite fixée."
        val page = WebText.truncateAtSentence(text, 60)
        assertTrue(page.truncated)
        assertTrue(page.text.length <= 60)
        assertTrue("doit finir par une ponctuation", page.text.trimEnd().last() in ".!?…")
        assertTrue(page.text.startsWith("Première phrase"))
    }

    @Test
    fun `sans ponctuation coupe a un espace`() {
        val text = "mot ".repeat(200)
        val page = WebText.truncateAtSentence(text, 50)
        assertTrue(page.truncated)
        assertTrue(page.text.length <= 50)
        assertFalse("ne coupe pas un mot en deux", page.text.endsWith("mo"))
    }

    @Test
    fun `plafond par defaut respecte`() {
        val text = "a".repeat(50).chunked(10).joinToString(". ")
        val page = WebText.truncateAtSentence(text, WebText.MAX_PAGE_CHARS)
        assertFalse("12 000 caractères suffisent ici", page.truncated)
        assertTrue(page.text.length <= WebText.MAX_PAGE_CHARS)
    }

    @Test
    fun `texte vide reste vide`() {
        val page = WebText.truncateAtSentence("   ", 100)
        assertEquals("", page.text)
        assertFalse(page.truncated)
    }
}
