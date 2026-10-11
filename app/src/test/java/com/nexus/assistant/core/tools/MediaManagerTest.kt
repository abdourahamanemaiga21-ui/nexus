package com.nexus.assistant.core.tools

import com.nexus.assistant.core.ToolResult
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Phase H — tests JVM de MediaManager : commandes média via gateway factice,
 * distinction session présente / absente / refus.
 */
class MediaManagerTest {

    /** Gateway factice : session contrôlable programmée, commandes enregistrées. */
    private class FakeGateway(
        private val hasSession: Boolean = true,
        private val acceptCommand: Boolean = true,
        private val controlWithoutSession: Boolean = false,
    ) : MediaControllerGateway {
        val commands = mutableListOf<String?>()
        override fun activeSession(): Any? = if (hasSession) Any() else null
        override fun canControlWithoutSession(): Boolean = controlWithoutSession
        override fun sendCommand(session: Any?, command: String): Boolean {
            commands += command
            return acceptCommand
        }
        override fun availableCommands(session: Any?): List<String> = listOf("play", "pause")
    }

    private suspend fun MediaManager.exec(intent: com.nexus.assistant.core.NexusIntent): ToolResult =
        execute(com.nexus.assistant.core.NexusAction(intent, name, emptyMap()))

    @Test
    fun `sans gateway l outil est indisponible`(): Unit = runBlocking {
        val result = MediaManager(null).exec(com.nexus.assistant.core.NexusIntent.MEDIA_PAUSE)
        assertIs<ToolResult.Unavailable>(result)
    }

    @Test
    fun `pause avec session active reussit`(): Unit = runBlocking {
        val gw = FakeGateway()
        val result = MediaManager(gw).exec(com.nexus.assistant.core.NexusIntent.MEDIA_PAUSE)
        assertIs<ToolResult.Success>(result)
        assertEquals(listOf<String?>("pause"), gw.commands)
    }

    @Test
    fun `reprise envoie play`(): Unit = runBlocking {
        val gw = FakeGateway()
        MediaManager(gw).exec(com.nexus.assistant.core.NexusIntent.MEDIA_PLAY)
        assertEquals(listOf<String?>("play"), gw.commands)
    }

    @Test
    fun `piste suivante et precedente envoient les bonnes commandes`(): Unit = runBlocking {
        val gw = FakeGateway()
        MediaManager(gw).exec(com.nexus.assistant.core.NexusIntent.MEDIA_NEXT)
        MediaManager(gw).exec(com.nexus.assistant.core.NexusIntent.MEDIA_PREVIOUS)
        assertEquals(listOf<String?>("skipToNext", "skipToPrevious"), gw.commands)
    }

    @Test
    fun `aucune session sans best-effort produit NOT_FOUND honnete`(): Unit = runBlocking {
        val gw = FakeGateway(hasSession = false, controlWithoutSession = false)
        val result = MediaManager(gw).exec(com.nexus.assistant.core.NexusIntent.MEDIA_PAUSE)
        assertIs<ToolResult.NotFound>(result)
        assertTrue(result.message.contains("aucune session média"))
    }

    @Test
    fun `aucune session avec best-effort tente les touches systeme`(): Unit = runBlocking {
        val gw = FakeGateway(hasSession = false, controlWithoutSession = true)
        val result = MediaManager(gw).exec(com.nexus.assistant.core.NexusIntent.MEDIA_PAUSE)
        assertIs<ToolResult.Success>(result)
        assertEquals(listOf<String?>("pause"), gw.commands)
    }

    @Test
    fun `session refusant la commande produit un echec propre`(): Unit = runBlocking {
        val gw = FakeGateway(acceptCommand = false)
        val result = MediaManager(gw).exec(com.nexus.assistant.core.NexusIntent.MEDIA_PAUSE)
        assertIs<ToolResult.Failure>(result)
    }
}
