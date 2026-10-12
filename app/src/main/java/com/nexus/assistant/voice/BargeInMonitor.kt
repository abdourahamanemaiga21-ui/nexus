package com.nexus.assistant.voice

/**
 * Surveillance du micro pendant que Nexus parle, pour l'interrompre dès que
 * l'utilisateur reprend la parole (comportement d'appel téléphonique).
 *
 * Contrat important : [onSpeech] est appelé **une seule fois** par écoute et
 * l'implémentation doit alors **libérer le micro immédiatement** — sinon le
 * moteur de reconnaissance ne pourrait pas démarrer (un seul propriétaire du
 * micro à la fois sur Android). L'appel arrive sur le thread principal.
 */
interface BargeInMonitor {
    /** true si l'appareil peut surveiller le micro (sinon pas d'interruption vocale). */
    val isAvailable: Boolean

    /** Démarre la surveillance ; [onSpeech] signale que l'utilisateur parle. */
    fun start(onSpeech: () -> Unit)

    /** Arrête la surveillance et libère le micro (idempotent). */
    fun stop()

    /** Libère définitivement les ressources. */
    fun dispose()
}

/** Implémentation inerte : utilisée quand la surveillance n'est pas possible. */
object NoBargeInMonitor : BargeInMonitor {
    override val isAvailable: Boolean = false
    override fun start(onSpeech: () -> Unit) = Unit
    override fun stop() = Unit
    override fun dispose() = Unit
}
