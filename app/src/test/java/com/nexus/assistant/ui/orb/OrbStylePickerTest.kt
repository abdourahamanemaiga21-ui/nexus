package com.nexus.assistant.ui.orb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 3 — sélecteur « STYLE DE L'ORBE » : tests JVM des helpers purs
 * (titre localisé) et de l'intégrité du registre que le sélecteur parcourt.
 */
class OrbStylePickerTest {

    @Test
    fun titleIsLocalized() {
        assertEquals("STYLE DE L'ORBE", orbPickerTitle(french = true))
        assertEquals("ORB STYLE", orbPickerTitle(french = false))
    }

    @Test
    fun everyRegistryStyleHasItsListIndexAsId() {
        // Le picker affiche la grille dans l'ordre de la liste et sélectionne
        // par id : l'index persisté (settings.orbStyle) doit correspondre.
        OrbStyles.all.forEachIndexed { index, style ->
            assertEquals("l'id du style doit être son index", index, style.id)
        }
    }

    @Test
    fun everyStyleHasBothLocalizations() {
        OrbStyles.all.forEach { style ->
            assertTrue("nom FR manquant", style.nameFr.isNotBlank())
            assertTrue("nom EN manquant", style.nameEn.isNotBlank())
        }
    }

    @Test
    fun styleNamesAreUniqueInEachLanguage() {
        assertEquals(OrbStyles.all.size, OrbStyles.all.map { it.nameFr }.distinct().size)
        assertEquals(OrbStyles.all.size, OrbStyles.all.map { it.nameEn }.distinct().size)
    }

    @Test
    fun outOfRangeSelectionFallsBackToFirstStyle() {
        // Le sélecteur peut recevoir un index persisté par une version antérieure.
        assertEquals(OrbStyles.all.first(), OrbStyles.at(-1))
        assertEquals(OrbStyles.all.first(), OrbStyles.at(999))
    }
}
