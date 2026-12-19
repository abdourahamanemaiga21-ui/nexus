package com.nexus.assistant.core.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun assertEqualsIgnoringCase(expected: String, actual: String) {
    org.junit.Assert.assertEquals(expected.equals(actual, ignoreCase = true), true)
}

class LocalIntentEngineTest {

    private val fr = Locale.FR
    private val en = Locale.EN

    // --- Réponses instantanées -------------------------------------------------

    @Test
    fun `heure - reponse immediate fr et en`() {
        val frHit = LocalIntentEngine.match("Quelle heure est-il ?", fr)
        assertTrue(frHit is LocalIntent.Reply)
        val frReply = frHit as LocalIntent.Reply
        assertTrue(frReply.text.startsWith("Il est"))

        val enHit = LocalIntentEngine.match("What time is it?", en)
        assertTrue(enHit is LocalIntent.Reply)
        val enReply = enHit as LocalIntent.Reply
        assertTrue(enReply.text.startsWith("It's"))
    }

    @Test
    fun `date - reponse avec jour long`() {
        val hit = LocalIntentEngine.match("Quelle date sommes-nous ?", fr)
        assertTrue(hit is LocalIntent.Reply)
        val dateReply = hit as LocalIntent.Reply
        assertTrue(dateReply.text.startsWith("Nous sommes le"))
    }

    @Test
    fun `salut, merci, stop, aide, qui es-tu`() {
        assertEqualsIgnoringCase("Salut ! Je t'écoute.", reply("salut"))
        assertEqualsIgnoringCase("Avec plaisir.", reply("merci"))
        assertTrue(LocalIntentEngine.match("stop", fr) is LocalIntent.Stop)
        assertNotNull(reply("qui es-tu ?"))
        assertTrue(reply("aide").contains("Essaie"))
        assertTrue(reply("help", en).contains("Try"))
    }

    @Test
    fun `salutation - jamais de reponse agenda ou cle sur un simple bonjour`() {
        listOf("salut", "bonjour", "bonsoir", "coucou", "hello", "hey", "hi").forEach { greeting ->
            val hit = LocalIntentEngine.match(greeting, fr)
            assertTrue("$greeting doit être une réponse locale", hit is LocalIntent.Reply)
            val text = (hit as LocalIntent.Reply).text.lowercase()
            assertTrue("$greeting → « $text » ne doit pas parler d'agenda", !text.contains("agenda"))
            assertTrue("$greeting → « $text » ne doit pas réclamer de clé", !text.contains("clé"))
            assertTrue("$greeting → « $text » ne doit pas parler d'API", !text.contains("api"))
        }
        // Petit-talk seul : une vraie réponse, pas le cloud.
        assertTrue(LocalIntentEngine.match("salut, ça va ?", fr) is LocalIntent.Reply)
        assertTrue(LocalIntentEngine.match("ça va ?", fr) is LocalIntent.Reply)
        assertTrue(LocalIntentEngine.match("how are you?", en) is LocalIntent.Reply)
    }

    @Test
    fun `salutation suivie d'une commande - la commande est executee`() {
        // « ouvre WhatsApp » est une ouverture d'app installée : le type
        // attendu est OpenApp, jamais une réponse de salutation.
        assertTrue(LocalIntentEngine.match("salut, ouvre WhatsApp", fr) is LocalIntent.OpenApp)
        // Une commande à action locale garde son action : la salutation est
        // simplement ignorée, pas substituée.
        val hit = LocalIntentEngine.match("salut, mets un minuteur de 5 minutes", fr)
        assertTrue(hit is LocalIntent.Reply)
        val actions = (hit as LocalIntent.Reply).actions
        assertTrue("La commande doit être conservée", actions.any { it is ClientAction.Timer })
    }

    @Test
    fun `ma journee racontee n'est pas une consultation d'agenda`() {
        val hit = LocalIntentEngine.match("salut, ma journée était dure", fr)
        assertTrue("Une phrase de vie ne doit pas déclencher l'agenda", hit !is LocalIntent.Agenda)
        assertTrue(LocalIntentEngine.match("qu'est-ce que j'ai demain ?", fr) is LocalIntent.Agenda)
        assertTrue(LocalIntentEngine.match("mon agenda", fr) is LocalIntent.Agenda)
    }

    private fun reply(text: String, locale: Locale = fr): String {
        val hit = LocalIntentEngine.match(text, locale)
        assertTrue("Pas de reply pour : $text", hit is LocalIntent.Reply)
        return (hit as LocalIntent.Reply).text
    }

    // --- Stop -------------------------------------------------------------------

    @Test
    fun `stop - intent Stop`() {
        assertTrue(LocalIntentEngine.match("arrête", fr) is LocalIntent.Stop)
        assertTrue(LocalIntentEngine.match("silence", fr) is LocalIntent.Stop)
    }

    // --- Calcul ------------------------------------------------------------------

    @Test
    fun `calcul - prefere, bare et invalide`() {
        assertTrue(reply("calcule 12 * 4").contains("48"))
        assertTrue(reply("24*18").contains("432"))
        assertTrue(reply("combien font 10 + 5").contains("15"))
        assertNull(LocalIntentEngine.match("calcule du poisson", fr))
    }

    // --- Minuteur ----------------------------------------------------------------

    @Test
    fun `minuteur - duree parsee et action Timer`() {
        val hit = LocalIntentEngine.match("Minuteur 5 minutes", fr)
        assertTrue(hit is LocalIntent.Reply)
        val reply = hit as LocalIntent.Reply
        val timer = reply.actions.filterIsInstance<ClientAction.Timer>().single()
        assertEquals(300, timer.seconds)
        assertEquals("5 min", timer.label)
        assertTrue(reply.text.contains("Minuteur de 5 min lancé"))
    }

    @Test
    fun `timer h-mixte - 1h30 = 5400 s`() {
        val hit = LocalIntentEngine.match("timer de 1h30", fr)
        val timer = (hit as LocalIntent.Reply).actions.filterIsInstance<ClientAction.Timer>().single()
        assertEquals(5400, timer.seconds)
    }

    // --- Rappels -----------------------------------------------------------------

    @Test
    fun `rappel dans - duree + action Reminder future`() {
        val hit = LocalIntentEngine.match("Rappelle-moi dans 10 minutes de boire de l'eau", fr)
        val reply = hit as LocalIntent.Reply
        val reminder = reply.actions.filterIsInstance<ClientAction.Reminder>().single()
        assertEquals("boire de l'eau", reminder.text)
        assertTrue(reminder.whenMillis > System.currentTimeMillis())
        assertTrue(reply.text.contains("Rappel posé dans 10 min"))
    }

    @Test
    fun `rappel a - heure codee (demain si passe)`() {
        val hit = LocalIntentEngine.match("Rappelle-moi à 23h59 de vérifier Nexus", fr)
        val reply = hit as LocalIntent.Reply
        val reminder = reply.actions.filterIsInstance<ClientAction.Reminder>().single()
        assertTrue(reminder.whenMillis > System.currentTimeMillis())
    }

    // --- Mémoire / note ----------------------------------------------------------

    @Test
    fun `retiens que - action Memory`() {
        val hit = LocalIntentEngine.match("Retiens que j'habite à Dakar", fr)
        val reply = hit as LocalIntent.Reply
        val mem = reply.actions.filterIsInstance<ClientAction.Memory>().single()
        assertEquals("j'habite à Dakar", mem.fact)
    }

    @Test
    fun `note - action Note avec titre tronque`() {
        val hit = LocalIntentEngine.match("Note : acheter du lait demain", fr)
        val reply = hit as LocalIntent.Reply
        val note = reply.actions.filterIsInstance<ClientAction.Note>().single()
        assertEquals("acheter du lait demain", note.body)
        assertTrue(reply.text.startsWith("Note enregistrée"))
    }

    // --- Météo --------------------------------------------------------------------

    @Test
    fun `meteo - intent Weather avec ville`() {
        val hit = LocalIntentEngine.match("Météo à Dakar", fr)
        assertTrue(hit is LocalIntent.Weather)
        assertEquals("Dakar", (hit as LocalIntent.Weather).location)

        val bare = LocalIntentEngine.match("il fait quel temps à Paris ?", fr)
        assertTrue(bare is LocalIntent.Weather || bare == null) // "temps" non matché par design
    }

    // --- YouTube / ouverture / recherche -------------------------------------------

    @Test
    fun `youtube - recherche + url`() {
        val hit = LocalIntentEngine.match("YouTube lofi", fr)
        val reply = hit as LocalIntent.Reply
        val yt = reply.actions.filterIsInstance<ClientAction.Youtube>().single()
        assertEquals("lofi", yt.query)
        assertTrue(yt.url.contains("search_query=lofi"))
    }

    @Test
    fun `ouvre whatsapp - application installée`() {
        // Comportement corrigé : « ouvre [app] » résout l'application installée
        // (PackageManager) au lieu du site web — l'app native est ce que
        // l'utilisateur attend. Le web reste réservé aux sites sans app.
        val hit = LocalIntentEngine.match("Ouvre WhatsApp", fr)
        val openApp = hit as LocalIntent.OpenApp
        assertEqualsIgnoringCase("WhatsApp", openApp.name)
    }

    @Test
    fun `cherche - google search`() {
        val hit = LocalIntentEngine.match("Cherche actualité Sénégal", fr)
        val reply = hit as LocalIntent.Reply
        val search = reply.actions.filterIsInstance<ClientAction.Search>().single()
        assertTrue(search.url.contains("google.com/search"))
    }

    @Test
    fun `url directe - ouverte telle quelle`() {
        val hit = LocalIntentEngine.match("ouvre https://example.com", fr)
        val open = (hit as LocalIntent.Reply).actions.filterIsInstance<ClientAction.Open>().single()
        assertEquals("https://example.com", open.url)
    }

    // --- Appel / SMS ----------------------------------------------------------------

    @Test
    fun `appelle numero - action Call`() {
        val hit = LocalIntentEngine.match("Appelle +221 77 000 00 00", fr)
        val reply = hit as LocalIntent.Reply
        val call = reply.actions.filterIsInstance<ClientAction.Call>().single()
        assertTrue(call.url.startsWith("tel:"))
    }

    @Test
    fun `appelle par nom - le nom part vers le carnet d adresses`() {
        val hit = LocalIntentEngine.match("Appelle maman", fr)
        val reply = hit as LocalIntent.Reply
        val call = reply.actions.filterIsInstance<ClientAction.Call>().single()
        // Aucun numéro n'est inventé : c'est ContactTarget qui résout le nom
        // à l'exécution, sur l'appareil, et qui dit honnêtement s'il échoue.
        assertEquals("maman", call.number)
    }

    @Test
    fun `appelle par nom en anglais - le nom part aussi`() {
        val hit = LocalIntentEngine.match("Call Mom", en)
        val reply = hit as LocalIntent.Reply
        assertEquals("Mom", reply.actions.filterIsInstance<ClientAction.Call>().single().number)
    }

    @Test
    fun `sms par nom - destinataire et corps separes`() {
        val hit = LocalIntentEngine.match("Envoie un SMS à Maman : je serai en retard", fr)
        val reply = hit as LocalIntent.Reply
        val sms = reply.actions.filterIsInstance<ClientAction.Sms>().single()
        assertEquals("Maman", sms.number)
        assertEquals("je serai en retard", sms.body)
    }

    @Test
    fun `sms avec corps - action Sms + body`() {
        val hit = LocalIntentEngine.match("Envoie un SMS à +221 77 000 00 00 es-tu là", fr)
        val reply = hit as LocalIntent.Reply
        val sms = reply.actions.filterIsInstance<ClientAction.Sms>().single()
        assertEquals("+221 77 000 00 00", sms.number)
        assertEquals("es-tu là", sms.body)
    }

    // --- Maps / rendez-vous --------------------------------------------------------

    @Test
    fun `itineraire - maps dir url`() {
        val hit = LocalIntentEngine.match("Itinéraire vers l'aéroport", fr)
        val open = (hit as LocalIntent.Reply).actions.filterIsInstance<ClientAction.Open>().single()
        assertTrue(open.url.contains("maps/dir"))
    }

    @Test
    fun `ou - est - maps search`() {
        val hit = LocalIntentEngine.match("Où est la gare ?", fr)
        val open = (hit as LocalIntent.Reply).actions.filterIsInstance<ClientAction.Open>().single()
        assertTrue(open.url.contains("maps/search"))
    }

    @Test
    fun `rendez-vous - calendar natif`() {
        val hit = LocalIntentEngine.match("Ajoute un rendez-vous médecin", fr)
        // Phase calendrier natif : l'ancien repli web (URL Google Calendar)
        // est devenu un événement natif (CalendarLauncher).
        val event = hit as LocalIntent.CalendarEvent
        assertTrue(event.title.contains("médecin"))
        assertTrue(event.endMillis > event.startMillis)
    }

    // --- Aucun intent local (→ cloud) ----------------------------------------------

    @Test
    fun `question libre - null → chemin cloud`() {
        assertNull(LocalIntentEngine.match("Raconte-moi une histoire sur Mars", fr))
        assertNull(LocalIntentEngine.match("", fr))
    }

    @Test
    fun `format duree fr et en`() {
        assertEquals("1 h 30 min", LocalIntentEngine.formatDuration(5400, fr))
        assertEquals("5 min", LocalIntentEngine.formatDuration(300, fr))
        assertEquals("45 s", LocalIntentEngine.formatDuration(45, fr))
        assertEquals("1h 30m", LocalIntentEngine.formatDuration(5400, en))
        assertEquals("45s", LocalIntentEngine.formatDuration(45, en))
    }
}
