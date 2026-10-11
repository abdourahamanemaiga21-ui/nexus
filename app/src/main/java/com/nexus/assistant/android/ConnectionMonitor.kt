package com.nexus.assistant.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Observe le réseau par défaut du système et publie un [ConnectionStatus]
 * honnête pour la pastille de l'écran vocal.
 *
 * - `onAvailable`            → CONNECTING (le lien monte, pas encore validé) ;
 * - `onCapabilitiesChanged`  → ONLINE dès que NET_CAPABILITY_VALIDATED ;
 * - `onLost` / `onUnavailable` → ré-évaluation (OFFLINE la plupart du temps).
 *
 * Nécessite `android.permission.ACCESS_NETWORK_STATE` (ajoutée au manifeste).
 */
class ConnectionMonitor(context: Context) : NetworkStatusSource {

    private val manager = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _status = MutableStateFlow(evaluate())
    override val status: StateFlow<ConnectionStatus> = _status.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _status.value = ConnectionStatus.CONNECTING
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            _status.value = if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                ConnectionStatus.ONLINE
            } else {
                ConnectionStatus.CONNECTING
            }
        }

        override fun onLost(network: Network) {
            _status.value = evaluate()
        }

        override fun onUnavailable() {
            _status.value = ConnectionStatus.OFFLINE
        }
    }

    init {
        runCatching { manager.registerDefaultNetworkCallback(callback) }
    }

    override fun refresh() {
        _status.value = evaluate()
    }

    /** Évaluation ponctuelle (au démarrage et sur demande de rafraîchissement). */
    private fun evaluate(): ConnectionStatus {
        val network = manager.activeNetwork ?: return ConnectionStatus.OFFLINE
        val caps = manager.getNetworkCapabilities(network) ?: return ConnectionStatus.CONNECTING
        return if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
            ConnectionStatus.ONLINE
        } else {
            ConnectionStatus.CONNECTING
        }
    }
}
