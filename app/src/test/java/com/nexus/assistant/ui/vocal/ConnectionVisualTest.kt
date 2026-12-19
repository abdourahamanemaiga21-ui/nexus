package com.nexus.assistant.ui.vocal

import com.nexus.assistant.ai.AIError
import com.nexus.assistant.android.ConnectionStatus
import com.nexus.assistant.core.local.CoreState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
        assertEquals("Hors ligne", connectionLabel(ConnectionStatus.OFFLINE, ConnectionLevel.OFFLINE, french = true))
        assertEquals("Offline", connectionLabel(ConnectionStatus.OFFLINE, ConnectionLevel.OFFLINE, french = false))
        assertEquals(
            "Connexion en cours",
            connectionLabel(ConnectionStatus.CONNECTING, ConnectionLevel.RECONNECTING, french = true),
        )
        assertEquals("Connected", connectionLabel(ConnectionStatus.ONLINE, ConnectionLevel.READY, french = false))
    }

    // --- Honnêteté de la pastille (correction d'un faux état) ----------------

    /**
     * Le faux « IA hors ligne » : une panne du fournisseur IA n'est plus
     * présentée comme une coupure Internet. C'est le cœur de la correction.
     */
    @Test
    fun aiFailureWithWorkingNetworkNeverClaimsOffline() {
        AiIssue.entries.filter { it != AiIssue.NONE }.forEach { issue ->
            val label = connectionLabel(
                network = ConnectionStatus.ONLINE,
                level = ConnectionLevel.OFFLINE,
                french = true,
                aiHealth = AiHealth.FAILING,
                issue = issue,
            )
            assertFalse("issue=$issue → « $label » ne doit pas annoncer une coupure", label.contains("Hors ligne"))
            assertFalse(label.contains("hors ligne"))
        }
    }

    @Test
    fun thePillNamesTheExactCause() {
        fun fr(issue: AiIssue) = connectionLabel(
            network = ConnectionStatus.ONLINE,
            level = ConnectionLevel.OFFLINE,
            french = true,
            aiHealth = AiHealth.FAILING,
            issue = issue,
        )

        // La pastille reste COURTE et ne réclame rien au repos : sans clé,
        // Nexus travaille en local, ce n'est pas une panne.
        assertEquals("Mode local", fr(AiIssue.NO_KEY))
        assertEquals("Clé invalide", fr(AiIssue.INVALID_KEY))
        assertEquals("Quota atteint", fr(AiIssue.QUOTA))
        assertEquals("Modèle indisponible", fr(AiIssue.MODEL))
        // Panne du service : « IA indisponible », pas « hors ligne ».
        assertEquals("IA indisponible", fr(AiIssue.SERVER))
        assertEquals("IA indisponible", fr(AiIssue.TIMEOUT))
        assertEquals("IA indisponible", fr(AiIssue.NETWORK))
    }

    /** Un problème de clé se corrige : ce n'est pas une « panne » rouge. */
    @Test
    fun aMissingOrInvalidKeyIsOrangeAndSaysWhatToFix() {
        assertEquals(ConnectionLevel.RECONNECTING, connectionLevel(ConnectionStatus.ONLINE, aiConfigured = false))
        assertEquals(
            "Clé invalide",
            connectionLabel(ConnectionStatus.ONLINE, ConnectionLevel.RECONNECTING, true, AiHealth.UNKNOWN, AiIssue.INVALID_KEY),
        )
    }

    /** Là où « hors ligne » est vrai : le réseau est réellement absent. */
    @Test
    fun offlineIsReservedForARealNetworkOutage() {
        assertEquals(
            "Hors ligne",
            connectionLabel(ConnectionStatus.OFFLINE, ConnectionLevel.OFFLINE, true, AiHealth.OK, AiIssue.NONE),
        )
        assertEquals(
            "Offline",
            connectionLabel(ConnectionStatus.OFFLINE, ConnectionLevel.OFFLINE, false, AiHealth.FAILING, AiIssue.SERVER),
        )
    }

    @Test
    fun everyAiErrorHasADisplayableCause() {
        assertEquals(AiIssue.NONE, aiIssueOf(null))
        assertEquals(AiIssue.NO_KEY, aiIssueOf(AIError.MISSING_KEY))
        assertEquals(AiIssue.INVALID_KEY, aiIssueOf(AIError.AUTH))
        assertEquals(AiIssue.QUOTA, aiIssueOf(AIError.QUOTA))
        assertEquals(AiIssue.MODEL, aiIssueOf(AIError.MODEL_UNAVAILABLE))
        assertEquals(AiIssue.MODEL, aiIssueOf(AIError.VISION_UNSUPPORTED))
        assertEquals(AiIssue.NETWORK, aiIssueOf(AIError.NO_NETWORK))
        assertEquals(AiIssue.TIMEOUT, aiIssueOf(AIError.TIMEOUT))
        assertEquals(AiIssue.SERVER, aiIssueOf(AIError.HTTP))
        assertEquals(AiIssue.EMPTY, aiIssueOf(AIError.EMPTY_RESPONSE))
        assertEquals(AiIssue.EMPTY, aiIssueOf(AIError.INVALID_RESPONSE))
        assertEquals(AiIssue.OTHER, aiIssueOf(AIError.UNKNOWN))
        // Aucune erreur du catalogue n'est oubliée : chacune a une cause.
        AIError.entries.forEach { error ->
            if (error != AIError.MISSING_KEY && error != AIError.AUTH) {
                assertFalse("$error doit rester une panne visible", aiIssueOf(error) == AiIssue.NONE)
            }
        }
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
