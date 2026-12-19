package com.nexus.assistant.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Le texte lu à voix haute ne doit plus contenir de markdown ni de symboles
 * lus littéralement : c'est la cause principale de la voix « mécanique ».
 */
class SpokenTextTest {

    @Test
    fun `le markdown est retire`() {
        assertEquals("Bonjour, je vais bien.", SpokenText.forSpeech("**Bonjour**, je vais bien."))
        assertEquals("Titre du cours", SpokenText.forSpeech("## Titre du cours"))
        // La puce disparaît et la coupure de ligne devient une pause de phrase.
        assertEquals("Premier point. Deuxième point", SpokenText.forSpeech("- Premier point\n- Deuxième point"))
        assertEquals("Une étape. L'autre étape", SpokenText.forSpeech("1. Une étape\n2. L'autre étape"))
        assertEquals("Voici la page.", SpokenText.forSpeech("> Voici la page."))
        assertEquals("Voir la documentation", SpokenText.forSpeech("Voir [la documentation](https://example.org/doc)"))
    }

    @Test
    fun `les liens et le code ne sont pas epeles`() {
        assertFalse(SpokenText.forSpeech("Va sur https://example.org/tres/long/chemin pour voir").contains("http"))
        assertTrue(SpokenText.forSpeech("Va sur https://example.org pour voir").contains("lien"))
        assertFalse(SpokenText.forSpeech("Utilise `print()` en Python").contains("`"))
        assertTrue(SpokenText.forSpeech("Utilise `print()` en Python").contains("print()"))
        assertEquals("", SpokenText.forSpeech("```kotlin\nval x = 1\n```").trim())
    }

    @Test
    fun `les emojis disparaissent`() {
        val spoken = SpokenText.forSpeech("C'est fait ✅ 🎉 !")
        assertTrue(spoken.contains("C'est fait"))
        assertFalse(spoken.contains("✅"))
        assertFalse(spoken.contains("🎉"))
    }

    @Test
    fun `les symboles sont prononcables`() {
        assertEquals("Le taux est de 12 pour cent.", SpokenText.forSpeech("Le taux est de 12 %."))
        assertEquals("Il fait 20 degrés.", SpokenText.forSpeech("Il fait 20 °C."))
        assertEquals("2 plus 2 égal 4.", SpokenText.forSpeech("2+2=4."))
        assertEquals("3 fois 4.", SpokenText.forSpeech("3x4."))
        // L'espace avant « : » est retirée : la synthèse n'en a pas besoin.
        assertEquals("La moitié: 1 sur 2.", SpokenText.forSpeech("La moitié : 1/2."))
        // Formules lues en français naturel (filtre LaTeX du Partie 3).
        assertEquals("x au carré.", SpokenText.forSpeech("x^2."))
        assertEquals("racine de 9 égal 3.", SpokenText.forSpeech("√9 = 3."))
        assertEquals("Le café et le thé.", SpokenText.forSpeech("Le café & le thé."))
    }

    @Test
    fun `les tableaux et le marqueur de memoire sont nettoyes`() {
        val table = SpokenText.forSpeech("| Ville | Temp |\n|---|---|\n| Dakar | 30 |")
        assertFalse(table.contains("|"))
        val memo = SpokenText.forSpeech("[MEMORISE: prénom = Alex] Bonjour Alex, enchanté.")
        assertFalse(memo.contains("MEMORISE"))
        assertTrue(memo.contains("Bonjour Alex"))
    }

    @Test
    fun `les retours a la ligne deviennent des pauses de phrase`() {
        assertEquals("Bonjour. Comment vas-tu?", SpokenText.forSpeech("Bonjour\nComment vas-tu ?"))
    }

    @Test
    fun `un texte trop long est coupe a la phrase`() {
        val long = buildString {
            repeat(20) { append("Voici une phrase complète et utile. ") }
        }
        val spoken = SpokenText.forSpeech(long, maxChars = 120)
        assertTrue(spoken.length <= 121, "la coupe doit rester bornée (mesure: ${spoken.length})")
        assertTrue(spoken.endsWith("."), "on doit couper sur une phrase complète, pas un mot tronqué")
    }

    @Test
    fun `un texte vide reste vide et un texte normal est preserve`() {
        assertEquals("", SpokenText.forSpeech(""))
        assertEquals("", SpokenText.forSpeech("   "))
        assertEquals(
            "Je m'appelle Nexus et je peux ouvrir WhatsApp.",
            SpokenText.forSpeech("Je m'appelle Nexus et je peux ouvrir WhatsApp."),
        )
    }
}
