package com.nexus.assistant.core.tools

import com.nexus.assistant.core.local.LocalIntent
import com.nexus.assistant.core.local.LocalIntentEngine
import com.nexus.assistant.core.local.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Partie 2c — rappels et agenda NATIFS.
 *
 * Règle verrouillée : un rappel dans les 24 h part dans l'application Horloge
 * (vraie sonnerie) ; au-delà, Android ne sait pas viser une date avec une
 * alarme d'horloge — le rappel devient un événement de calendrier avec rappel
 * Android. Aucun rappel n'est annoncé sans être réellement programmé.
 */
class ReminderPlannerTest {

    private val zone = java.time.ZoneId.of("Africa/Dakar")

    /** Mardi 16 septembre 2026, 10h00 (Dakar = UTC). */
    private val now = 1_789_552_800_000L

    private fun at(hours: Int, minutes: Int = 0): Long =
        java.time.LocalDateTime.of(2026, 9, 16, hours, minutes)
            .atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `rappel dans moins de 24 h - alarme Horloge a la bonne heure`() {
        val plan = ReminderPlanner.plan(at(18), "appeler Maman", now, zone)
        val alarm = assertIs<ReminderPlanner.Plan.ClockAlarm>(plan)
        assertEquals(18, alarm.hour)
        assertEquals(0, alarm.minute)
        assertTrue(alarm.label.contains("appeler Maman"), alarm.label)
    }

    @Test
    fun `rappel a plus de 24 h - evenement de calendrier`() {
        val inThreeDays = at(9) + 3L * 24 * 3600 * 1000
        val plan = ReminderPlanner.plan(inThreeDays, "payer la facture", now, zone)
        val event = assertIs<ReminderPlanner.Plan.CalendarEvent>(plan)
        assertEquals(inThreeDays, event.startMillis)
        assertTrue(event.endMillis > event.startMillis)
        assertTrue(event.title.contains("payer la facture"))
    }

    @Test
    fun `annonce - l endroit reel du rappel est dit`() {
        val clockPlan = ReminderPlanner.plan(at(18), "appeler Maman", now, zone)
        assertTrue(ReminderPlanner.announce(clockPlan, "aujourd'hui à 18h").contains("Horloge"))
        val calendarPlan = ReminderPlanner.plan(at(9) + 5L * 24 * 3600 * 1000, "x", now, zone)
        assertTrue(ReminderPlanner.announce(calendarPlan, "dans 5 jours").contains("calendrier"))
    }

    // --- Fenêtres d'agenda -------------------------------------------------------

    private val today = java.time.LocalDateTime.of(2026, 9, 16, 10, 0)
    private fun window(question: String) = AgendaWindow.resolve(question, today, zone)

    @Test
    fun `agenda demain - fenetre du lendemain`() {
        val (from, to, label) = window("qu'est-ce que j'ai demain ?")
        assertEquals("demain", label)
        assertEquals(
            java.time.LocalDateTime.of(2026, 9, 17, 0, 0).atZone(zone).toInstant().toEpochMilli(),
            from,
        )
        assertEquals(
            java.time.LocalDateTime.of(2026, 9, 18, 0, 0).atZone(zone).toInstant().toEpochMilli(),
            to,
        )
    }

    @Test
    fun `agenda sans precision - aujourd hui`() {
        val (_, _, label) = window("mon agenda")
        assertEquals("aujourd'hui", label)
    }

    @Test
    fun `agenda semaine - sept jours`() {
        val (from, to, label) = window("mes rendez-vous cette semaine")
        assertEquals("cette semaine", label)
        assertEquals(7 * 24 * 3600_000L, to - from)
    }

    @Test
    fun `agenda jour nomme - prochaine occurrence`() {
        val (from, _, label) = window("mes rendez-vous vendredi")
        val fromDate = java.time.Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
        assertEquals(java.time.DayOfWeek.FRIDAY, fromDate.dayOfWeek)
        assertEquals("le 18/9", label)
    }

    @Test
    fun `agenda vide - la periode est dite libre`() {
        val text = AgendaWindow.describe(emptyList(), "demain", zone)
        assertTrue(text.contains("libre"), text)
    }

    @Test
    fun `agenda avec evenements - heure locale et titre`() {
        val entries = listOf(
            CalendarEntry("Cours de maths", at(15), at(16), location = "Salle 3"),
            CalendarEntry("Sport", at(18), at(19)),
        )
        val text = AgendaWindow.describe(entries, "aujourd'hui", zone)
        assertTrue(text.contains("15h00 — Cours de maths (Salle 3)"), text)
        assertTrue(text.contains("18h00 — Sport"), text)
    }

    // --- Reconnaissance locale ---------------------------------------------------

    @Test
    fun `la question d agenda devient un intent de lecture`() {
        val intent = LocalIntentEngine.match("qu'est-ce que j'ai demain ?", Locale.FR)
        val agenda = assertIs<LocalIntent.Agenda>(intent)
        assertTrue(agenda.question.contains("demain"), agenda.question)
    }

    @Test
    fun `une creation d evenement reste une creation`() {
        val intent = LocalIntentEngine.match("ajoute un rendez-vous chez le médecin demain à 15h", Locale.FR)
        assertIs<LocalIntent.CalendarEvent>(intent)
    }
}
