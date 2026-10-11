package com.nexus.assistant.ui.vocal

import com.nexus.assistant.android.ConnectionStatus

/**
 * Niveau affiché par la pastille de connexion de l'écran vocal.
 * Trois états seulement, comme demandé : rouge / orange / vert.
 */
enum class ConnectionLevel { OFFLINE, RECONNECTING, READY }

/**
 * Fusionne l'état réseau réel et la disponibilité du fournisseur IA :
 *  - réseau absent               → [ConnectionLevel.OFFLINE] (rouge) ;
 *  - réseau en cours de montée   → [ConnectionLevel.RECONNECTING] (orange) ;
 *  - réseau validé mais IA sans clé configurée → [ConnectionLevel.RECONNECTING]
 *    (orange : « tout » n'est pas connecté) ;
 *  - réseau validé + IA prête    → [ConnectionLevel.READY] (vert).
 *
 * Fonction pure, testée en JVM (aucune dépendance Android/Compose).
 */
fun connectionLevel(network: ConnectionStatus, aiConfigured: Boolean): ConnectionLevel = when {
    network == ConnectionStatus.OFFLINE -> ConnectionLevel.OFFLINE
    network == ConnectionStatus.CONNECTING -> ConnectionLevel.RECONNECTING
    !aiConfigured -> ConnectionLevel.RECONNECTING
    else -> ConnectionLevel.READY
}

/** Libellé court de la pastille, localisé FR/EN. */
fun connectionLabel(level: ConnectionLevel, french: Boolean): String = when (level) {
    ConnectionLevel.OFFLINE -> if (french) "Hors ligne" else "Offline"
    ConnectionLevel.RECONNECTING -> if (french) "Reconnexion" else "Reconnecting"
    ConnectionLevel.READY -> if (french) "Connecté" else "Connected"
}
