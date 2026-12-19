package com.nexus.assistant.core.tools

import com.nexus.assistant.core.local.InMemoryKeyValueStore
import com.nexus.assistant.core.local.NexusStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Partie 6 — le parseur doit reconnaître sans jamais deviner. */
class QuickCommandTest {

    private fun match(text: String) = QuickCommandEngine.match(text, nowMillis = 1_700_000_000_000L)

    @Test
    fun `radio et silencieux sont reconnus`() {
        val wifi = assertIs<QuickCommand.ToggleRadio>(match("active le wifi"))
        assertEquals(Radio.WIFI, wifi.radio)
        assertEquals(true, wifi.on)

        val off = assertIs<QuickCommand.ToggleRadio>(match("désactive le bluetooth"))
        assertEquals(Radio.BLUETOOTH, off.radio)
        assertEquals(false, off.on)

        assertIs<QuickCommand.Silence>(match("mets le téléphone en silencieux"))
        val dnd = assertIs<QuickCommand.Silence>(match("active ne pas déranger"))
        assertEquals(SilenceMode.DO_NOT_DISTURB, dnd.mode)
    }

    @Test
    fun `camera et lecture a voix haute`() {
        assertEquals(CaptureMode.PHOTO, assertIs<QuickCommand.Camera>(match("prends une photo")).mode)
        assertEquals(CaptureMode.VIDEO, assertIs<QuickCommand.Camera>(match("enregistre une vidéo")).mode)
        assertEquals(CaptureMode.AUDIO, assertIs<QuickCommand.Camera>(match("enregistre un audio")).mode)
        val read = assertIs<QuickCommand.ReadAloud>(match("lis cette page à voix haute"))
        assertNull(read.url)
    }

    @Test
    fun `listes courses et taches`() {
        val add = assertIs<QuickCommand.ListOp>(match("ajoute du lait à la liste de courses"))
        assertEquals(ListKind.SHOPPING, add.list)
        assertEquals(ListAction.ADD, add.op)
        assertEquals("du lait", add.text)

        val show = assertIs<QuickCommand.ListOp>(match("montre ma liste de tâches"))
        assertEquals(ListKind.TASKS, show.list)
        assertEquals(ListAction.SHOW, show.op)

        assertIs<QuickCommand.ListOp>(match("vide la liste de courses"))
    }

    @Test
    fun `messages differes fichiers et espace`() {
        val sms = assertIs<QuickCommand.ScheduledMessage>(
            match("envoie un sms à Maman dans 10 minutes disant je rentre tard"),
        )
        assertEquals("Maman", sms.recipient)
        assertEquals(1_700_000_000_000L + 600_000L, sms.atMillis)
        assertTrue(sms.body.contains("rentre"))

        assertIs<QuickCommand.FindFile>(match("cherche la photo de facture"))
        assertIs<QuickCommand.FreeSpace>(match("libère de l'espace"))
        assertIs<QuickCommand.LockScreen>(match("verrouille l'écran"))
        assertIs<QuickCommand.Notifications>(match("lis mes notifications"))
    }

    @Test
    fun `ia specialisee`() {
        val translate = assertIs<QuickCommand.AiTask>(match("traduis bonjour en anglais"))
        assertEquals(AiTaskKind.TRANSLATE, translate.kind)
        assertTrue(translate.input.contains("anglais"))

        assertEquals(AiTaskKind.EXPLAIN_ERROR, assertIs<QuickCommand.AiTask>(match("explique cette erreur")).kind)
        assertEquals(AiTaskKind.WRITE_CODE, assertIs<QuickCommand.AiTask>(match("écris une fonction de tri")).kind)
        assertEquals(AiTaskKind.SECURITY_REVIEW, assertIs<QuickCommand.AiTask>(match("revue de sécurité de ce code")).kind)
        assertEquals(AiTaskKind.SUMMARIZE, assertIs<QuickCommand.AiTask>(match("résume cet article")).kind)
    }

    @Test
    fun `calculs locaux`() {
        val answer = assertIs<QuickCommand.LocalAnswer>(match("convertis 10 km en m"))
        assertTrue(answer.fr.contains("10000"))
        assertTrue(answer.fr.contains("mètre"))

        val percent = assertIs<QuickCommand.LocalAnswer>(match("combien font 15 % de 240"))
        assertTrue(percent.fr.contains("36"))
    }

    @Test
    fun `deferred historique commande apprise et batterie`() {
        val deferred = assertIs<QuickCommand.Deferred>(match("fais ça dans 10 minutes"))
        assertEquals(600_000L, deferred.delayMillis)
        assertNull(match("mets un rappel dans 10 minutes"), "un rappel reste un rappel")

        assertIs<QuickCommand.CommandHistory>(match("historique des commandes"))
        val learn = assertIs<QuickCommand.LearnCommand>(
            match("apprends que quand je dis musique, fais ouvre Spotify"),
        )
        assertEquals("musique", learn.phrase)
        assertTrue(learn.action.contains("Spotify"))

        assertEquals(15, assertIs<QuickCommand.BatteryGuard>(match("préviens-moi quand la batterie descend sous 15 %")).threshold)
        assertIs<QuickCommand.Diagnostic>(match("auto-diagnostic"))
    }

    @Test
    fun `phrase inconnue reste au cerveau ia`() {
        assertNull(match("raconte-moi une histoire de pirates"))
    }

    @Test
    fun `detecteur d arnaque explique ses signaux`() {
        val verdict = ScamDetector.analyze(
            "URGENT : votre compte est suspendu, cliquez ici https://bit.ly/abc pour le mot de passe",
            french = true,
        )
        assertTrue(verdict.risk != ScamDetector.Risk.LOW)
        assertTrue(verdict.reasons.any { it.contains("raccourci") || it.contains("mot de passe") })
        assertTrue(ScamDetector.report(verdict, true).contains("antivirus"))

        val clean = ScamDetector.analyze("Voici le compte rendu de la réunion.", french = true)
        assertEquals(ScamDetector.Risk.LOW, clean.risk)
    }

    @Test
    fun `listes commandes et historique persistent`() {
        val store = NexusStore(InMemoryKeyValueStore())
        store.addListEntry("shopping", "pain")
        store.addListEntry("shopping", "lait")
        assertEquals(2, store.listEntries("shopping").size)
        store.clearList("shopping")
        assertTrue(store.listEntries("shopping").isEmpty())

        store.addCustomCommand("musique", "ouvre Spotify")
        assertNotNull(store.customCommandFor("Musique."))

        store.addHistory("ouvre WhatsApp", "réussite")
        assertEquals("ouvre WhatsApp", store.snapshot.history.first().text)

        store.saveRoutine("matin", listOf("météo à Dakar", "ouvre WhatsApp"))
        assertEquals(2, store.routineFor("matin")?.steps?.size ?: 0)
    }

    @Test
    fun `espace trie les plus gros consommateurs`() {
        val text = SpaceReport.format(
            listOf(SpaceItem("Petit", 1_000), SpaceItem("Gros", 9_000_000)),
            freeBytes = 2_000_000_000,
            french = true,
        )
        assertTrue(text.indexOf("Gros") < text.indexOf("Petit"))
        assertTrue(text.contains("Espace libre"))
    }
}
