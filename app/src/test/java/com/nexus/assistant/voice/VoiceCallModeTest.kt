package com.nexus.assistant.voice

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Mode appel continu : le micro ne se ferme jamais tout seul, la voix de Nexus
 * est interrompue par la parole de l'utilisateur, « stop » coupe la synthèse,
 * et le service premier plan est prévenu à l'ouverture comme à la fermeture.
 *
 * Aucun Android, aucun micro, aucun haut-parleur : les moteurs sont des fakes
 * qui émettent exactement les [VoiceEvent] du contrat.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceCallModeTest {

    // --- Fakes --------------------------------------------------------------

    private class FakeSpeech : SpeechEngine {
        override val isAvailable = true
        override val hasMicrophonePermission = true
        override var listener: ((VoiceEvent) -> Unit)? = null
        var started = 0
        var stopped = 0
        var cancelled = 0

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

        override fun dispose() = Unit
    }

    private class FakeTts : TTSManager {
        override val isReady = true
        override var onFinished: (() -> Unit)? = null
        val spoken = mutableListOf<String>()
        var speaking = false

        override fun speak(text: String): Boolean {
            spoken += text
            speaking = true
            return true
        }

        override fun stop() {
            speaking = false
            onFinished?.invoke()
        }

        override fun isSpeaking(): Boolean = speaking
        override fun release() = Unit
    }

    /** Pont factice : réponse immédiate, comptage des tours soumis. */
    private class FakeBridge : VoiceChatBridge {
        val turns = mutableListOf<String>()
        var reply: String? = "Reponse du cerveau"
        var error: String? = null

        override fun submit(text: String, callback: (Boolean) -> Unit) {
            turns += text
            callback(reply != null)
        }

        override val lastAssistantText: String? get() = reply
        override val lastError: String? get() = error
    }

    /** Surveillance du micro factice : le test décide quand l'utilisateur parle. */
    private class FakeBargeIn : BargeInMonitor {
        override val isAvailable = true
        private var onSpeech: ((VoiceGate.Features?) -> Unit)? = null
        var playbackSeen = false
        var starts = 0
        var stops = 0

        override fun setPlaybackActive(active: Boolean) {
            playbackSeen = active
        }

        override fun start(onSpeech: (VoiceGate.Features?) -> Unit) {
            starts++
            this.onSpeech = onSpeech
        }

        override fun stop() {
            stops++
            onSpeech = null
        }

        override fun dispose() = Unit

        /**
         * L'utilisateur reprend la parole pendant que Nexus parle.
         * [features] permet de simuler l'empreinte vocale captée (Partie 7).
         */
        fun speakNow(features: VoiceGate.Features? = null) = onSpeech?.invoke(features)
    }

    private class Harness(
        val session: VoiceSession,
        val speech: FakeSpeech,
        val tts: FakeTts,
        val bridge: FakeBridge,
        val bargeIn: FakeBargeIn,
        val callActive: MutableList<Boolean>,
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

    private fun build(): Harness {
        val speech = FakeSpeech()
        val tts = FakeTts()
        val bridge = FakeBridge()
        val bargeIn = FakeBargeIn()
        val callActive = mutableListOf<Boolean>()
        val session = VoiceSession(
            speechEngine = speech,
            tts = tts,
            bridge = bridge,
            bargeIn = bargeIn,
            onCallActive = { callActive += it },
        )
        return Harness(session, speech, tts, bridge, bargeIn, callActive)
    }

    // --- Le mode s'ouvre et ne se ferme que sur ordre ------------------------

    @Test
    fun `la conversation signale l hote puis ne se ferme que sur ordre`() = runTest {
        val h = build()
        assertTrue(h.session.startConversation())
        advanceUntilIdle()
        assertEquals(listOf(true), h.callActive)
        assertTrue(h.session.conversation.value)

        // Quatre tours silencieux d'affilée : la conversation tient bon.
        repeat(4) {
            h.speech.emit(VoiceEvent.SttError("Aucune parole détectée.", noSpeech = true))
            advanceUntilIdle()
        }
        assertTrue(h.session.conversation.value, "le silence ne doit jamais couper le mode appel")
        assertTrue(h.speech.started >= 5, "l'écoute doit repartir après chaque silence")

        // Seul l'utilisateur arrête.
        h.session.stopConversation()
        assertEquals(listOf(true, false), h.callActive)
        assertFalse(h.session.conversation.value)
    }

    @Test
    fun `un moteur muet est relance au lieu d abandonner`() = runTest {
        val h = build()
        h.session.startConversation()
        advanceUntilIdle()
        val before = h.speech.started

        // Erreurs recuperables repetees : la conversation continue.
        repeat(3) {
            h.speech.emit(VoiceEvent.SttError("La reconnaissance est occupée. Réessaie."))
            advanceTimeout()
        }
        assertTrue(h.session.conversation.value)
        assertTrue(h.speech.started > before)
    }

    @Test
    fun `une erreur de permission arrete au contraire la conversation`() = runTest {
        val h = build()
        h.session.startConversation()
        advanceUntilIdle()
        h.speech.emit(VoiceEvent.SttError("Le microphone n'est pas autorisé."))
        advanceUntilIdle()
        assertFalse(h.session.conversation.value)
        assertEquals(listOf(true, false), h.callActive)
    }

    // --- Réponse parlée et reprise immédiate --------------------------------

    @Test
    fun `la lecture est surveillee et le micro repart aussitot apres`() = runTest {
        val h = build()
        h.session.startConversation()
        advanceUntilIdle()
        h.speech.emit(VoiceEvent.FinalResult("Quelle heure est-il"))
        advanceUntilIdle()
        assertEquals(listOf("Quelle heure est-il"), h.bridge.turns)
        assertEquals(1, h.bargeIn.starts)
        assertTrue(h.bargeIn.playbackSeen, "le seuil de détection doit s'élever pendant le TTS")
        assertEquals(1, h.tts.spoken.size)

        val startsBefore = h.speech.started
        h.tts.onFinished?.invoke()
        advanceUntilIdle()
        assertTrue(h.speech.started > startsBefore, "l'écoute reprend après la réponse")
    }

    @Test
    fun `la voix de l utilisateur coupe le tts et rend le micro`() = runTest {
        val h = build()
        h.session.startConversation()
        advanceUntilIdle()
        h.speech.emit(VoiceEvent.FinalResult("Parle moi"))
        advanceUntilIdle()
        assertEquals(VoiceState.SPEAKING, h.session.state.value)

        h.bargeIn.speakNow()
        advanceUntilIdle()
        assertFalse(h.tts.speaking, "la synthèse doit être coupée immédiatement")
        assertEquals(VoiceState.LISTENING, h.session.state.value)
        assertTrue(h.session.conversation.value)
    }

    @Test
    fun `dire stop coupe la voix sans devenir un message`() = runTest {
        val h = build()
        h.session.startConversation()
        advanceUntilIdle()
        h.speech.emit(VoiceEvent.FinalResult("stop"))
        advanceUntilIdle()
        assertTrue(h.bridge.turns.isEmpty(), "« stop » ne part jamais vers l'IA")
        assertTrue(h.tts.spoken.isEmpty())
        assertTrue(h.session.conversation.value)
        // Et l'écoute repart, sans quitter le mode appel.
        assertTrue(h.speech.started >= 2)
    }

    // --- Mise à jour de l'état ------------------------------------------------

    private fun kotlinx.coroutines.test.TestScope.advanceTimeout() {
        advanceTimeBy(2_500)
        advanceUntilIdle()
    }
}
