package com.nexus.assistant.core.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Phase 11 — marqueurs d'action de l'IA : ils sont extraits proprement, jamais
 * affichés à l'utilisateur, et un marqueur mal formé ne déclenche rien.
 */
class ActionDirectivesTest {

    @Test
    fun `un marqueur simple est extrait et retire du texte`() {
        val (text, directives) = ActionDirectives.parse("J'ouvre WhatsApp.\n[ACTION:open_app|WhatsApp]")
        assertEquals("J'ouvre WhatsApp.", text)
        assertEquals(1, directives.size)
        assertEquals("open_app", directives[0].action)
        assertEquals(listOf("WhatsApp"), directives[0].args)
        assertEquals("WhatsApp", directives[0].first)
    }

    @Test
    fun `plusieurs actions gardent l ordre et leurs arguments`() {
        val (text, directives) = ActionDirectives.parse(
            "Je m'en occupe.\n[ACTION:sms|+22177000000|j'arrive dans 5 minutes]\n[ACTION:media_pause]",
        )
        assertEquals("Je m'en occupe.", text)
        assertEquals(listOf("sms", "media_pause"), directives.map { it.action })
        assertEquals(listOf("+22177000000", "j'arrive dans 5 minutes"), directives[0].args)
        assertTrue(directives[1].args.isEmpty())
        assertEquals("", directives[1].first)
    }

    @Test
    fun `le marqueur est insensible a la casse et aux espaces`() {
        val (text, directives) = ActionDirectives.parse("D'accord. [ action : Open_App | Spotify ]")
        assertEquals("D'accord.", text)
        assertEquals("open_app", directives.single().action)
        assertEquals("Spotify", directives.single().first)
    }

    @Test
    fun `un marqueur mal forme ou inconnu n execute rien`() {
        val (text, directives) = ActionDirectives.parse("Rien ici [ACTION] et [ACTION:] fin.")
        assertEquals("Rien ici [ACTION] et [ACTION:] fin.", text)
        assertTrue(directives.isEmpty())
        assertTrue("open_app" !in ActionDirectives.SENSITIVE)
        assertTrue("call" in ActionDirectives.SENSITIVE)
        assertTrue("sms" in ActionDirectives.SENSITIVE)
    }

    @Test
    fun `un texte sans marqueur est rendu tel quel`() {
        val original = "Salut !\nComment vas-tu ?\n\nVoici une liste :\n- un\n- deux"
        val (text, directives) = ActionDirectives.parse(original)
        assertEquals(original, text)
        assertTrue(directives.isEmpty())
    }
}
