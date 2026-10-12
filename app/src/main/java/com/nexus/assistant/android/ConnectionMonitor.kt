package com.nexus.assistant.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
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
 *
 * Anti-scintillement : les passages à un état dégradé (reconnexion/hors ligne)
 * sont différés de [SETTLE_MILLIS] et annulés si le réseau revient entre-temps.
 * Un changement de cellule ou un handover Wi-Fi↔4G ne fait donc plus clignoter
 * la pastille de l'écran vocal ; seul un vrai retour à l'état nominal publie
 * immédiatement.
 */
class ConnectionMonitor(context: Context) : NetworkStatusSource {

    private val manager = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _status = MutableStateFlow(evaluate())
    override val status: StateFlow<ConnectionStatus> = _status.asStateFlow()

    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    /** Publie un état ; [delayMillis] > 0 = annulable si mieux entre-temps. */
    private fun publish(status: ConnectionStatus, delayMillis: Long = 0L) {
        pending?.let { handler.removeCallbacks(it) }
        pending = null
        if (delayMillis <= 0L) {
            _status.value = status
            return
        }
        val runnable = Runnable {
            pending = null
            _status.value = status
        }
        pending = runnable
        handler.postDelayed(runnable, delayMillis)
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            // Retour d'un lien : vert dès validation, mais on n'annonce le
            // "en cours" que si l'on était vraiment hors ligne.
            if (_status.value == ConnectionStatus.OFFLINE) {
                publish(ConnectionStatus.CONNECTING)
            } else {
                publish(ConnectionStatus.CONNECTING, SETTLE_MILLIS)
            }
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                publish(ConnectionStatus.ONLINE)
            } else {
                publish(ConnectionStatus.CONNECTING, SETTLE_MILLIS)
            }
        }

        override fun onLost(network: Network) {
            // Un lien peut disparaître pendant un basculement : on laisse
            // [SETTLE_MILLIS] au système pour confirmer avant de l'annoncer.
            val evaluated = evaluate()
            publish(evaluated, if (evaluated == ConnectionStatus.ONLINE) 0L else SETTLE_MILLIS)
        }

        override fun onUnavailable() {
            publish(ConnectionStatus.OFFLINE, SETTLE_MILLIS)
        }
    }

    init {
        runCatching { manager.registerDefaultNetworkCallback(callback) }
    }

    override fun refresh() {
        publish(evaluate())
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

    private companion object {
        /** Délai de confirmation avant d'annoncer un état dégradé. */
        const val SETTLE_MILLIS = 1_500L
    }
}
