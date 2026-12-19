package com.nexus.assistant.voice

/**
 * Surveillance du micro pendant que Nexus parle, pour l'interrompre dès que
 * l'utilisateur reprend la parole (comportement d'appel téléphonique).
 *
 * Contrat important : [onSpeech] est appelé **une seule fois** par écoute et
 * l'implémentation doit alors **libérer le micro immédiatement** — sinon le
 * moteur de reconnaissance ne pourrait pas démarrer (un seul propriétaire du
 * micro à la fois sur Android). L'appel arrive sur le thread principal.
 *
 * Depuis la Partie 7, l'audio de l'interruption est aussi analysé :
 * [onSpeech] reçoit l'empreinte vocale de la personne qui vient de parler
 * ([VoiceGate.Features]), ou null quand elle n'est pas exploitable. C'est la
 * matière du filtrage par la voix de l'utilisateur.
 */
interface BargeInMonitor {
    /** true si l'appareil peut surveiller le micro (sinon pas d'interruption vocale). */
    val isAvailable: Boolean

    /**
     * Indique que la synthèse vocale est en cours de lecture : le seuil de
     * détection s'élève pour ne pas confondre la voix de Nexus (diffusée par
     * le haut-parleur et captée par le micro) avec la voix de l'utilisateur.
     * Valeurs par défaut : les implémentations de test n'ont rien à faire.
     */
    fun setPlaybackActive(active: Boolean) = Unit

    /** Démarre la surveillance ; [onSpeech] signale que l'utilisateur parle. */
    fun start(onSpeech: (VoiceGate.Features?) -> Unit)

    /** Arrête la surveillance et libère le micro (idempotent). */
    fun stop()

    /** Libère définitivement les ressources. */
    fun dispose()
}

/** Implémentation inerte : utilisée quand la surveillance n'est pas possible. */
object NoBargeInMonitor : BargeInMonitor {
    override val isAvailable: Boolean = false
    override fun setPlaybackActive(active: Boolean) = Unit
    override fun start(onSpeech: (VoiceGate.Features?) -> Unit) = Unit
    override fun stop() = Unit
    override fun dispose() = Unit
}
