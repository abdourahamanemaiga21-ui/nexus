package com.nexus.assistant.core.local

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Qualité du texte : aucun marqueur technique, aucun préfixe de rôle, aucune
 * répétition parasite ne doit atteindre la conversation — et surtout, le sens
 * et le style de la réponse doivent rester intacts.
 */
class ResponseTextTest {

    @Test
    fun `les marqueurs internes sont retires`() {
        val cleaned = ResponseText.clean("[MEMORISE: prénom = Alex] Bonjour Alex.")
        assertFalse(cleaned.contains("MEMORISE"))
        assertTrue(cleaned.contains("Bonjour Alex."))

        val professor = ResponseText.clean("Posons le calcul. [Votre utilisateur est en mode professeur : répondez en professeur.] 2 + 2 = 4.")
        assertFalse(professor.contains("professeur :"))
        assertTrue(professor.contains("2 + 2 = 4"))
    }

    @Test
    fun `les prefixes de role disparaissent`() {
        assertEquals("Bonjour, comment puis-je aider ?", ResponseText.clean("Nexus: Bonjour, comment puis-je aider ?"))
        assertEquals("Voici la réponse.", ResponseText.clean("Assistant : Voici la réponse."))
        assertEquals("Il est 14 heures.", ResponseText.clean("Réponse — Il est 14 heures."))
        assertEquals("Gemini est un modèle.", ResponseText.clean("Gemini est un modèle."))
    }

    @Test
    fun `les consignes recopiees sont retirees`() {
        val cleaned = ResponseText.clean("Réponds en français. Aucun markdown. Voici la météo de Dakar : 30 degrés.")
        assertFalse(cleaned.contains("Aucun markdown"))
        assertTrue(cleaned.startsWith("Voici la météo"))
    }

    @Test
    fun `les repetitions de phrases et de mots sont supprimees`() {
        assertEquals(
            "Nexus peut ouvrir WhatsApp.",
            ResponseText.clean("Nexus peut ouvrir WhatsApp. Nexus peut ouvrir WhatsApp."),
        )
        assertEquals("Je vais ouvrir la galerie.", ResponseText.clean("Je vais ouvrir la la galerie."))
        assertEquals("Il est prêt.", ResponseText.clean("Il est est prêt."))
        assertEquals("C'est très très bien.", ResponseText.clean("C'est très très bien."))
    }

    @Test
    fun `les balises et la ponctuation sont nettoyees`() {
        assertFalse(ResponseText.clean("Voici <b>le</b> résultat.").contains("<"))
        assertEquals("Super !", ResponseText.clean("Super !!!"))
        assertEquals("Vraiment ?", ResponseText.clean("Vraiment ???"))
        assertEquals("Bonjour, merci.", ResponseText.clean("Bonjour,merci."))
        assertEquals("Bonjour, merci.", ResponseText.clean("Bonjour  ,  merci."))
        assertEquals("Il est 12:30.", ResponseText.clean("Il est 12:30."))
    }

    @Test
    fun `une reponse normale est preservee telle quelle`() {
        val normal = "La photosynthèse convertit la lumière en énergie chimique. Les plantes l'utilisent pour produire du glucose."
        assertEquals(normal, ResponseText.clean(normal))
    }

    @Test
    fun `un texte vide reste vide mais cleanOrOriginal garde l original`() {
        assertEquals("", ResponseText.clean("   "))
        assertEquals("[MEMORISE: x]", ResponseText.cleanOrOriginal("[MEMORISE: x]"))
    }
}
