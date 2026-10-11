package com.nexus.assistant.ui.vocal

import com.nexus.assistant.android.ConnectionStatus
import com.nexus.assistant.core.local.CoreState
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionVisualTest {

    @Test
    fun offlineNetworkShowsRedRegardlessOfAi() {
        assertEquals(ConnectionLevel.OFFLINE, connectionLevel(ConnectionStatus.OFFLINE, aiConfigured = true))
        assertEquals(ConnectionLevel.OFFLINE, connectionLevel(ConnectionStatus.OFFLINE, aiConfigured = false))
    }

    @Test
    fun connectingNetworkShowsOrange() {
        assertEquals(ConnectionLevel.RECONNECTING, connectionLevel(ConnectionStatus.CONNECTING, aiConfigured = true))
    }

    @Test
    fun onlineWithoutAiKeyShowsOrange() {
        assertEquals(ConnectionLevel.RECONNECTING, connectionLevel(ConnectionStatus.ONLINE, aiConfigured = false))
    }

    @Test
    fun onlineWithAiKeyShowsGreen() {
        assertEquals(ConnectionLevel.READY, connectionLevel(ConnectionStatus.ONLINE, aiConfigured = true))
    }

    @Test
    fun labelsAreLocalized() {
        assertEquals("Hors ligne", connectionLabel(ConnectionLevel.OFFLINE, french = true))
        assertEquals("Offline", connectionLabel(ConnectionLevel.OFFLINE, french = false))
        assertEquals("Reconnexion", connectionLabel(ConnectionLevel.RECONNECTING, french = true))
        assertEquals("Connected", connectionLabel(ConnectionLevel.READY, french = false))
    }

    @Test
    fun stateLabelsAreUppercaseAndLocalized() {
        assertEquals("EN ATTENTE", vocalStateLabel(CoreState.IDLE, french = true))
        assertEquals("ÉCOUTE", vocalStateLabel(CoreState.LISTENING, french = true))
        assertEquals("RÉFLEXION", vocalStateLabel(CoreState.THINKING, french = true))
        assertEquals("PAROLE", vocalStateLabel(CoreState.SPEAKING, french = true))
        assertEquals("EXÉCUTION", vocalStateLabel(CoreState.EXECUTING, french = true))
        assertEquals("LISTENING", vocalStateLabel(CoreState.LISTENING, french = false))
    }
}
