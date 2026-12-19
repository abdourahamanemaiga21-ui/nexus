package com.nexus.assistant.core.local

import com.nexus.assistant.core.tools.QuickCommand
import com.nexus.assistant.core.tools.QuickCommandEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Anti-régression du bug « l'IA parle d'agenda pour n'importe quoi ».
 *
 * Deux fuites réelles sont couvertes :
 *  1. le résumé du jour se déclenchait sur « ma journée »/« my day », mots qui
 *     apparaissent dans des phrases ordinaires — le résumé répondait alors avec
 *     l'agenda, et sans permission calendrier la phrase « autorise l'accès au
 *     calendrier » remplaçait la réponse normale ;
 *  2. l'intent agenda se déclenchait sur des expressions larges.
 *
 * Chaque phrase testée est une phrase RÉELLE d'utilisateur sans rapport avec
 * l'agenda : aucune ne doit produire d'intent agenda ni de résumé du jour.
 */
class AgendaLeakTest {

    private val withoutAgenda = listOf(
        "salut",
        "bonjour, ça va ?",
        "quelle est la capitale de la France ?",
        "explique-moi la photosynthèse",
        "ouvre WhatsApp",
        "raconte-moi une blague",
        "combien fait 12 fois 8 ?",
        "merci beaucoup",
        "quelle heure est-il ?",
        "traduis bonjour en anglais",
        "ma journée était dure",
        "bonne journée",
        "je passe une bonne journée",
        "my day was long",
        "qui a gagné la coupe du monde ?",
        "parle-moi de l'agenda 2030",
        "résume ce texte sur l'agenda du développement durable",
        "what do I have to do for the exam",
        "j'ai quoi à faire pour l'examen",
        "j'ai quoi comme devoirs ce soir",
        "mon programme de maths est difficile",
    )

    @Test
    fun `aucune phrase sans rapport ne produit un intent agenda`() {
        withoutAgenda.forEach { phrase ->
            val hit = LocalIntentEngine.match(phrase, Locale.FR)
            assertFalse("« $phrase » ne doit pas produire « $hit »", hit is LocalIntent.Agenda)
        }
    }

    @Test
    fun `aucune phrase sans rapport ne produit un resume du jour`() {
        withoutAgenda.forEach { phrase ->
            val hit = QuickCommandEngine.match(phrase)
            assertFalse("« $phrase » ne doit pas produire « $hit »", hit is QuickCommand.DailySummary)
        }
    }

    @Test
    fun `le resume du jour reste disponible quand il est demande explicitement`() {
        listOf(
            "résumé du jour",
            "fais le point sur ma journée",
            "résume ma journée",
            "briefing",
            "daily briefing",
            "summarize my day",
        ).forEach { phrase ->
            assertEquals(
                "« $phrase » doit rester un résumé du jour",
                QuickCommand.DailySummary,
                QuickCommandEngine.match(phrase),
            )
        }
    }

    @Test
    fun `ajouter un rendez-vous n'est pas une lecture d'agenda`() {
        // Le verbe d'action en tête garde la création d'événement hors de la
        // lecture : « ajoute un rendez-vous » ne doit pas déclencher l'agenda.
        listOf(
            "ajoute un rendez-vous chez le dentiste demain à 15h",
            "crée un événement sport mardi à 18h",
        ).forEach { phrase ->
            assertFalse(
                "« $phrase » doit rester une création, pas une lecture d'agenda",
                LocalIntentEngine.match(phrase, Locale.FR) is LocalIntent.Agenda,
            )
        }
    }

    @Test
    fun `l'agenda reste disponible quand l'utilisateur le demande vraiment`() {
        listOf(
            "qu'est-ce que j'ai demain ?",
            "mon agenda",
            "mes rendez-vous vendredi",
            "what do I have planned tomorrow",
            // Formulations courantes qui partaient à l'IA et revenaient en
            // « je n'ai pas accès à ton agenda » — lues sur le vrai calendrier.
            "j'ai quoi demain ?",
            "j'ai quoi aujourd'hui",
            "mon programme de demain",
            "ma journée de demain",
            "what's my day like",
            "anything planned today",
        ).forEach { phrase ->
            assertTrue(
                "« $phrase » doit être une lecture d'agenda, pas « ${LocalIntentEngine.match(phrase, Locale.FR) } »",
                LocalIntentEngine.match(phrase, Locale.FR) is LocalIntent.Agenda,
            )
        }
    }
}
