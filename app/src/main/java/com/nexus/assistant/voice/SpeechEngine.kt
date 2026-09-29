package com.nexus.assistant.voice

/**
 * Moteur de reconnaissance vocale abstrait, sans dépendance Android : les tests
 * injectent un fake, l'app utilise [AndroidSpeechEngine] (SpeechRecognizer).
 */
interface SpeechEngine {
    /** true si le moteur STT peut fonctionner sur cet appareil. */
    val isAvailable: Boolean

    /** true si la permission microphone est accordée (testable sans Android). */
    val hasMicrophonePermission: Boolean

    /** Callback unique vers la session (le moteur appelle depuis son thread). */
    var listener: ((VoiceEvent) -> Unit)?

    /** Démarre l'écoute (français par défaut). Émet ListeningStarted ou SttError. */
    fun startListening(languageTag: String = "fr-FR")

    /** Arrêt propre : émet [VoiceEvent.ListeningStopped] si une écoute était active. */
    fun stopListening()

    /** Annulation immédiate : mêmes garanties que stop, sans ListeningStopped. */
    fun cancelListening()

    /** Libère les ressources Android (no-op pour les fakes). */
    fun dispose()
}
