package com.nexus.assistant.ui

import com.nexus.assistant.ai.AIOrchestrator
import com.nexus.assistant.ai.AIRequest
import com.nexus.assistant.ai.AIReply
import com.nexus.assistant.ai.AiResult
import com.nexus.assistant.ai.AIError
import com.nexus.assistant.android.ConnectionStatus
import com.nexus.assistant.android.NetworkStatusSource
import com.nexus.assistant.core.local.InMemoryKeyValueStore
import com.nexus.assistant.core.local.NexusStore
import com.nexus.assistant.ui.modern.NexusViewModel
import com.nexus.assistant.ui.vocal.AiHealth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Barre de saisie « à tout moment » : un message écrit pendant que Nexus
 * travaille n'est jamais perdu. Il s'affiche immédiatement dans le fil et
 * part dès que le tour en cours est terminé (file locale).
 *
 * Le ViewModel démarre une boucle de ticker : on pilote donc l'horloge
 * virtuelle pas à pas ([StandardTestDispatcher.scheduler] + runCurrent)
 * plutôt qu'avec runTest, qui attendrait une file de tâches sans fin.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NexusViewModelQueueTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Source réseau factice : on pilote les transitions à la main. */
    private class FakeNetwork(initial: ConnectionStatus) : NetworkStatusSource {
        val flow = MutableStateFlow(initial)
        override val status: StateFlow<ConnectionStatus> = flow
        override fun refresh() = Unit
    }

    /** IA factice : échoue une fois (panne passagère), puis répond. */
    private class FlakyAI : AIOrchestrator {
        var calls = 0
        override suspend fun complete(request: AIRequest): AiResult {
            calls++
            return if (calls == 1) {
                AiResult.failure(AIError.NO_NETWORK, "gemini")
            } else {
                AiResult.success(AIReply("reponse $calls", "gemini"))
            }
        }
    }

    /** IA factice : le premier appel reste bloqué sur une porte. */
    private class GatedAI : AIOrchestrator {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val seen = mutableListOf<String>()

        override suspend fun complete(request: AIRequest): AiResult {
            calls++
            seen += request.userMessage
            if (calls == 1) gate.await()
            return AiResult.success(AIReply("reponse $calls", "gemini"))
        }
    }

    private fun viewModel(ai: AIOrchestrator): NexusViewModel = NexusViewModel(
        ai = ai,
        store = NexusStore(InMemoryKeyValueStore()),
        aiConfigured = { true },
    )

    private fun step() = dispatcher.scheduler.runCurrent()

    @Test
    fun `la construction survit quand l etat reseau est deja en ligne`() {
        // Main « immédiat » : comme sur le téléphone, le collecteur réseau livre
        // l'état courant PENDANT le constructeur (Dispatchers.Main.immediate).
        // Placé trop haut dans le corps de classe, ce collect appelait
        // drainOutbox avant l'initialisation de la boîte d'envoi — plantage à
        // chaque ouverture de l'application.
        Dispatchers.setMain(UnconfinedTestDispatcher(dispatcher.scheduler))
        val vm = NexusViewModel(
            ai = FlakyAI(),
            store = NexusStore(InMemoryKeyValueStore()),
            networkSource = FakeNetwork(ConnectionStatus.ONLINE),
            aiConfigured = { true },
        )

        assertEquals(0, vm.ui.value.pending)
        assertEquals(0, vm.queuedCount)
    }

    @Test
    fun `un message ecrit pendant que Nexus travaille est mis en file puis traite`() {
        val ai = GatedAI()
        val vm = viewModel(ai)

        vm.send("Explique la photosynthese")
        step()
        assertEquals(1, ai.calls, "le premier tour doit partir tout de suite")
        assertTrue(vm.ui.value.busy)

        // Deuxième message pendant que Nexus réfléchit : affiché, pas perdu.
        vm.send("Et la respiration cellulaire ?")
        assertEquals(2, vm.ui.value.messages.count { it.fromUser })
        assertEquals(1, vm.queuedCount)
        assertEquals(1, ai.calls, "rien ne doit partir avant la fin du tour en cours")

        ai.gate.complete(Unit)
        step() // fin du tour 1 → drainage de la file
        step() // tour 2 (l'IA répond immédiatement cette fois)

        assertEquals(2, ai.calls)
        assertEquals(0, vm.queuedCount)
        assertTrue(ai.seen.containsAll(listOf("Explique la photosynthese", "Et la respiration cellulaire ?")))
        assertFalse(vm.ui.value.busy)
    }

    @Test
    fun `une panne ia passagere garde le message et le renvoie au retour du reseau`() {
        val network = FakeNetwork(ConnectionStatus.ONLINE)
        val ai = FlakyAI()
        val vm = NexusViewModel(
            ai = ai,
            store = NexusStore(InMemoryKeyValueStore()),
            networkSource = network,
            aiConfigured = { true },
        )
        step() // démarre le collecteur réseau

        vm.send("Explique la photosynthese")
        step()

        assertEquals(1, ai.calls)
        assertEquals(1, vm.ui.value.pending, "le message doit être gardé, pas perdu")
        assertEquals(AiHealth.FAILING, vm.aiHealth.value)
        assertTrue(
            vm.ui.value.messages.last().text.contains("gardé"),
            "l'utilisateur doit être prévenu honnêtement",
        )

        // Coupure puis retour du réseau : le message gardé repart tout seul.
        network.flow.value = ConnectionStatus.OFFLINE
        step()
        assertEquals(1, ai.calls, "aucun réessai pendant la coupure")

        network.flow.value = ConnectionStatus.ONLINE
        step() // collecteur → vidage de la boîte d'envoi
        step() // tour réessayé

        assertEquals(2, ai.calls)
        assertEquals(0, vm.ui.value.pending)
        assertEquals(AiHealth.OK, vm.aiHealth.value)
        assertTrue(vm.ui.value.messages.any { it.text == "reponse 2" })
    }

    @Test
    fun `une panne ia est reessayee toute seule sans changement de reseau`() {
        // Le cas qui faisait croire à une déconnexion : le fournisseur a
        // hoqueté alors que le réseau n'a jamais bougé (il reste ONLINE).
        // Le message gardé doit repartir de lui-même, pas attendre une
        // transition réseau qui n'arrivera jamais.
        val network = FakeNetwork(ConnectionStatus.ONLINE)
        val ai = FlakyAI()
        val vm = NexusViewModel(
            ai = ai,
            store = NexusStore(InMemoryKeyValueStore()),
            networkSource = network,
            aiConfigured = { true },
        )
        step() // démarre le collecteur réseau

        vm.send("Explique la photosynthese")
        step()
        assertEquals(1, ai.calls)
        assertEquals(1, vm.ui.value.pending)

        // Aucun changement d'état réseau : on avance seulement le temps.
        dispatcher.scheduler.advanceTimeBy(4_100)
        step()
        step()

        assertEquals(2, ai.calls, "le message gardé doit être retenté automatiquement")
        assertEquals(0, vm.ui.value.pending)
        assertEquals(AiHealth.OK, vm.aiHealth.value)
    }

    @Test
    fun `une panne ia avec bonne connexion ne pretend pas que le reseau est coupe`() {
        val network = FakeNetwork(ConnectionStatus.ONLINE)
        val vm = NexusViewModel(
            ai = FlakyAI(),
            store = NexusStore(InMemoryKeyValueStore()),
            networkSource = network,
            aiConfigured = { true },
        )
        step()

        vm.send("Explique la photosynthese")
        step()

        val notice = vm.ui.value.messages.last().text
        assertTrue(notice.contains("gardé"), "le message doit rester, pas disparaître : $notice")
        assertTrue(notice.contains("connexion fonctionne"), "la cause réelle doit être dite : $notice")
        assertFalse(
            notice.contains("interrompue") || notice.contains("Pas de réseau"),
            "aucune coupure annoncée quand le réseau est bon : $notice",
        )
    }

    @Test
    fun `stop vide la file et remet Nexus au repos`() {
        val ai = GatedAI()
        val vm = viewModel(ai)

        vm.send("Explique la photosynthese")
        step()
        vm.send("Et la respiration cellulaire ?")
        assertEquals(1, vm.queuedCount)

        vm.stopAll()
        assertEquals(0, vm.queuedCount)
        assertFalse(vm.ui.value.busy)

        ai.gate.complete(Unit)
        step()
        assertEquals(1, ai.calls, "STOP = arrêt franc : le message en file ne part pas")
    }
}
