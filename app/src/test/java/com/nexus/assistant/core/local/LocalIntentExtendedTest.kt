package com.nexus.assistant.core.local

import com.nexus.assistant.core.vision.ScreenAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

    @Test
    fun legacyIntentsStillWork() {
        assertTrue(match("quelle heure est-il") is LocalIntent.Reply)
        assertTrue(match("météo à Dakar") is LocalIntent.Weather)
        assertTrue(match("minuteur 5 minutes") is LocalIntent.Reply)
        assertTrue(match("retiens que mon prénom est Malick") is LocalIntent.Reply)
        assertTrue(match("cherche recette thieboudienne") is LocalIntent.Reply)
    }
}
