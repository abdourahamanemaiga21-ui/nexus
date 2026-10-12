package com.nexus.assistant.voice

/**
 * Une voix de synthèse proposée par le moteur de l'appareil.
 * Données purement descriptives : l'UI les affiche, le moteur Android les
 * résout par identifiant ([id]).
 */
data class TtsVoice(
    /** Identifiant stable fourni par le moteur (nom de la voix). */
    val id: String,
    /** Libellé affichable (fourni par le moteur, nettoyé). */
    val label: String,
    /** Code langue/région, ex. « fr-FR ». */
    val locale: String,
    /** Qualité annoncée par le moteur (0 = inconnue). */
    val quality: Int,
    /** true si le moteur doit télécharger la voix (réseau requis). */
    val networkRequired: Boolean,
)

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

    // --- Profil vocal (choix de la voix, débit, hauteur) ----------------------
    // Valeurs par défaut neutres : les moteurs de test n'ont rien à implémenter.

    /**
     * Voix installées sur l'appareil, français d'abord, triées par qualité.
     * Liste vide si le moteur n'expose aucun catalogue.
     */
    fun availableVoices(): List<TtsVoice> = emptyList()

    /** Sélectionne une voix par identifiant ; false si introuvable. */
    fun selectVoice(id: String): Boolean = false

    /** Débit relatif (0.5 = lent, 1.0 = normal, 1.5 = rapide). */
    fun setSpeechRate(rate: Float) = Unit

    /** Hauteur de la voix (1.0 = naturelle). */
    fun setSpeechPitch(pitch: Float) = Unit
}
