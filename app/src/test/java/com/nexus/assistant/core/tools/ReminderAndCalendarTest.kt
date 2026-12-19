package com.nexus.assistant.core.tools

import com.nexus.assistant.core.ToolResult
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Phase H — tests JVM de ReminderManager et CalendarManager (rappels locaux
 * et événements, gateways factices, horloge fixe).
 */
class ReminderAndCalendarTest {

    /** Horloge fixe : mardi 16 septembre 2026, 10h00. */
    private val fixedClock = Clock { 1_789_552_800_000L } // 2026-09-16T10:00:00Z
    private val zone = java.time.ZoneId.of("Africa/Dakar")

    /** Scheduler factice : rappels programmés enregistrés. */
    private class FakeScheduler(
        private val result: ToolResult = ToolResult.Success("Rappel programmé."),
    ) : ReminderScheduler {
        val scheduled = mutableListOf<Triple<Int, Long, String>>()
        private var id = 0
        override fun schedule(id: Int, fireAtMillis: Long, title: String, body: String): ToolResult {
            scheduled += Triple(id, fireAtMillis, body)
            return result
        }
        override fun scheduledIds(): List<Int> = scheduled.map { it.first }
    }

    /** CalendarLauncher factice : événements pré-remplis enregistrés. */
    private class FakeCalendar : CalendarLauncher {
        val inserted = mutableListOf<Quadruple>()
        data class Quadruple(val start: Long, val end: Long, val title: String, val description: String?)
        override fun insert(startMillis: Long, endMillis: Long, title: String, description: String?, location: String?): ToolResult {
            inserted += Quadruple(startMillis, endMillis, title, description)
            return ToolResult.Success("J'ai préparé l'événement.")
        }
    }

    // --- ReminderManager -------------------------------------------------------------

    private suspend fun ReminderManager.exec(task: String): ToolResult =
        execute(com.nexus.assistant.core.NexusAction(com.nexus.assistant.core.NexusIntent.REMINDER, name, mapOf("task" to task)))

    @Test
    fun `sans scheduler l outil est indisponible`(): Unit = runBlocking {
        val result = ReminderManager(null).exec("réviser à 18h")
        assertIs<ToolResult.Unavailable>(result)
    }

    @Test
    fun `rappel avec heure explicite est programme`(): Unit = runBlocking {
        val scheduler = FakeScheduler()
        val result = ReminderManager(scheduler, fixedClock, zone).exec("de réviser les maths à 18h")
        assertIs<ToolResult.Success>(result)
        assertEquals(1, scheduler.scheduled.size)
        assertTrue(scheduler.scheduled.first().third.contains("réviser les maths"))
        assertTrue(result.message.contains("réviser les maths"))
    }

    @Test
    fun `rappel avec delai relatif est programme`(): Unit = runBlocking {
        val scheduler = FakeScheduler()
        val result = ReminderManager(scheduler, fixedClock, zone).exec("de prendre mon sac dans 30 minutes")
        assertIs<ToolResult.Success>(result)
        assertEquals(1, scheduler.scheduled.size)
    }

    @Test
    fun `rappel sans moment demande une precision sans programmer`(): Unit = runBlocking {
        val scheduler = FakeScheduler()
        val result = ReminderManager(scheduler, fixedClock, zone).exec("de réviser les maths")
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `rappel vide produit INVALID_INPUT`(): Unit = runBlocking {
        val result = ReminderManager(FakeScheduler(), fixedClock, zone).exec("")
        assertIs<ToolResult.InvalidInput>(result)
    }

    @Test
    fun `date passee refusee sans programmer`(): Unit = runBlocking {
        val scheduler = FakeScheduler()
        // 9h est passé (horloge fixée à 10h) → refus honnête.
        val result = ReminderManager(scheduler, fixedClock, zone).exec("de réviser à 9h")
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `moment irreel refuse`(): Unit = runBlocking {
        val scheduler = FakeScheduler()
        val result = ReminderManager(scheduler, fixedClock, zone).exec("de réviser dans 99999 heures")
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    // --- splitTask ---------------------------------------------------------------------

    @Test
    fun `splitTask separe la tache du moment`() {
        val manager = ReminderManager(FakeScheduler(), fixedClock, zone)
        val (task, whenText) = manager.splitTask("de réviser les maths à 18h")
        assertEquals("réviser les maths", task)
        assertEquals("à 18h", whenText)
    }

    @Test
    fun `splitTask gere le delai relatif`() {
        val manager = ReminderManager(FakeScheduler(), fixedClock, zone)
        val (task, whenText) = manager.splitTask("de prendre mon sac dans 30 minutes")
        assertEquals("prendre mon sac", task)
        assertEquals("dans 30 minutes", whenText)
    }

    @Test
    fun `splitTask gere demain`() {
        val manager = ReminderManager(FakeScheduler(), fixedClock, zone)
        val (task, whenText) = manager.splitTask("de prendre mon sac demain à 8h")
        assertEquals("prendre mon sac", task)
        assertTrue(whenText.startsWith("demain"))
    }

    // --- CalendarManager -----------------------------------------------------------------

    private suspend fun CalendarManager.exec(event: String): ToolResult =
        execute(com.nexus.assistant.core.NexusAction(com.nexus.assistant.core.NexusIntent.CALENDAR, name, mapOf("event" to event)))

    @Test
    fun `sans gateway l outil est indisponible`(): Unit = runBlocking {
        val result = CalendarManager(null).exec("cours demain à 15h")
        assertIs<ToolResult.Unavailable>(result)
    }

    @Test
    fun `evenement avec titre et moment est prepare`(): Unit = runBlocking {
        val calendar = FakeCalendar()
        val result = CalendarManager(calendar, fixedClock, zone).exec("cours de maths demain à 15h")
        assertIs<ToolResult.Success>(result)
        val event = calendar.inserted.single()
        assertEquals("cours de maths", event.title)
        assertTrue(event.end > event.start, "fin après début")
        assertTrue(result.message.contains("Vérifie"), "l'utilisateur est invité à vérifier")
    }

    @Test
    fun `evenement sans moment demande une precision`(): Unit = runBlocking {
        val calendar = FakeCalendar()
        val result = CalendarManager(calendar, fixedClock, zone).exec("cours de maths")
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(calendar.inserted.isEmpty())
    }

    @Test
    fun `evenement sans titre demande le titre`(): Unit = runBlocking {
        val calendar = FakeCalendar()
        val result = CalendarManager(calendar, fixedClock, zone).exec("demain à 15h")
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(calendar.inserted.isEmpty())
    }

    @Test
    fun `evenement dure une heure par defaut`(): Unit = runBlocking {
        val calendar = FakeCalendar()
        CalendarManager(calendar, fixedClock, zone).exec("cours demain à 15h")
        val event = calendar.inserted.single()
        assertEquals(60L * 60_000, event.end - event.start)
    }

    @Test
    fun `evenement duree explicite est respectee`(): Unit = runBlocking {
        val calendar = FakeCalendar()
        CalendarManager(calendar, fixedClock, zone).exec("réunion demain à 15h pendant 90 minutes")
        val event = calendar.inserted.single()
        assertEquals(90L * 60_000, event.end - event.start)
    }

    @Test
    fun `splitEvent separe le titre du moment`() {
        val manager = CalendarManager(FakeCalendar(), fixedClock, zone)
        val (title, whenText) = manager.splitEvent("cours de maths demain à 15h")
        assertEquals("cours de maths", title)
        assertTrue(whenText.contains("demain"))
    }

    // --- Partie 2c : chemins NATIFS (Horloge + CalendarContract) ---------------------

    /** Horloge native factice : alarmes et minuteurs réellement demandés. */
    private class FakeClockGateway : NativeClockGateway {
        val alarms = mutableListOf<Triple<Int, Int, String?>>()
        val timers = mutableListOf<Pair<Long, String?>>()
        override fun setAlarm(hour: Int, minute: Int, label: String?): ToolResult {
            alarms += Triple(hour, minute, label)
            return ToolResult.Success("Alarme programmée dans Horloge.")
        }
        override fun setTimer(seconds: Long, label: String?): ToolResult {
            timers += seconds to label
            return ToolResult.Success("Minuteur lancé dans Horloge.")
        }
    }

    /** Agenda réel factice : écriture directe par CalendarContract. */
    private class FakeCalendarStore(
        private val writable: Boolean = true,
        private val entries: List<CalendarEntry> = emptyList(),
    ) : CalendarStore {
        val created = mutableListOf<CalendarEntry>()
        override fun canWrite(): Boolean = writable
        override fun read(fromMillis: Long, toMillis: Long, limit: Int): CalendarStore.Read =
            CalendarStore.Read.Ok(entries)
        override fun create(
            startMillis: Long,
            endMillis: Long,
            title: String,
            description: String?,
            location: String?,
            reminderMinutes: Int?,
        ): ToolResult {
            created += CalendarEntry(title, startMillis, endMillis, location)
            return ToolResult.Success("Événement ajouté à l'agenda.")
        }
    }

    @Test
    fun `rappel court - alarme posee dans l Horloge native`(): Unit = runBlocking {
        val clock = FakeClockGateway()
        val result = ReminderManager(
            FakeScheduler(),
            fixedClock,
            zone,
            nativeClock = clock,
        ).exec("de réviser les maths à 18h")
        assertIs<ToolResult.Success>(result)
        val alarm = clock.alarms.single()
        assertEquals(18, alarm.first)
        assertEquals(0, alarm.second)
        assertTrue(alarm.third.orEmpty().contains("réviser les maths"), alarm.third.orEmpty())
        assertTrue(result.message.contains("Horloge"), result.message)
    }

    @Test
    fun `rappel lointain - evenement de calendrier avec rappel`(): Unit = runBlocking {
        val store = FakeCalendarStore()
        // 5 jours plus tard : l'alarme d'horloge ne sait pas viser une date.
        val result = ReminderManager(
            FakeScheduler(),
            fixedClock,
            zone,
            nativeClock = FakeClockGateway(),
            calendar = store,
        ).exec("de payer la facture dans 5 jours à 9h")
        assertIs<ToolResult.Success>(result)
        assertEquals(1, store.created.size)
        assertTrue(store.created.single().title.contains("payer la facture"))
    }

    @Test
    fun `sans Horloge ni agenda le rappel reste honnete`(): Unit = runBlocking {
        val scheduler = FakeScheduler()
        val result = ReminderManager(scheduler, fixedClock, zone).exec("de réviser à 18h")
        assertIs<ToolResult.Success>(result)
        assertEquals(1, scheduler.scheduled.size)
        assertTrue(result.message.contains("Nexus"), result.message)
    }

    @Test
    fun `lecture d agenda - les evenements reels sont annonces`(): Unit = runBlocking {
        val store = FakeCalendarStore(
            entries = listOf(
                CalendarEntry("Réunion", fixedClock.nowMillis() + 2 * 3600_000, fixedClock.nowMillis() + 3 * 3600_000),
            ),
        )
        val result = CalendarManager(
            launcher = null,
            clock = fixedClock,
            zone = zone,
            store = store,
        ).execute(
            com.nexus.assistant.core.NexusAction(
                com.nexus.assistant.core.NexusIntent.CALENDAR,
                "CalendarManager",
                mapOf("query" to "qu'est-ce que j'ai demain ?"),
            ),
        )
        assertIs<ToolResult.Success>(result)
        assertTrue(result.message.contains("Réunion"), result.message)
    }

    @Test
    fun `creation d evenement - ecriture directe quand un agenda existe`(): Unit = runBlocking {
        val store = FakeCalendarStore()
        val result = CalendarManager(
            launcher = null,
            clock = fixedClock,
            zone = zone,
            store = store,
        ).exec("cours de maths demain à 15h")
        assertIs<ToolResult.Success>(result)
        assertEquals(1, store.created.size)
        assertEquals("cours de maths", store.created.single().title)
        assertTrue(result.message.contains("ajouté"), result.message)
    }
}
