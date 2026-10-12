package com.nexus.assistant.ui.math

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Analyse des formules : ce qui doit être reconnu comme mathématiques, ce qui
 * doit rester du texte ordinaire, et la structure produite (fraction,
 * exposant, racine, indice).
 */
class MathParserTest {

    /** Éléments de premier niveau d'une ligne analysée (une ligne = un nœud). */
    private fun atoms(text: String): List<MathNode> = when (val node = MathParser.parse(text)) {
        is MathNode.Row -> node.children
        else -> listOf(node)
    }

    /** Le nœud unique sous une suite éventuellement emballée dans une ligne. */
    private fun MathNode.only(): MathNode = if (this is MathNode.Row) children.single() else this

    @Test
    fun `les indices de detection sont stricts`() {
        assertTrue(MathParser.looksMathematical("\\frac{1}{2} + \\frac{3}{4}"))
        assertTrue(MathParser.looksMathematical("x^2 + 1"))
        assertTrue(MathParser.looksMathematical("\\sqrt{9} = 3"))
        assertTrue(MathParser.looksMathematical("La masse vaut 3/4 de la totalité."))
        assertTrue(MathParser.looksMathematical("H_2O"))
        assertFalse(MathParser.looksMathematical("Bonjour, comment vas-tu ?"))
        assertFalse(MathParser.looksMathematical("Rendez-vous le 12/03/2026"))
        assertFalse(MathParser.looksMathematical("Voir https://example.org/a/b/c"))
        assertFalse(MathParser.looksMathematical("et/ou"))
    }

    @Test
    fun `une fraction latex devient une vraie fraction`() {
        val node = atoms("\\frac{1}{2}")
        assertIs<MathNode.Fraction>(node.single())
        val fraction = node.single() as MathNode.Fraction
        assertEquals(MathNode.Text("1"), fraction.numerator)
        assertEquals(MathNode.Text("2"), fraction.denominator)
    }

    @Test
    fun `une fraction simple de texte devient une fraction`() {
        val node = atoms("3/4")
        assertIs<MathNode.Fraction>(node.single())
    }

    @Test
    fun `une date n est jamais une fraction`() {
        val node = atoms("12/03/2026")
        assertTrue(node.all { it !is MathNode.Fraction })
    }

    @Test
    fun `un exposant s attache a la base`() {
        val node = atoms("x^2")
        val power = node.single()
        assertIs<MathNode.Power>(power)
        assertEquals(MathNode.Text("x"), power.base)
        assertEquals(MathNode.Text("2"), power.exponent)
    }

    @Test
    fun `un exposant entre accolades garde son contenu`() {
        val node = atoms("x^{10}")
        val power = node.single() as MathNode.Power
        assertEquals(MathNode.Text("10"), power.exponent)
    }

    @Test
    fun `un indice chimique est reconnu`() {
        val node = atoms("H_2O")
        val sub = node.first { it is MathNode.Subscript } as MathNode.Subscript
        assertEquals(MathNode.Text("H"), sub.base)
        assertEquals(MathNode.Text("2"), sub.index)
        // Le « O » reste du texte normal, collé à l'indice.
        assertTrue(node.any { it is MathNode.Text && it.value.contains("O") })
    }

    @Test
    fun `une racine est reconnue en latex et en symbole`() {
        val latex = atoms("\\sqrt{9}").single()
        assertIs<MathNode.Root>(latex)
        assertEquals(MathNode.Text("9"), latex.radicand)

        val symbol = atoms("√25").single()
        assertIs<MathNode.Root>(symbol)
        assertEquals(MathNode.Text("25"), symbol.radicand)

        val cubic = atoms("\\sqrt[3]{8}").single() as MathNode.Root
        assertEquals(MathNode.Text("3"), cubic.degree)
        assertEquals(MathNode.Text("8"), cubic.radicand)
    }

    @Test
    fun `les symboles latex deviennent de vrais symboles`() {
        assertEquals(
            listOf(MathNode.Symbol("×"), MathNode.Symbol("π"), MathNode.Symbol("≤")),
            atoms("\\times\\pi\\le"),
        )
    }

    @Test
    fun `le texte ordinaire n est jamais deforme`() {
        val text = "La réponse est 42, voilà tout."
        val node = MathParser.parse(text)
        assertEquals(MathNode.Text(text), node)
    }

    @Test
    fun `texte et formule cohabitent sur une ligne`() {
        val node = atoms("La moitié vaut 1/2 du total.")
        assertTrue(node.any { it is MathNode.Text && it.value.contains("La moitié vaut") })
        assertTrue(node.any { it is MathNode.Fraction })
        assertTrue(node.any { it is MathNode.Text && it.value.contains("du total.") })
    }

    @Test
    fun `une formule combinee reste stable`() {
        // \frac{\sqrt{x^2}}{2} : fraction dont le numérateur contient une racine.
        val node = atoms("\\frac{\\sqrt{x^2}}{2}")
        val fraction = node.single() as MathNode.Fraction
        assertIs<MathNode.Root>(fraction.numerator)
        val root = fraction.numerator as MathNode.Root
        val power = root.radicand.only() as MathNode.Power
        assertEquals(MathNode.Text("x"), power.base)
    }
}
