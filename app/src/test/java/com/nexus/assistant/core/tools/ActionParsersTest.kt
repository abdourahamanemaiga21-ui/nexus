package com.nexus.assistant.core.tools

import com.nexus.assistant.core.ToolResult
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Phase H — tests JVM des parseurs purs (dates/heures, numéros, noms).
 * Horloge fixe : déterminisme total.
 */
class ActionParsersTest {

    // Référence fixe : mardi 16 septembre 2026, 10h00.
    private val now = java.time.LocalDateTime.of(2026, 9, 16, 10, 0)
    private val zone = java.time.ZoneId.of("Africa/Dakar")

    private fun parse(text: String): ActionParsers.ParsedWhen =
        ActionParsers.parseWhen(text, now, zone)

    @Test
    fun `dans 30 minutes produit un instant futur`() {
        val result = parse("dans 30 minutes")
        assertIs<ActionParsers.ParsedWhen.At>(result)
        assertEquals(now.plusMinutes(30).atZone(zone).toInstant().toEpochMilli(), result.epochMillis)
        assertTrue(result.described.contains("30 minutes"))
    }

    @Test
    fun `dans 2 heures est accepte`() {
        val result = parse("dans 2 heures")
        assertIs<ActionParsers.ParsedWhen.At>(result)
    }

    @Test
    fun `a 18h aujourd'hui est futur`() {
        val result = parse("à 18h")
        assertIs<ActionParsers.ParsedWhen.At>(result)
        assertEquals(now.toLocalDate().atTime(18, 0).atZone(zone).toInstant().toEpochMilli(), result.epochMillis)
    }

    @Test
    fun `a 9h aujourd'hui est deja passe - demande de precision`() {
        val result = parse("à 9h")
        assertIs<ActionParsers.ParsedWhen.Invalid>(result)
        assertTrue(result.reason.contains("déjà passé"))
    }

    @Test
    fun `tomorrow at 8am est compris comme demain 8h`() {
        val result = parse("tomorrow at 8am")
        assertIs<ActionParsers.ParsedWhen.At>(result)
        val expected = now.toLocalDate().plusDays(1).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, result.epochMillis)
    }

    @Test
    fun `tonight at 8 est compris comme ce soir 20h`() {
        val result = parse("tonight at 8")
        assertIs<ActionParsers.ParsedWhen.At>(result)
        val expected = now.toLocalDate().atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, result.epochMillis)
    }

    @Test
    fun `demain a 8h produit le bon jour`() {
        val result = parse("demain à 8h")
        assertIs<ActionParsers.ParsedWhen.At>(result)
        val expected = now.toLocalDate().plusDays(1).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, result.epochMillis)
        assertTrue(result.described.contains("demain"))
    }

    @Test
    fun `a 18h30 est precise a la minute`() {
        val result = parse("à 18h30")
        assertIs<ActionParsers.ParsedWhen.At>(result)
        assertEquals(now.toLocalDate().atTime(18, 30).atZone(zone).toInstant().toEpochMilli(), result.epochMillis)
    }

    @Test
    fun `du soir ajoute 12 heures - 8h du soir = 20h`() {
        val result = parse("à 8h du soir")
        assertIs<ActionParsers.ParsedWhen.At>(result)
        assertEquals(now.toLocalDate().atTime(20, 0).atZone(zone).toInstant().toEpochMilli(), result.epochMillis)
    }

    @Test
    fun `midi est compris`() {
        val result = parse("demain midi")
        assertIs<ActionParsers.ParsedWhen.At>(result)
        val expected = now.toLocalDate().plusDays(1).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, result.epochMillis)
    }

    @Test
    fun `jour de la semaine - prochain samedi`() {
        val result = parse("samedi à 15h")
        assertIs<ActionParsers.ParsedWhen.At>(result)
        // 16/9/2026 est un mardi → samedi = 19/9.
        val expected = java.time.LocalDate.of(2026, 9, 19).atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, result.epochMillis)
    }

    @Test
    fun `texte vide est invalide`() {
        val result = parse("")
        assertIs<ActionParsers.ParsedWhen.Invalid>(result)
    }

    @Test
    fun `texte sans temps est invalide avec aide`() {
        val result = parse("un truc")
        assertIs<ActionParsers.ParsedWhen.Invalid>(result)
        assertTrue(result.reason.contains("Dis par exemple"))
    }

    // --- Durées d'événement ------------------------------------------------------

    @Test
    fun `duree par defaut une heure`() {
        assertEquals(60L, ActionParsers.parseDurationMinutes("cours de maths"))
    }

    @Test
    fun `duree explicite pendant 90 minutes`() {
        assertEquals(90L, ActionParsers.parseDurationMinutes("réunion pendant 90 minutes"))
    }

    @Test
    fun `duree explicite pendant 2h`() {
        assertEquals(120L, ActionParsers.parseDurationMinutes("travail pendant 2h"))
    }

    // --- Numéros ----------------------------------------------------------------------

    @Test
    fun `numero explicite detecte`() {
        assertEquals("76 12 34 56", ActionParsers.extractExplicitNumber("appelle le 76 12 34 56"))
    }

    @Test
    fun `texte sans numero retourne null`() {
        assertEquals(null, ActionParsers.extractExplicitNumber("appelle maman"))
    }

    @Test
    fun `isExplicitNumber accepte un numero pur`() {
        assertTrue(ActionParsers.isExplicitNumber("+221 76 12 34 56"))
    }

    @Test
    fun `isExplicitNumber refuse un nom`() {
        assertTrue(!ActionParsers.isExplicitNumber("maman"))
    }

    // --- Noms ---------------------------------------------------------------------------

    @Test
    fun `normalisation retire accents et casse`() {
        assertEquals("maman", ActionParsers.normalizeName("Maman"))
        assertEquals("rene", ActionParsers.normalizeName("René"))
        assertEquals("marie claire", ActionParsers.normalizeName("Marie-Claire  "))
    }

    @Test
    fun `filtre de contacts insensible a la casse et aux accents`() {
        val names = listOf("Maman", "René Dupont", "Marie-Claire")
        assertTrue(ActionParsers.filterContacts(names, "rene").contains("René Dupont"))
        assertTrue(ActionParsers.filterContacts(names, "MAMAN").contains("Maman"))
    }
}
