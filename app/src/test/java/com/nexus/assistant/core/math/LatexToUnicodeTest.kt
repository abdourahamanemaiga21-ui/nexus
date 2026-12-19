package com.nexus.assistant.core.math

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Partie 3 — plus jamais de LaTeX brut à l'écran, et des formules prononcées
 * en français naturel.
 */
class LatexToUnicodeTest {

    @Test
    fun `fraction latex devient une fraction lisible`() {
        assertEquals("½", LatexToUnicode.toUnicode("""\frac{1}{2}"""))
        assertEquals("x/(x+1)", LatexToUnicode.toUnicode("""\frac{x}{x+1}"""))
    }

    @Test
    fun `racine latex devient un vrai symbole`() {
        assertEquals("√3", LatexToUnicode.toUnicode("""\sqrt{3}"""))
        assertEquals("∛8", LatexToUnicode.toUnicode("""\sqrt[3]{8}"""))
        assertEquals("√(x+1)", LatexToUnicode.toUnicode("""\sqrt{x+1}"""))
    }

    @Test
    fun `exposants et indices deviennent unicode`() {
        assertEquals("x²", LatexToUnicode.toUnicode("""x^{2}"""))
        assertEquals("π r²", LatexToUnicode.toUnicode("""\pi r^2"""))
        assertEquals("H₂O", LatexToUnicode.toUnicode("H_2O"))
        assertEquals("aⁿ⁺¹", LatexToUnicode.toUnicode("""a^{n+1}"""))
    }

    @Test
    fun `symboles latex deviennent des symboles reels`() {
        assertEquals("2 × 3 ≤ 7", LatexToUnicode.toUnicode("""2\times 3 \le 7"""))
        assertEquals("a ≠ b", LatexToUnicode.toUnicode("""a \ne b"""))
        assertEquals("π ≈ 3,14", LatexToUnicode.toUnicode("""\pi \approx 3,14"""))
    }

    @Test
    fun `aucune barre oblique inverse ni accolade ne survit`() {
        val raw = """La formule est $\frac{1}{2}$ et \sqrt{9} plus x^{2} \times \pi$."""
        val out = LatexToUnicode.toUnicode(raw)
        assertFalse(out.contains("\\"), out)
        assertFalse(out.contains("{"), out)
        assertFalse(out.contains("}"), out)
        assertFalse(out.contains("$"), out)
    }

    @Test
    fun `accolades simples retirees dans une formule`() {
        // Régression testée sur l'appareil : le motif de ce nettoyage finissait
        // par une accolade NON échappée (« …)} »). Sur Android (moteur ICU),
        // l'initialisation levait PatternSyntaxException, donc toute réponse
        // plantait à l'affichage. Ce cas doit continuer de produire du texte.
        assertEquals("π x + 1", LatexToUnicode.toUnicode("""\pi {x + 1}"""))
    }

    @Test
    fun `texte ordinaire intact`() {
        val text = "Rendez-vous demain à 15h chez le médecin, apporte le dossier."
        assertEquals(text, LatexToUnicode.toUnicode(text))
        assertEquals(text, LatexToUnicode.toSpeech(text))
    }

    @Test
    fun `et ou et url ne sont pas deformes`() {
        val text = "Va sur https://example.org/a/b et/ou https://example.org/c"
        assertEquals(text, LatexToUnicode.toUnicode(text))
    }

    @Test
    fun `lecture parlee en francais naturel`() {
        assertEquals("racine de 3 plus 2", LatexToUnicode.toSpeech("""\sqrt{3} + 2"""))
        // Une équation simple est lue en mots, jamais en signes.
        assertEquals("2 plus 3 égal 5", LatexToUnicode.toSpeech("2 + 3 = 5"))
        assertEquals("1 sur 2", LatexToUnicode.toSpeech("""\frac{1}{2}"""))
        assertEquals("x au carré", LatexToUnicode.toSpeech("""x^{2}"""))
        assertEquals("3 fois 4", LatexToUnicode.toSpeech("""3 \times 4"""))
        assertEquals("pi", LatexToUnicode.toSpeech("""\pi"""))
    }

    @Test
    fun `symboles unicode deja presents sont prononces`() {
        val spoken = LatexToUnicode.toSpeech("L'aire vaut πr² et √16 = 4")
        assertTrue(spoken.contains("pi"), spoken)
        assertTrue(spoken.contains("au carré"), spoken)
        assertTrue(spoken.contains("racine de"), spoken)
    }

    @Test
    fun `la conversion unicode est idempotente`() {
        val once = LatexToUnicode.toUnicode("""\frac{3}{4} + \sqrt{2}""")
        assertEquals(once, LatexToUnicode.toUnicode(once))
    }
}
