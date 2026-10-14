package com.nexus.assistant.core.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * L'autorisation est globale par catégorie et demandée une seule fois : la
 * catégorie d'une action doit donc être sans ambiguïté, et son identifiant
 * stable (il est persisté dans les réglages).
 */
class ActionCategoryTest {

    @Test
    fun `chaque action sensible a sa categorie`() {
        assertEquals(ActionCategory.CALLS, ActionCategory.of("call"))
        assertEquals(ActionCategory.MESSAGES, ActionCategory.of("sms"))
        assertEquals(ActionCategory.MESSAGES, ActionCategory.of("whatsapp"))
        assertEquals(ActionCategory.MESSAGES, ActionCategory.of("message"))
        assertEquals(ActionCategory.EMAIL, ActionCategory.of("email"))
        assertEquals(ActionCategory.CALENDAR, ActionCategory.of("calendar"))
    }

    @Test
    fun `une action ordinaire ne demande aucune autorisation`() {
        listOf("open_app", "open_url", "search", "memory", "note", "reminder").forEach { action ->
            assertNull(ActionCategory.of(action), "« $action » ne doit pas déclencher d'autorisation")
        }
    }

    @Test
    fun `la demande annonce clairement qu elle est unique`() {
        val fr = ActionCategory.CALLS.request(fr = true)
        assertTrue(fr.contains("une seule fois"), fr)
        assertTrue(ActionCategory.MESSAGES.request(fr = false).lowercase().contains("only once"))
    }

    @Test
    fun `les identifiants restent stables car persistes`() {
        assertEquals("calls", ActionCategory.CALLS.id)
        assertEquals("messages", ActionCategory.MESSAGES.id)
        assertEquals("email", ActionCategory.EMAIL.id)
        assertEquals("calendar", ActionCategory.CALENDAR.id)
    }
}
