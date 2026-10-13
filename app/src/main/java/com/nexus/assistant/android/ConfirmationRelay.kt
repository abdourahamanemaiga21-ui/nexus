package com.nexus.assistant.android

/**
 * Relais entre la notification de confirmation et la porte de confirmation de
 * l'application (même processus : l'agent qui attend la réponse tourne dans
 * Nexus).
 *
 * Si aucun agent n'attend (application tuée, agent terminé), [answer] retourne
 * false au lieu de prétendre avoir résolu une demande.
 */
object ConfirmationRelay {

    @Volatile
    private var handler: ((Boolean) -> Unit)? = null

    /** Enregistre/retire le récepteur de la réponse (fait par le ViewModel). */
    fun register(listener: ((Boolean) -> Unit)?) {
        handler = listener
    }

    /** Transmet la réponse utilisateur ; false si rien n'attendait. */
    fun answer(accepted: Boolean): Boolean {
        val current = handler ?: return false
        current(accepted)
        return true
    }
}
