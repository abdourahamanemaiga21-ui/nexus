package com.nexus.assistant.ai

import com.nexus.assistant.ai.prompts.NexusPrompts
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Anti-régression de la boucle agenda.
 *
 * Le prompt système ne doit plus contenir la phrase « je n'ai pas accès à
 * l'agenda » ni demander à l'IA de reformuler avec « mon agenda » : ces
 * formulations amorçaient la réponse calendrier à chaque tour, même pour une
 * salutation. La règle reste neutre : Nexus lit l'agenda localement.
 */
class PromptAgendaTest {

    @Test
    fun `le prompt ne souffle pas la phrase d indisponibilite`() {
        val prompt = NexusPrompts.systemPrompt

        assertFalse(
            "Le prompt ne doit plus contenir « je n'ai pas accès à l'agenda »",
            prompt.contains("pas accès à l'agenda", ignoreCase = true) ||
                prompt.contains("pas accès au calendrier", ignoreCase = true),
        )
        assertFalse(
            "Le prompt ne doit plus demander de reformuler avec « mon agenda »",
            prompt.contains("demande-la avec", ignoreCase = true),
        )
    }

    @Test
    fun `la regle agenda reste conditionnelle et locale`() {
        val prompt = NexusPrompts.systemPrompt
        assertTrue(prompt.contains("uniquement si l'utilisateur parle de son agenda"))
        assertTrue(prompt.contains("Nexus lit et crée les événements localement"))
        assertFalse(prompt.contains("ouvrir une application d'agenda", ignoreCase = true))
    }

    @Test
    fun `le prompt construit ne contient pas de faux avis`() {
        val prompt = NexusPrompts.buildSystemPrompt(
            locale = "fr",
            sessionDigest = "",
            nowLocal = "lundi 19 octobre 2026, 12:00",
        )
        assertFalse(prompt.contains("autorise l'accès au calendrier", ignoreCase = true))
        assertFalse(prompt.contains("aucun agenda", ignoreCase = true))
    }
}
