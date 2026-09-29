package com.nexus.assistant.voice

import com.nexus.assistant.core.NexusContext
import com.nexus.assistant.core.NexusCortex
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.NexusResponse
import com.nexus.assistant.core.NexusState
import com.nexus.assistant.ui.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Couche vocale (Phase G) : 100 % hors ligne — sans microphone, sans
 * haut-parleur, sans réseau, sans clé. Les moteurs sont des fakes qui émettent
 * exactement les [VoiceEvent] du contrat ; le cerveau est un [NexusCortex]
 * factice (même approche que la Phase F).
 *
 * Noms de tests ASCII (contrainte FS de l'environnement de build).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceSessionTest {

    // --- Fakes --------------------------------------------------------------

    /** Moteur STT factice : le test contrôle quand il émet ses événements. */
    private class FakeSpeech(
        available: Boolean = true,
        permission: Boolean = true,
    ) : SpeechEngine {
        override val isAvailable: Boolean = available
        override val hasMicrophonePermission: Boolean = permission
        override var listener: ((VoiceEvent) -> Unit)? = null
        var started: Int = 0
        var stopped: Int = 0
        var cancelled: Int = 0
        var disposed: Int = 0

        fun emit(event: VoiceEvent) = listener?.invoke(event)

        override fun startListening(languageTag: String) {
            started++
            listener?.invoke(VoiceEvent.ListeningStarted)
        }

        override fun stopListening() {
            stopped++
            listener?.invoke(VoiceEvent.ListeningStopped)
        }

        override fun cancelListening() {
            cancelled++
        }

        override fun dispose() {
            disposed++
        }
    }

    /** TTS factice : speak enregistré, fin de lecture contrôlée par le test. */
    private class FakeTts(
        private val speakSucceeds: Boolean = true,
    ) : TTSManager {
        override val isReady: Boolean = true
        override var onFinished: (() -> Unit)? = null
        val spoken = mutableListOf<String>()
        var speaking: Boolean = false
        var released: Int = 0

        override fun speak(text: String): Boolean {
            spoken += text
            speaking = speakSucceeds
            return speakSucceeds
        }

        override fun stop() {
            speaking = false
            onFinished?.invoke()
        }

        override fun isSpeaking(): Boolean = speaking
        override fun release() {
            released++
        }
    }

    /** Cerveau factice : réponse programmée, entrées enregistrées. */
    private class ScriptedBrain(
        private val response: NexusResponse =
            NexusResponse("Reponse du cerveau", NexusIntent.CHAT, NexusState.SPEAKING),
    ) : NexusCortex {
        val inputs = mutableListOf<String>()
        override suspend fun process(input: String, context: NexusContext): NexusResponse {
            inputs += input
            return response
        }

        override suspend fun executePending(response: NexusResponse): NexusResponse = response
    }

    /** Harnais : viewmodel + session + fakes accessibles directement. */
    private class Harness(
        val vm: ChatViewModel,
        val session: VoiceSession,
        val speech: FakeSpeech,
        val tts: FakeTts,
    )

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun build(
        brain: NexusCortex = ScriptedBrain(),
        speech: FakeSpeech = FakeSpeech(),
        tts: FakeTts = FakeTts(),
    ): Harness {
        val vm = ChatViewModel(brain, speech, tts)
        return Harness(vm, vm.voice!!, speech, tts)
    }

    // --- Cycle normal ---------------------------------------------------------

    @Test
    fun idleInitial() {
        val h = build()
        assertEquals(VoiceState.IDLE, h.session.state.value)
    }

    @Test
    fun startListeningEntersListening() {
        val h = build()
        assertTrue(h.session.startListening())
        assertEquals(VoiceState.LISTENING, h.session.state.value)
        assertEquals(1, h.speech.started)
    }

    @Test
    fun finalResultDrivesFullCycleToSpeakingThenIdle() = runTest {
        val h = build()
        h.session.startListening()
        h.speech.emit(VoiceEvent.FinalResult("Bonjour Nexus"))
        advanceUntilIdle()

        // Le message utilisateur entre dans la conversation commune.
        assertEquals("Bonjour Nexus", h.vm.ui.value.messages.last { it.fromUser }.text)
        // La réponse du cerveau est lue par le TTS.
        assertEquals(listOf("Reponse du cerveau"), h.tts.spoken)
        // Fin de lecture → IDLE.
        h.tts.onFinished?.invoke()
        assertEquals(VoiceState.IDLE, h.session.state.value)
    }

    @Test
    fun recognizedTextGoesToBrainOnce() = runTest {
        val brain = ScriptedBrain()
        val h = build(brain = brain)
        h.speech.emit(VoiceEvent.FinalResult("Quelle heure est-il"))
        advanceUntilIdle()
        // La voix est passée par le ChatViewModel : le cerveau l'a reçue une fois.
        assertEquals(listOf("Quelle heure est-il"), brain.inputs)
    }

    @Test
    fun partialResultsNeverCreateHistory() = runTest {
        val h = build()
        h.session.startListening()
        h.speech.emit(VoiceEvent.PartialResult("Quel"))
        h.speech.emit(VoiceEvent.PartialResult("Quelle heure"))
        advanceUntilIdle()
        assertEquals(1, h.vm.ui.value.messages.size) // accueil seul
        assertEquals("Quelle heure", h.session.partial.value)
        h.speech.emit(VoiceEvent.FinalResult("Quelle heure est-il"))
        advanceUntilIdle()
        // Un seul message utilisateur final (les partiels n'ont rien historisé).
        assertEquals(1, h.vm.ui.value.messages.count { it.fromUser })
    }

    @Test
    fun thinkingThenSpeakingTransitions() = runTest {
        val h = build()
        h.session.startListening()
        h.speech.emit(VoiceEvent.FinalResult("Test"))
        // THINKING porté par le ChatViewModel (busy) pendant le traitement.
        assertEquals(VoiceState.THINKING, h.session.state.value)
        assertTrue(h.vm.ui.value.busy)
        advanceUntilIdle()
        assertEquals(VoiceState.SPEAKING, h.session.state.value)
    }

    @Test
    fun stopListeningReturnsToIdle() {
        val h = build()
        h.session.startListening()
        h.session.stopListening()
        assertEquals(1, h.speech.stopped)
        assertEquals(VoiceState.IDLE, h.session.state.value)
    }

    @Test
    fun cancelListeningResetsWithoutListeningStopped() {
        val h = build()
        h.session.startListening()
        h.session.cancel()
        assertEquals(VoiceState.IDLE, h.session.state.value)
        assertEquals(1, h.speech.cancelled)
        assertEquals("", h.session.partial.value)
    }

    // --- Erreurs --------------------------------------------------------------

    @Test
    fun emptyFinalResultIsRejectedWithMessage() {
        val h = build()
        h.session.startListening()
        h.speech.emit(VoiceEvent.FinalResult("   "))
        assertEquals(VoiceState.IDLE, h.session.state.value)
        assertEquals("Je n'ai pas compris.", h.session.error.value)
        assertEquals(1, h.vm.ui.value.messages.size) // rien dans l'historique
    }

    @Test
    fun sttErrorGoesToStableIdle() {
        val h = build()
        h.session.startListening()
        h.speech.emit(VoiceEvent.SttError("Aucune parole detectee."))
        assertEquals(VoiceState.IDLE, h.session.state.value)
        assertEquals("Aucune parole detectee.", h.session.error.value)
        assertEquals(1, h.vm.ui.value.messages.size)
    }

    @Test
    fun deniedPermissionBlocksListeningWithMessage() {
        val h = build()
        h.session.onMicrophoneDenied()
        assertEquals(VoiceState.IDLE, h.session.state.value)
        assertEquals(
            "Le microphone n'est pas autorisé. Autorise-le dans les réglages pour parler à Nexus.",
            h.session.error.value,
        )
    }

    @Test
    fun unavailableEngineIsRefusedBeforeListening() {
        val h = build(speech = FakeSpeech(available = false))
        assertFalse(h.session.startListening())
        assertEquals(0, h.speech.started)
        assertEquals(VoiceState.IDLE, h.session.state.value)
        assertEquals("La reconnaissance vocale est indisponible.", h.session.error.value)
    }

    @Test
    fun missingMicroPermissionIsRefused() {
        val h = build(speech = FakeSpeech(permission = false))
        assertFalse(h.session.startListening())
        assertEquals(0, h.speech.started)
        assertEquals("Le microphone n'est pas autorisé.", h.session.error.value)
    }

    // --- Interruptions et cycle de vie ----------------------------------------

    @Test
    fun stopSpeakingReturnsToIdle() = runTest {
        val h = build()
        h.speech.emit(VoiceEvent.FinalResult("Parle moi"))
        advanceUntilIdle()
        assertEquals(VoiceState.SPEAKING, h.session.state.value)
        h.session.stopSpeaking()
        assertEquals(VoiceState.IDLE, h.session.state.value)
        assertFalse(h.tts.speaking)
    }

    @Test
    fun newSessionDuringSpeakingInterruptsTts() = runTest {
        val h = build()
        h.speech.emit(VoiceEvent.FinalResult("Parle moi"))
        advanceUntilIdle()
        assertEquals(VoiceState.SPEAKING, h.session.state.value)

        assertTrue(h.session.startListening()) // interruption explicite
        // Le TTS a été coupé et l'écoute a repris.
        assertFalse(h.tts.speaking)
        assertEquals(VoiceState.LISTENING, h.session.state.value)
    }

    @Test
    fun newSessionAfterInterruptionCompletesNormally() = runTest {
        val h = build()
        h.speech.emit(VoiceEvent.FinalResult("Premiere demande"))
        advanceUntilIdle()
        h.session.stopSpeaking()
        h.speech.emit(VoiceEvent.FinalResult("Deuxieme demande"))
        advanceUntilIdle()
        // Les deux demandes sont passées, aucune réponse mélangée.
        assertEquals(2, h.vm.ui.value.messages.count { it.fromUser })
        assertEquals(2, h.tts.spoken.size)
    }

    @Test
    fun mixedTextThenVoiceSharesOneConversation() = runTest {
        val brain = ScriptedBrain()
        val h = build(brain = brain)
        h.vm.send("Bonjour Nexus") // texte
        advanceUntilIdle()
        h.speech.emit(VoiceEvent.FinalResult("Capitale du Mali")) // voix
        advanceUntilIdle()
        h.vm.send("Information sur cette ville") // texte
        advanceUntilIdle()

        val userMessages = h.vm.ui.value.messages.filter { it.fromUser }.map { it.text }
        assertEquals(
            listOf("Bonjour Nexus", "Capitale du Mali", "Information sur cette ville"),
            userMessages,
        )
        assertEquals(3, brain.inputs.size) // une seule conversation, un seul cerveau
    }

    @Test
    fun brainErrorLeavesStableState() = runTest {
        val failing = ScriptedBrain(
            response = NexusResponse(
                "Pas de connexion reseau.",
                NexusIntent.CHAT,
                NexusState.IDLE,
                error = "NO_NETWORK",
            ),
        )
        val h = build(brain = failing)
        h.speech.emit(VoiceEvent.FinalResult("Test"))
        advanceUntilIdle()
        // Erreur cerveau : état vocal stable, message lisible affiché, rien au TTS.
        assertEquals(VoiceState.IDLE, h.session.state.value)
        assertEquals("Pas de connexion reseau.", h.session.error.value)
        assertTrue(h.tts.spoken.isEmpty())
    }

    @Test
    fun ttsUnavailableNeverBlocksState() = runTest {
        val h = build(tts = FakeTts(speakSucceeds = false))
        h.speech.emit(VoiceEvent.FinalResult("Test"))
        advanceUntilIdle()
        // speak() a refusé : retour IDLE au lieu de rester SPEAKING.
        assertEquals(VoiceState.IDLE, h.session.state.value)
    }

    @Test
    fun ttsFinishedEventReturnsToIdle() = runTest {
        val h = build()
        h.speech.emit(VoiceEvent.FinalResult("Test"))
        advanceUntilIdle()
        assertEquals(VoiceState.SPEAKING, h.session.state.value)
        // La fin de lecture (callback TTS) est routée par les événements vocaux.
        h.tts.onFinished?.invoke()
        assertEquals(VoiceState.IDLE, h.session.state.value)
    }

    @Test
    fun releaseCleansEverything() {
        val h = build()
        h.session.startListening()
        h.session.release()
        assertEquals(1, h.speech.disposed)
        assertEquals(1, h.tts.released)
        assertNull(h.speech.listener)
        assertNull(h.tts.onFinished)
        assertEquals(VoiceState.IDLE, h.session.state.value)
    }

    @Test
    fun voiceSubmitRefusedWhenBusyDoesNotHang() = runTest {
        val h = build()
        h.vm.send("Premiere requete")
        // Deuxième soumission vocale pendant le traitement : refusée sans blocage.
        var callbackResult: Boolean? = null
        h.vm.submit("Deuxieme", callback = { callbackResult = it })
        assertEquals(false, callbackResult)
        advanceUntilIdle()
        // Une seule requête est passée ; aucune réponse mélangée.
        assertEquals(1, h.vm.ui.value.messages.count { it.fromUser })
    }
}
