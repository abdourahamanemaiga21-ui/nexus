package com.nexus.assistant.core.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Partie 7 — routines nommées : la CRÉATION (« crée une routine du matin :
 * … ») ne doit pas être confondue avec le LANCEMENT (« lance la routine du
 * matin »).
 */
class RoutineCreationTest {

    @Test
    fun `creation en francais avec etapes separees`() {
        val hit = QuickCommandEngine.match(
            "crée une routine du matin : ouvre WhatsApp puis mets un minuteur de 5 minutes, puis coupe la sonnerie",
        )
        assertTrue("création attendue, obtenu $hit", hit is QuickCommand.CreateRoutine)
        val command = hit as QuickCommand.CreateRoutine
        assertEquals("matin", command.name)
        assertEquals(3, command.steps.size)
        assertEquals("ouvre WhatsApp", command.steps[0])
        assertTrue(command.steps[1].startsWith("mets un minuteur"))
    }

    @Test
    fun `creation en anglais, nom avant le mot routine`() {
        val hit = QuickCommandEngine.match("create a morning routine: open WhatsApp, then play music")
        assertTrue("création attendue, obtenu $hit", hit is QuickCommand.CreateRoutine)
        val command = hit as QuickCommand.CreateRoutine
        assertEquals("morning", command.name)
        assertEquals(2, command.steps.size)
    }

    @Test
    fun `lancer une routine reste un lancement`() {
        val hit = QuickCommandEngine.match("lance la routine du matin")
        assertTrue("lancement attendu, obtenu $hit", hit is QuickCommand.RunRoutine)
        assertEquals("matin", (hit as QuickCommand.RunRoutine).name.trim())
    }

    @Test
    fun `une creation sans etape n'est pas une routine`() {
        // Aucune étape après le séparateur : on ne crée pas une routine vide.
        val hit = QuickCommandEngine.match("crée une routine du matin :")
        assertTrue("obtenu $hit", hit !is QuickCommand.CreateRoutine)
    }
}
