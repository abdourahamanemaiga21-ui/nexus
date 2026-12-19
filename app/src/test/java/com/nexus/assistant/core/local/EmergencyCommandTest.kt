package com.nexus.assistant.core.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EmergencyCommandTest {

    private fun settings(
        keyword: String = "au secours",
        contact: String = "Maman",
        action: String = "call",
    ) = NexusSettings(
        emergencyKeyword = keyword,
        emergencyContact = contact,
        emergencyAction = action,
    )

    @Test
    fun `mot-clé reconnu malgré la casse et la ponctuation`() {
        val trigger = EmergencyCommand.detect("AU SECOURS !", settings())
        assertNotNull(trigger)
        assertEquals("Maman", trigger!!.contact)
        assertEquals(EmergencyCommand.Action.CALL, trigger.action)
        assertNull("Un appel n'a pas de corps de message", trigger.message)
    }

    @Test
    fun `mot-clé présent dans une phrase plus longue`() {
        val trigger = EmergencyCommand.detect("Nexus, au secours, appelle vite", settings())
        assertNotNull(trigger)
    }

    @Test
    fun `action sms fournit un message court`() {
        val trigger = EmergencyCommand.detect("au secours", settings(action = "sms"))
        assertNotNull(trigger)
        assertEquals(EmergencyCommand.Action.SMS, trigger!!.action)
        assertEquals("Urgence : j'ai besoin d'aide.", trigger.message)
    }

    @Test
    fun `configuration incomplète = rien n'est armé`() {
        assertNull(EmergencyCommand.detect("au secours", settings(keyword = "")))
        assertNull(EmergencyCommand.detect("au secours", settings(keyword = "ok")))
        assertNull(EmergencyCommand.detect("au secours", settings(contact = "   ")))
    }

    @Test
    fun `pas de faux positif sur un mot plus long ou une phrase voisine`() {
        assertNull(EmergencyCommand.detect("le secouriste arrive", settings()))
        assertNull(EmergencyCommand.detect("j'ai besoin d'aide", settings()))
        // Le mot-clé exact reste le seul déclencheur : une faute de frappe ne
        // déclenche pas un appel d'urgence.
        assertNull(EmergencyCommand.detect("au secour", settings()))
    }

    @Test
    fun `le mot-clé est comparé sans accents`() {
        val trigger = EmergencyCommand.detect("AU SÉCOURS", settings(keyword = "au secours"))
        assertNotNull(trigger)
    }

    @Test
    fun `la phrase d'urgence n'est pas confondue avec la commande appele`() {
        // La détection d'urgence est indépendante des autres intents : elle ne
        // doit pas absorber « appelle Maman ».
        assertNull(EmergencyCommand.detect("appelle Maman", settings()))
    }
}
