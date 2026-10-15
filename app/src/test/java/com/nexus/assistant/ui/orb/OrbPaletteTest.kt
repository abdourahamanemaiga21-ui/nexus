package com.nexus.assistant.ui.orb

import com.nexus.assistant.core.local.CoreState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Palettes d'orbe et orbe dynamique — 100 % JVM, sans Android :
 * registre des couleurs, mélange de teinte, et signature visuelle de chaque
 * état réel de Nexus (ajoutée à tous les styles par le moteur).
 */
class OrbPaletteTest {

    // --- Registre des couleurs ------------------------------------------------

    @Test
    fun registryHoldsEightPalettesIndexedByPosition() {
        assertEquals(8, OrbPalettes.list.size)
        OrbPalettes.list.forEachIndexed { index, palette ->
            assertEquals(
                "at(i) doit rendre la i-ème palette",
                palette,
                OrbPalettes.at(index),
            )
        }
        assertEquals(7, OrbPalettes.lastIndex)
    }

    @Test
    fun firstFourPalettesKeepTheirHistoricalOrder() {
        // settings.orbTheme persisté avant l'ajout des couleurs : 0..3 doivent
        // garder exactement la même couleur.
        assertEquals(listOf("Violet", "Océan", "Émeraude", "Braise"), OrbPalettes.list.take(4).map { it.nameFr })
    }

    @Test
    fun everyPaletteIsNamedInBothLanguagesAndUnique() {
        OrbPalettes.list.forEach { palette ->
            assertTrue("nom FR manquant", palette.nameFr.isNotBlank())
            assertTrue("nom EN manquant", palette.nameEn.isNotBlank())
        }
        assertEquals(8, OrbPalettes.list.map { it.nameFr }.distinct().size)
        assertEquals(8, OrbPalettes.list.map { it.nameEn }.distinct().size)
    }

    @Test
    fun everyPaletteIsOpaqueAndItsAccentDiffersFromItsDeep() {
        OrbPalettes.list.forEach { palette ->
            listOf(palette.accent, palette.heart, palette.deep, palette.spark, palette.danger).forEach { color ->
                assertEquals(
                    "couleur non opaque : ${color.toString(16)}",
                    0xFFL,
                    (color shr 24) and 0xFF,
                )
            }
            assertTrue(
                "l'accent et le fond profond doivent différer (${palette.nameFr})",
                palette.accent != palette.deep,
            )
        }
    }

    @Test
    fun outOfRangeIndexFallsBackToFirstPalette() {
        // Un index persisté par une version antérieure ne doit jamais planter.
        assertEquals(OrbPalettes.list.first(), OrbPalettes.at(-1))
        assertEquals(OrbPalettes.list.first(), OrbPalettes.at(999))
    }

    // --- Mélange --------------------------------------------------------------

    @Test
    fun blendStaysUnchangedAtZeroAndSwitchesAtOne() {
        val base = OrbPalettes.at(2)
        assertEquals(base, base.blendToward(0xFF123456L, 0f))
        assertEquals(0xFF123456L, base.blendToward(0xFF123456L, 1f).accent)
    }

    @Test
    fun blendMovesEachChannelProportionally() {
        val base = OrbPalettes.at(0)
        val mixed = base.blendToward(0xFF000000L, 0.5f)
        // Chaque canal de l'accent doit se rapprocher du noir de moitié.
        listOf(16, 8, 0).forEach { shift ->
            val from = (base.accent shr shift) and 0xFF
            val to = (mixed.accent shr shift) and 0xFF
            assertEquals("canal ${shift / 8}", (from / 2).toLong(), to)
        }
    }

    // --- Orbe dynamique -------------------------------------------------------

    @Test
    fun idleKeepsTheChosenColourEvenWhenDynamic() {
        OrbPalettes.list.forEach { palette ->
            assertEquals(
                "au repos, la couleur choisie doit être rendue telle quelle",
                palette,
                OrbPalettes.effective(palette, CoreState.IDLE, dynamic = true),
            )
        }
    }

    @Test
    fun dynamicOffAlwaysKeepsTheChosenColour() {
        CoreState.entries.forEach { state ->
            assertEquals(
                OrbPalettes.at(3),
                OrbPalettes.effective(OrbPalettes.at(3), state, dynamic = false),
            )
        }
    }

    @Test
    fun everyActiveStateHasItsOwnColour() {
        val tints = CoreState.entries.mapNotNull { OrbPalettes.stateColor(it) }
        assertNull("le repos ne teinte pas", OrbPalettes.stateColor(CoreState.IDLE))
        assertEquals("chaque état actif a sa propre couleur", tints.size, tints.distinct().size)
        CoreState.entries
            .filter { it != CoreState.IDLE }
            .forEach { assertNotNull("état sans couleur : $it", OrbPalettes.stateColor(it)) }
    }

    @Test
    fun dynamicOrbTakesTheColourOfTheRealState() {
        val base = OrbPalettes.at(1)
        CoreState.entries.filter { it != CoreState.IDLE }.forEach { state ->
            val tinted = OrbPalettes.effective(base, state, dynamic = true)
            assertFalse("l'état $state doit changer la couleur", tinted.accent == base.accent)
        }
    }

    @Test
    fun failureIsTheMostVisibleTint() {
        val base = OrbPalettes.at(0)
        val error = OrbPalettes.effective(base, CoreState.ERROR, dynamic = true)
        // 0.85 de mélange vers le rouge d'alerte : plus franc que tout autre état.
        assertTrue(
            "une panne doit virer au rouge",
            OrbPalettes.stateBlend(CoreState.ERROR) > OrbPalettes.stateBlend(CoreState.LISTENING),
        )
        val red = (error.accent shr 16) and 0xFF
        val blue = error.accent and 0xFF
        assertTrue("rouge dominant attendu, obtenu ${error.accent.toString(16)}", red > blue)
    }

    // --- Signature visuelle des états ----------------------------------------

    @Test
    fun stateOverlayIsEmptyAtRestAndNonEmptyWhenActive() {
        CoreState.entries.forEach { state ->
            val scene = OrbRenderer.render(OrbFrame(1_200, state), style = 0)
            val overlay = OrbRenderer.stateOverlay(environmentFor(state))
            if (state == CoreState.IDLE) {
                assertTrue("aucun décor d'état au repos", overlay.isEmpty())
            } else {
                assertTrue("l'état $state doit avoir une signature", overlay.isNotEmpty())
            }
            assertTrue("la scène de $state doit rester dessinable", scene.isNotEmpty())
            overlay.forEach { primitive ->
                assertTrue("alpha hors bornes : ${primitive.alpha}", primitive.alpha in 0f..1f)
            }
        }
    }

    @Test
    fun stateOverlaysDifferFromEachOther() {
        val scenes = CoreState.entries
            .filter { it != CoreState.IDLE }
            .map { OrbRenderer.stateOverlay(environmentFor(it)) }
        assertEquals("chaque état doit se distinguer", scenes.size, scenes.distinct().size)
    }

    @Test
    fun stateOverlayIsPureAndAnimatesWithTime() {
        val a = OrbRenderer.stateOverlay(environmentFor(CoreState.THINKING, timeMs = 0))
        val b = OrbRenderer.stateOverlay(environmentFor(CoreState.THINKING, timeMs = 0))
        val later = OrbRenderer.stateOverlay(environmentFor(CoreState.THINKING, timeMs = 1_500))
        assertEquals("le décor doit être pur", a, b)
        assertFalse("le décor doit bouger", a == later)
    }

    @Test
    fun pickerLabelsAreLocalized() {
        assertEquals("COULEUR", orbPickerColourLabel(french = true))
        assertEquals("COLOUR", orbPickerColourLabel(french = false))
    }

    /** Environnement du moteur pour un état donné (mêmes réglages que render). */
    private fun environmentFor(state: CoreState, timeMs: Long = 900): OrbEnv = OrbEnv(
        t = timeMs / 1000f,
        spin = timeMs / 1000f * 2.4f,
        glow = 0.9f,
        breathe = 1f,
        level = 0.5f,
        state = state,
        active = state != CoreState.IDLE && state != CoreState.ERROR,
    )
}
