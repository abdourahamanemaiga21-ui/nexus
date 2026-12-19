package com.nexus.assistant.voice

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
import kotlin.test.assertTrue

/**
 * Conversation vocale continue (phase « appel téléphonique ») :
 *  - le micro reste ouvert après chaque réponse (relance automatique) ;
 *  - si l'utilisateur parle pendant la synthèse, Nexus se tait et écoute
 *    immédiatement (interruption vocale) ;
 *  - jamais parler et écouter en même temps, jamais de boucle d'écoute infinie.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceConversationTest {

    // --- Fakes ----------------------------------------------------------------

    private class FakeSpeech(
        available: Boolean = true,
        permission: Boolean = true,
    ) : SpeechEngine {
        override val isAvailable: Boolean = available
        override val hasMicrophonePermission: Boolean = permission
        override var listener: ((VoiceEvent) -> Unit)? = null
        var started: Int = 0
        var stopped: Int = 0

        fun emit(event: VoiceEvent) = listener?.invoke(event)

        override fun startListening(languageTag: String) {
            started++
            listener?.invoke(VoiceEvent.ListeningStarted)
        }

        override fun stopListening() {
            stopped++
            listener?.invoke(VoiceEvent.ListeningStopped)
        }

        override fun cancelListening() = Unit
        override fun dispose() = Unit
    }

    private class FakeTts : TTSManager {
        override val isReady: Boolean = true
        override var onFinished: (() -> Unit)? = null
        val spoken = mutableListOf<String>()
        var speaking: Boolean = false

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

    /** Moniteur d'interruption factice : le test déclenche la voix. */
    private class FakeBargeIn(override val isAvailable: Boolean = true) : BargeInMonitor {
        var starts: Int = 0
        var stops: Int = 0
        private var onSpeech: ((VoiceGate.Features?) -> Unit)? = null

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
         * L'utilisateur se met à parler.
         * [features] simule l'empreinte vocale captée (Partie 7).
         */
        fun userSpeaks(features: VoiceGate.Features? = null) = onSpeech?.invoke(features)

        val monitoring: Boolean get() = onSpeech != null
    }

    private class FakeBridge : VoiceChatBridge {
        var reply: String? = "Reponse de Nexus"
        var error: String? = null
        val submitted = mutableListOf<String>()
        private var callback: ((Boolean) -> Unit)? = null

        override val lastAssistantText: String? get() = reply
        override val lastError: String? get() = error

        override fun submit(text: String, callback: (Boolean) -> Unit) {
            submitted += text
            this.callback = callback
        }

        /** La conversation a produit sa réponse (asynchrone dans la vraie app). */
        fun finish(success: Boolean = true) {
            val cb = callback
            callback = null
            cb?.invoke(success)
        }
    }

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Harness(
        val session: VoiceSession,
        val speech: FakeSpeech,
        val tts: FakeTts,
        val bargeIn: FakeBargeIn,
        val bridge: FakeBridge,
    )

    private fun build(
        speech: FakeSpeech = FakeSpeech(),
        tts: FakeTts = FakeTts(),
        bargeIn: FakeBargeIn = FakeBargeIn(),
    ): Harness {
        val bridge = FakeBridge()
        return Harness(VoiceSession(speech, tts, bridge, bargeIn), speech, tts, bargeIn, bridge)
    }

    // --- Interruption vocale ----------------------------------------------------

    @Test
    fun `parler pendant la reponse coupe la voix et fait ecouter`() = runTest {
        val h = build()
        h.speech.emit(VoiceEvent.FinalResult("Raconte moi une histoire"))
        h.bridge.finish()
        assertEquals(VoiceState.SPEAKING, h.session.state.value)
        assertTrue(h.tts.speaking, "Nexus parle")
        assertTrue(h.bargeIn.monitoring, "le micro doit surveiller pendant la réponse")
        val startedBefore = h.speech.started

        h.bargeIn.userSpeaks()
        advanceUntilIdle()

        assertFalse(h.tts.speaking, "la synthèse doit être coupée immédiatement")
        assertEquals(VoiceState.LISTENING, h.session.state.value)
        assertEquals(startedBefore + 1, h.speech.started, "l'écoute doit reprendre tout de suite")
    }

    @Test
    fun `jamais parler et ecouter en meme temps`() = runTest {
        val h = build()
        h.session.startListening()
        assertEquals(1, h.speech.started)

        h.speech.emit(VoiceEvent.FinalResult("Bonjour"))
        h.bridge.finish()

        // Pendant la synthèse : aucune écoute relancée, surveillance active.
        assertEquals(VoiceState.SPEAKING, h.session.state.value)
        assertEquals(1, h.speech.started, "aucune écoute ne doit démarrer pendant que Nexus parle")
        assertTrue(h.bargeIn.monitoring)

        // L'interruption libère le micro AVANT de relancer l'écoute.
        h.bargeIn.userSpeaks()
        assertFalse(h.bargeIn.monitoring, "le moniteur doit libérer le micro")
        assertEquals(VoiceState.LISTENING, h.session.state.value)
        assertEquals(2, h.speech.started)
    }

    @Test
    fun `sans surveillance disponible le bouton reste le seul recours`() = runTest {
        val h = build(bargeIn = FakeBargeIn(isAvailable = false))
        h.speech.emit(VoiceEvent.FinalResult("Bonjour"))
        h.bridge.finish()
        assertEquals(VoiceState.SPEAKING, h.session.state.value)
        assertEquals(0, h.bargeIn.starts, "aucun moniteur quand l'appareil ne sait pas surveiller")
        h.session.stopSpeaking()
        assertEquals(VoiceState.IDLE, h.session.state.value)
    }

    @Test
    fun `sans permission micro la surveillance ne demarre pas`() = runTest {
        val h = build(speech = FakeSpeech(permission = false))
        h.speech.emit(VoiceEvent.FinalResult("Bonjour"))
        h.bridge.finish()
        assertEquals(0, h.bargeIn.starts)
    }

    // --- Conversation continue ---------------------------------------------------

    @Test
    fun `la conversation continue relance l ecoute apres chaque reponse`() = runTest {
        val h = build()
        assertTrue(h.session.startConversation())
        assertTrue(h.session.conversation.value)
        assertEquals(VoiceState.LISTENING, h.session.state.value)

        h.speech.emit(VoiceEvent.FinalResult("Quelle heure est-il"))
        h.bridge.finish()
        assertEquals(VoiceState.SPEAKING, h.session.state.value)

        // Fin de lecture → relance automatique de l'écoute (comme un appel).
        h.tts.stop()
        advanceUntilIdle()
        assertEquals(VoiceState.LISTENING, h.session.state.value)
        assertEquals(2, h.speech.started)
    }

    @Test
    fun `sans conversation continue la fin de lecture revient au repos`() = runTest {
        val h = build()
        h.session.startListening()
        h.speech.emit(VoiceEvent.FinalResult("Bonjour"))
        h.bridge.finish()
        h.tts.stop()
        advanceUntilIdle()
        assertEquals(VoiceState.IDLE, h.session.state.value)
        // Aucune relance automatique : le micro ne reste pas ouvert.
        assertEquals(1, h.speech.started)
    }

    @Test
    fun `les silences ne terminent jamais la conversation continue`() = runTest {
        val h = build()
        h.session.startConversation()
        advanceUntilIdle()
        assertEquals(VoiceState.LISTENING, h.session.state.value)

        // Silence intelligent du tour : le moteur ne rend rien, l'écoute repart.
        repeat(5) {
            h.speech.emit(VoiceEvent.SttError("Aucune parole détectée.", noSpeech = true))
            advanceUntilIdle()
            assertTrue(h.session.conversation.value)
            assertEquals(VoiceState.LISTENING, h.session.state.value)
        }
        // Cinq silences = cinq relances : le mode appel ne s'éteint pas tout seul.
        assertTrue(h.speech.started >= 6)

        // Seul l'utilisateur arrête la conversation.
        h.session.stopConversation()
        assertFalse(h.session.conversation.value)
    }

    @Test
    fun `une vraie erreur termine la conversation`() = runTest {
        val h = build()
        h.session.startConversation()
        h.speech.emit(VoiceEvent.SttError("Le microphone n'est pas autorisé."))
        advanceUntilIdle()
        assertFalse(h.session.conversation.value)
        assertEquals(VoiceState.IDLE, h.session.state.value)
    }

    @Test
    fun `stop coupe la conversation et libere le micro`() = runTest {
        val h = build()
        h.session.startConversation()
        h.speech.emit(VoiceEvent.FinalResult("Bonjour"))
        h.bridge.finish()
        assertTrue(h.bargeIn.monitoring)

        h.session.cancel()
        assertFalse(h.session.conversation.value)
        assertFalse(h.bargeIn.monitoring)
        assertEquals(VoiceState.IDLE, h.session.state.value)
    }
}
