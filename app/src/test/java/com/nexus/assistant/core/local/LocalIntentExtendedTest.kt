package com.nexus.assistant.core.local

import com.nexus.assistant.core.vision.ScreenAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalIntentExtendedTest {

    private fun match(text: String, fr: Boolean = true) =
        LocalIntentEngine.match(text, if (fr) Locale.FR else Locale.EN)

    // --- Applications natives --------------------------------------------------

    @Test
    fun knownAppOpensNativeApp() {
        // Comportement corrigé : les apps connues s'ouvrent en natif, pas en navigateur.
        val intent = match("ouvre whatsapp")
        assertTrue(intent is LocalIntent.OpenApp)
    }

    @Test
    fun webOnlySiteStillOpensInBrowser() {
        // GitHub n'a pas d'app dédiée obligatoire : reste un cible web.
        val intent = match("ouvre github")
        assertTrue(intent is LocalIntent.Reply)
    }

    @Test
    fun unknownTargetProducesOpenApp() {
        val intent = match("ouvre Nova Launcher")
        assertTrue(intent is LocalIntent.OpenApp)
        assertEquals("Nova Launcher", (intent as LocalIntent.OpenApp).name)
    }

    @Test
    fun launchAndStartVerbsOpenApps() {
        assertTrue(match("lance Termux") is LocalIntent.OpenApp)
        assertTrue(match("démarre la calculatrice") is LocalIntent.OpenApp)
    }

    // --- Media -------------------------------------------------------------------

    @Test
    fun pauseMusicProducesPauseCommand() {
        val intent = match("mets la musique en pause")
        assertTrue(intent is LocalIntent.MediaControl)
        assertEquals(MediaCommand.PAUSE, (intent as LocalIntent.MediaControl).command)
    }

    @Test
    fun nextAndPreviousTrack() {
        assertEquals(MediaCommand.NEXT, (match("musique suivante") as LocalIntent.MediaControl).command)
        assertEquals(MediaCommand.PREVIOUS, (match("chanson précédente") as LocalIntent.MediaControl).command)
    }

    @Test
    fun resumePlayback() {
        assertEquals(MediaCommand.PLAY, (match("reprends la musique") as LocalIntent.MediaControl).command)
    }

    // --- Calendar natif --------------------------------------------------------

    @Test
    fun simpleEventProducesCalendarEvent() {
        val intent = match("ajoute un rendez-vous dentiste demain")
        assertTrue(intent is LocalIntent.CalendarEvent)
        val ev = intent as LocalIntent.CalendarEvent
        assertTrue(ev.title.contains("dentiste"))
        assertTrue(ev.endMillis > ev.startMillis)
    }

    @Test
    fun eventAt18hIsPlacedTonightOrTomorrow() {
        val intent = match("crée un rendez-vous médecin à 18h") as LocalIntent.CalendarEvent
        val hours = java.util.concurrent.TimeUnit.MILLISECONDS.toHours(
            intent.startMillis - System.currentTimeMillis(),
        )
        assertTrue("délai incohérent : $hours", hours in -1..24)
    }

    // --- Ecran (accessibilite) ----------------------------------------------------

    @Test
    fun whatDoYouSeeTriggersReadScreen() {
        assertTrue(match("que vois-tu à l'écran") is LocalIntent.ReadScreen)
        assertTrue(match("lis l'écran") is LocalIntent.ReadScreen)
        assertTrue(match("what's on my screen", fr = false) is LocalIntent.ReadScreen)
    }

    @Test
    fun clickOnLabelTriggersTapOn() {
        val intent = match("clique sur le bouton Envoyer")
        assertTrue(intent is LocalIntent.TapOn)
        assertEquals("le bouton Envoyer", (intent as LocalIntent.TapOn).label)
    }

    @Test
    fun backHomeRecentsTriggerGlobalActions() {
        assertEquals(ScreenAction.BACK, (match("retour") as LocalIntent.GlobalAction).kind)
        assertEquals(ScreenAction.HOME, (match("accueil") as LocalIntent.GlobalAction).kind)
        assertEquals(ScreenAction.RECENTS, (match("multitâche") as LocalIntent.GlobalAction).kind)
    }

    // --- Agent autonome -------------------------------------------------------------

    @Test
    fun planifieTriggersAgentRunWithGoal() {
        val intent = match("planifie ouvre WhatsApp puis cherche la météo")
        assertTrue(intent is LocalIntent.AgentRun)
        assertEquals(
            "ouvre WhatsApp puis cherche la météo",
            (intent as LocalIntent.AgentRun).goal,
        )
    }

    @Test
    fun agentPrefixWithColon() {
        val intent = match("agent : ouvre YouTube et mets en pause")
        assertTrue(intent is LocalIntent.AgentRun)
        assertNotNull((intent as LocalIntent.AgentRun).goal)
    }

    // --- Phase 9 : audit des fonctions annoncées ---------------------------------

    @Test
    fun englishRelativeReminderIsHandledLocally() {
        val intent = match("Remind me in 10 minutes to drink water", fr = false)
        assertTrue(intent is LocalIntent.Reply)
        val reminder = (intent as LocalIntent.Reply)
            .actions.filterIsInstance<ClientAction.Reminder>().single()
        assertEquals("drink water", reminder.text)
        val delay = reminder.whenMillis - System.currentTimeMillis()
        assertTrue("délai incohérent : $delay", delay in 9 * 60_000..11 * 60_000)
    }

    @Test
    fun englishReminderAtAnHourIsHandledLocally() {
        val intent = match("Remind me at 7pm to call mom", fr = false)
        assertTrue(intent is LocalIntent.Reply)
        val reminder = (intent as LocalIntent.Reply)
            .actions.filterIsInstance<ClientAction.Reminder>().single()
        assertEquals("call mom", reminder.text)
    }

    @Test
    fun reminderForTomorrowKeepsTheTaskAndTheHour() {
        val intent = match("Rappelle-moi demain à 8h de prendre mon sac")
        assertTrue(intent is LocalIntent.Reply)
        val reminder = (intent as LocalIntent.Reply)
            .actions.filterIsInstance<ClientAction.Reminder>().single()
        assertEquals("prendre mon sac", reminder.text)
        val calendar = java.util.Calendar.getInstance().apply { timeInMillis = reminder.whenMillis }
        assertEquals(8, calendar.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(0, calendar.get(java.util.Calendar.MINUTE))
        assertTrue(reminder.whenMillis > System.currentTimeMillis())
    }

    @Test
    fun reminderWithTheTaskFirstKeepsTheTask() {
        val intent = match("Rappelle-moi d'appeler maman demain à 15h")
        assertTrue(intent is LocalIntent.Reply)
        val reminder = (intent as LocalIntent.Reply)
            .actions.filterIsInstance<ClientAction.Reminder>().single()
        assertEquals("appeler maman", reminder.text)
    }

    @Test
    fun englishReminderTomorrowIsHandledLocally() {
        val intent = match("Remind me tomorrow at 8am to take my bag", fr = false)
        assertTrue(intent is LocalIntent.Reply)
        val reminder = (intent as LocalIntent.Reply)
            .actions.filterIsInstance<ClientAction.Reminder>().single()
        assertEquals("take my bag", reminder.text)
        assertTrue(reminder.whenMillis > System.currentTimeMillis())
    }

    @Test
    fun englishAppointmentProducesCalendarEvent() {
        val intent = match("Add a dentist appointment", fr = false)
        assertTrue(intent is LocalIntent.CalendarEvent)
        assertEquals("dentist", (intent as LocalIntent.CalendarEvent).title)
    }

    @Test
    fun eventTitleNeverKeepsTheTime() {
        val intent = match("crée un rendez-vous médecin à 18h") as LocalIntent.CalendarEvent
        assertEquals("médecin", intent.title)
    }

    @Test
    fun alarmsProduceASystemAlarmIntent() {
        val fr = match("Mets une alarme à 7h30") as LocalIntent.Alarm
        assertEquals(7, fr.hour)
        assertEquals(30, fr.minute)
        assertEquals(7, (match("alarme 7h") as LocalIntent.Alarm).hour)
        assertEquals(6, (match("réveille-moi à 6h") as LocalIntent.Alarm).hour)
        val soir = match("mets une alarme à 8h du soir") as LocalIntent.Alarm
        assertEquals(20, soir.hour)
        val en = match("Set an alarm at 7am", fr = false) as LocalIntent.Alarm
        assertEquals(7, en.hour)
        assertEquals(0, en.minute)
    }

    @Test
    fun impossibleAlarmTimeIsRefused() {
        assertNull(match("mets une alarme à 25h"))
    }

    @Test
    fun newsRequestOpensGoogleNews() {
        val fr = match("Cherche actualité Sénégal") as LocalIntent.Reply
        val search = fr.actions.filterIsInstance<ClientAction.Search>().single()
        assertTrue(search.url.startsWith("https://news.google.com"))
        assertTrue("sujet perdu : ${search.url}", search.url.contains("S%C3%A9n%C3%A9gal"))

        val en = match("Search Senegal news", fr = false) as LocalIntent.Reply
        val enSearch = en.actions.filterIsInstance<ClientAction.Search>().single()
        assertTrue("sujet perdu : ${enSearch.url}", enSearch.url.contains("Senegal"))
    }

    @Test
    fun newsWithoutTopicStaysGeneric() {
        val intent = match("Quelles sont les actualités ?") as LocalIntent.Reply
        val search = intent.actions.filterIsInstance<ClientAction.Search>().single()
        assertEquals(LocalIntentEngine.NEWS_HOME, search.url)
    }

    @Test
    fun systemSettingsOpenTheRightPanel() {
        assertEquals("wifi", (match("Ouvre les paramètres Wi-Fi") as LocalIntent.DeviceSettings).key)
        assertEquals(
            "bluetooth",
            (match("open Bluetooth settings", fr = false) as LocalIntent.DeviceSettings).key,
        )
        assertEquals(
            "display",
            (match("ouvre les paramètres écran") as LocalIntent.DeviceSettings).key,
        )
        assertEquals("general", (match("Ouvre les paramètres") as LocalIntent.DeviceSettings).key)
    }

    @Test
    fun settingsNeverSwallowAnAppName() {
        assertTrue(match("ouvre WhatsApp") is LocalIntent.OpenApp)
        assertTrue(match("ouvre github") is LocalIntent.Reply)
    }

    @Test
    fun legacyIntentsStillWork() {
        assertTrue(match("quelle heure est-il") is LocalIntent.Reply)
        assertTrue(match("météo à Dakar") is LocalIntent.Weather)
        assertTrue(match("minuteur 5 minutes") is LocalIntent.Reply)
        assertTrue(match("retiens que mon prénom est Malick") is LocalIntent.Reply)
        assertTrue(match("cherche recette thieboudienne") is LocalIntent.Reply)
    }
}
