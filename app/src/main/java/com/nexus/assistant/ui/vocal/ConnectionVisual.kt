package com.nexus.assistant.ui.vocal

import com.nexus.assistant.android.ConnectionStatus

/**
 * Niveau affiché par la pastille de connexion de l'écran vocal.
 * Trois états seulement, comme demandé : rouge / orange / vert.
 */
enum class ConnectionLevel { OFFLINE, RECONNECTING, READY }

/**
 * Santé RÉELLE des échanges avec l'IA, telle que constatée sur les derniers
 * appels (et non l'état du câble réseau) :
 *  - [UNKNOWN]  : aucun appel IA encore effectué ;
 *  - [OK]       : le dernier appel a été servi par le fournisseur principal ;
 *  - [DEGRADED] : le dernier appel n'a abouti que via un repli (fournisseur
 *                 lent ou en échec) ;
 *  - [FAILING]  : le dernier appel a échoué (réseau coupé côté service, quota,
 *                 erreur HTTP...) : les messages sont gardés et réessayés.
 */
enum class AiHealth { UNKNOWN, OK, DEGRADED, FAILING }

/**
 * Fusionne l'état réseau réel, la disponibilité du fournisseur IA et la santé
 * constatée des derniers appels :
 *  - réseau absent                        → [ConnectionLevel.OFFLINE] (rouge) ;
 *  - réseau en cours de montée            → [ConnectionLevel.RECONNECTING] ;
 *  - réseau là mais l'IA échoue vraiment  → [ConnectionLevel.OFFLINE] (rouge) ;
 *  - réseau validé mais IA sans clé, ou dernier appel via repli
 *                                         → [ConnectionLevel.RECONNECTING] ;
 *  - réseau validé + IA prête et saine    → [ConnectionLevel.READY] (vert).
 *
 * Fonction pure, testée en JVM (aucune dépendance Android/Compose).
 */
fun connectionLevel(
    network: ConnectionStatus,
    aiConfigured: Boolean,
    aiHealth: AiHealth = AiHealth.UNKNOWN,
): ConnectionLevel = when {
    network == ConnectionStatus.OFFLINE -> ConnectionLevel.OFFLINE
    network == ConnectionStatus.CONNECTING -> ConnectionLevel.RECONNECTING
    aiHealth == AiHealth.FAILING -> ConnectionLevel.OFFLINE
    !aiConfigured -> ConnectionLevel.RECONNECTING
    aiHealth == AiHealth.DEGRADED -> ConnectionLevel.RECONNECTING
    else -> ConnectionLevel.READY
}

/**
 * Libellé court de la pastille, localisé FR/EN. Quand l'IA échoue ou n'a
 * répondu que par repli, le libellé le dit franchement (et rappelle que les
 * messages sont conservés) au lieu d'afficher un « Connecté » trompeur.
 */
fun connectionLabel(
    level: ConnectionLevel,
    french: Boolean,
    aiHealth: AiHealth = AiHealth.UNKNOWN,
): String = when {
    aiHealth == AiHealth.FAILING ->
        if (french) "IA hors ligne — messages gardés" else "AI offline — messages kept"
    level == ConnectionLevel.RECONNECTING && aiHealth == AiHealth.DEGRADED ->
        if (french) "IA instable (repli) — réessais possibles" else "AI unstable (fallback) — retries possible"
    level == ConnectionLevel.OFFLINE -> if (french) "Hors ligne" else "Offline"
    level == ConnectionLevel.RECONNECTING -> if (french) "Reconnexion" else "Reconnecting"
    else -> if (french) "Connecté" else "Connected"
}
