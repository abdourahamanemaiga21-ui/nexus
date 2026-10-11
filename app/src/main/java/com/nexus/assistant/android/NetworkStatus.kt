package com.nexus.assistant.android

import kotlinx.coroutines.flow.StateFlow

/**
 * État réseau observé par l'écran vocal. Volontairement grossier :
 *  - [OFFLINE]     : aucune connexion active ;
 *  - [CONNECTING]  : une connexion existe mais n'est pas encore validée
 *                    (reconnexion, portail captif, réseau en cours) ;
 *  - [ONLINE]      : réseau validé par le système.
 *
 * Pur Kotlin (aucun import Android) : l'écran vocal et les tests JVM
 * peuvent s'y référer sans dépendre de ConnectivityManager.
 */
enum class ConnectionStatus { OFFLINE, CONNECTING, ONLINE }

/**
 * Source d'état réseau injectable. L'implémentation Android est
 * [ConnectionMonitor] ; en tests on fournit une source factice.
 */
interface NetworkStatusSource {
    val status: StateFlow<ConnectionStatus>

    /** Force une ré-évaluation immédiate (icône « rafraîchir » de l'écran). */
    fun refresh()
}
