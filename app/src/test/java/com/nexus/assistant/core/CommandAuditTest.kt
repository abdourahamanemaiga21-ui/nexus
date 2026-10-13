package com.nexus.assistant.core

import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.core.local.LocalIntent
import com.nexus.assistant.core.local.LocalIntentEngine
import com.nexus.assistant.ui.modern.copy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit Phase 9 — vérification systématique de toutes les fonctions
 * annoncées dans l'application (panneau « Toutes les commandes »).
 *
 * Chaque exemple affiché à l'utilisateur doit être réellement compris par le
 * moteur local, en français comme en anglais. Une commande affichée mais non
 * reconnue part au cloud (ou échoue) : l'application promettrait alors une
 * fonction qu'elle n'a pas. Ce test verrouille cette promesse.
 */
class CommandAuditTest {

    @Test
    fun `chaque commande annoncee est comprise localement`() {
        val manquantes = mutableListOf<String>()
        listOf(Locale.FR, Locale.EN).forEach { locale ->
            copy(locale).commandItems.forEach { item ->
                val match = LocalIntentEngine.match(item.example, locale)
                if (match == null) {
                    manquantes += "${locale.name} · ${item.title} · « ${item.example} »"
                }
            }
        }
        assertTrue(
            "Commandes annoncées non comprises : $manquantes",
            manquantes.isEmpty(),
        )
    }

    @Test
    fun `la meteo, les apps et le calendrier ont le bon intent`() {
        assertTrue(LocalIntentEngine.match("Météo à Dakar", Locale.FR) is LocalIntent.Weather)
        assertTrue(LocalIntentEngine.match("Weather in Dakar", Locale.EN) is LocalIntent.Weather)
        assertTrue(LocalIntentEngine.match("Ouvre WhatsApp", Locale.FR) is LocalIntent.OpenApp)
        assertTrue(LocalIntentEngine.match("Open WhatsApp", Locale.EN) is LocalIntent.OpenApp)
        assertTrue(
            LocalIntentEngine.match("Ajoute un rendez-vous médecin", Locale.FR)
                is LocalIntent.CalendarEvent,
        )
        assertTrue(
            LocalIntentEngine.match("Add a dentist appointment", Locale.EN)
                is LocalIntent.CalendarEvent,
        )
    }

    /**
     * Un représentant par domaine fonctionnel promis par le projet. Si un
     * domaine repasse au cloud (ou casse), ce test le montre immédiatement.
     */
    @Test
    fun `chaque domaine fonctionnel est traite localement`() {
        // Voix / identité, heure et date.
        assertName("Reply", "Qui es-tu ?", Locale.FR)
        assertName("Reply", "Quelle heure est-il ?", Locale.FR)
        assertName("Reply", "What time is it?", Locale.EN)
        // Météo.
        assertName("Weather", "Météo à Bamako", Locale.FR)
        // Minuteur, alarme, rappel.
        assertName("Reply", "Minuteur 3 minutes", Locale.FR)
        assertName("Alarm", "Mets une alarme à 6h30", Locale.FR)
        assertName("Reply", "Rappelle-moi demain à 8h de prendre mon sac", Locale.FR)
        assertName("Reply", "Remind me in 10 minutes to drink water", Locale.EN)
        // Mémoire, note, calcul.
        assertName("Reply", "Retiens que j'habite à Dakar", Locale.FR)
        assertName("Reply", "Note : acheter du riz", Locale.FR)
        assertName("Reply", "Calcule 24 * 18", Locale.FR)
        // Applications, web, actualités, itinéraire, réglages.
        assertName("OpenApp", "Ouvre WhatsApp", Locale.FR)
        assertName("Reply", "Cherche recette thieboudienne", Locale.FR)
        assertName("Reply", "Cherche actualité Sénégal", Locale.FR)
        assertName("Reply", "Itinéraire vers l'aéroport", Locale.FR)
        assertName("DeviceSettings", "Ouvre les paramètres Wi-Fi", Locale.FR)
        // Appel et message.
        assertName("Reply", "Appelle +221 77 000 00 00", Locale.FR)
        assertName("Reply", "Envoie un SMS à +221 77 000 00 00", Locale.FR)
        // Calendrier, média, écran, agent.
        assertName("CalendarEvent", "Ajoute un rendez-vous médecin", Locale.FR)
        assertName("MediaControl", "Mets la musique en pause", Locale.FR)
        assertName("ReadScreen", "Lis l'écran", Locale.FR)
        assertName("AgentRun", "planifie ouvre WhatsApp puis cherche la météo", Locale.FR)
    }

    private fun assertName(expected: String, text: String, locale: Locale) {
        val match = LocalIntentEngine.match(text, locale)
        assertEquals(
            "« $text » (${locale.name}) devrait être $expected",
            expected,
            match?.let { it::class.simpleName },
        )
    }

    @Test
    fun `les rappels relatifs sont compris dans les deux langues`() {
        assertTrue(
            LocalIntentEngine.match("Rappelle-moi dans 10 minutes de boire de l'eau", Locale.FR)
                is LocalIntent.Reply,
        )
        assertTrue(
            LocalIntentEngine.match("Remind me in 10 minutes to drink water", Locale.EN)
                is LocalIntent.Reply,
        )
    }
}
