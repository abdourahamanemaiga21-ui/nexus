package com.nexus.assistant.voice

/**
 * Machine à états vocale de Nexus, alignée sur [com.nexus.assistant.core.NexusState] sans la modifier.
 *
 * Flux normal : IDLE → LISTENING → THINKING (via ChatViewModel) → SPEAKING → IDLE.
 * Erreurs : LISTENING/THINKING → ERROR → IDLE (jamais d'état bloqué définitivement).
 */
enum class VoiceState { IDLE, LISTENING, THINKING, SPEAKING, ERROR }

/**
 * Événements vocaux normalisés, indépendants d'Android (le moteur concret
 * Android [AndroidSpeechEngine] traduit ses callbacks natifs vers ce contrat).
 *
 * La session vocale ne connaît que ces événements : les tests injectent des
 * moteurs factices qui émettent exactement ces événements, sans microphone,
 * sans haut-parleur, sans réseau.
 */
sealed interface VoiceEvent {
    /** L'écoute est réellement démarrée (après permission + service prêt). */
    data object ListeningStarted : VoiceEvent

    /** Texte partiel (affichage vivant pendant l'écoute, jamais finalisé). */
    data class PartialResult(val text: String) : VoiceEvent

    /** Texte final reconnu (équivaut à une frappe utilisateur validée). */
    data class FinalResult(val text: String) : VoiceEvent

    /**
     * Échec STT typé avec un message déjà compréhensible pour l'utilisateur.
     * [noSpeech] distingue « personne n'a parlé » (silence : en conversation
     * continue on relance une fois) d'une vraie erreur (micro, réseau...).
     */
    data class SttError(val userMessage: String, val noSpeech: Boolean = false) : VoiceEvent

    /** L'utilisateur ou le moteur a terminé l'écoute sans résultat final. */
    data object ListeningStopped : VoiceEvent

    /** Le TTS a terminé de lire la réponse (flux naturel vers IDLE). */
    data object TtsFinished : VoiceEvent

    /** Échec TTS typé avec un message compréhensible (lisible dans l'historique). */
    data class TtsError(val userMessage: String) : VoiceEvent

    /** Niveau micro normalisé 0..1 (RMS) : pilote le rendu réactif de l'orbe. */
    data class RmsLevel(val level: Float) : VoiceEvent
}
