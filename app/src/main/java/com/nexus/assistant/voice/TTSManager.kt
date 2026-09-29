package com.nexus.assistant.voice

/**
 * Gestionnaire Text-to-Speech abstrait : la session vocale ne connaît jamais
 * android.speech.tts directement — les tests injectent un fake.
 */
interface TTSManager {
    /** true si le moteur TTS est prêt à parler. */
    val isReady: Boolean

    /** Lit le texte à voix haute. Retourne false si indisponible (jamais de crash). */
    fun speak(text: String): Boolean

    /** Arrête la lecture en cours (no-op si rien ne joue). */
    fun stop()

    /** true pendant une lecture. */
    fun isSpeaking(): Boolean

    /**
     * Enregistre le callback de fin de lecture (naturelle ou stop()).
     * Appelé une fois par lecture terminée, depuis n'importe quel thread.
     */
    var onFinished: (() -> Unit)?

    /** Libère les ressources Android. */
    fun release()
}
