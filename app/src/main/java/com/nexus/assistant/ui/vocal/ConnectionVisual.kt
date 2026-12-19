package com.nexus.assistant.ui.vocal

import com.nexus.assistant.ai.AIError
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
 * Cause RÉELLE du dernier échec IA, indépendante de l'état du câble réseau.
 * C'est ce qui manquait pour ne plus confondre « le fournisseur IA a refusé »
 * avec « Internet est coupé ».
 *
 *  - [NONE]        : pas de problème connu ;
 *  - [NO_KEY]      : aucune clé enregistrée pour ce moteur ;
 *  - [INVALID_KEY] : clé refusée (401/403) ;
 *  - [QUOTA]       : limite d'utilisation atteinte (429) ;
 *  - [MODEL]       : modèle inconnu / retiré par le service (404) ;
 *  - [NETWORK]     : le service n'a pas été joignable (DNS, TLS, connexion) ;
 *  - [SERVER]      : le service a répondu par une erreur (5xx/4xx) ;
 *  - [TIMEOUT]     : aucune réponse dans le délai imparti ;
 *  - [EMPTY]       : réponse 2xx sans contenu exploitable ;
 *  - [OTHER]       : échec inattendu.
 */
enum class AiIssue { NONE, NO_KEY, INVALID_KEY, QUOTA, MODEL, NETWORK, SERVER, TIMEOUT, EMPTY, OTHER }

/**
 * Traduit une erreur IA typée en cause affichable. Fonction pure : c'est le
 * seul endroit qui décide comment une panne IA est présentée à l'utilisateur.
 */
fun aiIssueOf(error: AIError?): AiIssue = when (error) {
    null -> AiIssue.NONE
    AIError.MISSING_KEY -> AiIssue.NO_KEY
    AIError.AUTH -> AiIssue.INVALID_KEY
    AIError.QUOTA -> AiIssue.QUOTA
    AIError.MODEL_UNAVAILABLE, AIError.VISION_UNSUPPORTED -> AiIssue.MODEL
    AIError.NO_NETWORK -> AiIssue.NETWORK
    // Service injoignable alors que le téléphone est en ligne : c'est bien un
    // problème de joignabilité, jamais une coupure d'Internet.
    AIError.CONNECTION_FAILED -> AiIssue.NETWORK
    AIError.TIMEOUT -> AiIssue.TIMEOUT
    AIError.HTTP -> AiIssue.SERVER
    AIError.EMPTY_RESPONSE, AIError.INVALID_RESPONSE -> AiIssue.EMPTY
    AIError.UNKNOWN -> AiIssue.OTHER
}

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
 * Libellé court de la pastille, localisé FR/EN.
 *
 * Honnêteté (correction d'un faux état) : seul un réseau réellement absent est
 * annoncé « Hors ligne ». Quand la connexion fonctionne mais que l'IA échoue,
 * la pastille dit exactement POURQUOI — clé absente, clé invalide, quota
 * dépassé, modèle retiré, service en erreur, délai dépassé — au lieu de
 * laisser croire à une coupure Internet.
 *
 * [network] est donc un paramètre OBLIGATOIRE : c'est lui, et lui seul, qui
 * autorise le mot « hors ligne ».
 *
 * Fonction pure, testée en JVM.
 */
fun connectionLabel(
    network: ConnectionStatus,
    level: ConnectionLevel,
    french: Boolean,
    aiHealth: AiHealth = AiHealth.UNKNOWN,
    issue: AiIssue = AiIssue.NONE,
): String = when {
    // 1. Le réseau est vraiment coupé : là seulement, « hors ligne » est vrai.
    network == ConnectionStatus.OFFLINE -> if (french) "Hors ligne" else "Offline"
    network == ConnectionStatus.CONNECTING -> if (french) "Connexion en cours" else "Connecting"

    // 2. La connexion existe : le libellé reste COURT (une pastille, pas un
    //    paragraphe) et ne réclame rien au repos. Sans clé, Nexus n'est pas
    //    « en panne » : il travaille en local, et le libellé le dit
    //    simplement — aucune relance de « clé » à chaque écran.
    issue == AiIssue.NO_KEY -> if (french) "Mode local" else "Local mode"
    issue == AiIssue.INVALID_KEY -> if (french) "Clé invalide" else "Invalid key"
    issue == AiIssue.QUOTA -> if (french) "Quota atteint" else "Quota reached"
    issue == AiIssue.MODEL ->
        if (french) "Modèle indisponible" else "Model unavailable"

    // 3. Panne du service IA (réseau du fournisseur, 5xx, délai) : « IA
    //    indisponible », jamais « hors ligne ». Le niveau OFFLINE est inclus
    //    ici car réseau déjà validé plus haut : il ne peut signifier que
    //    « l'IA échoue alors que la connexion, elle, fonctionne ».
    aiHealth == AiHealth.FAILING || level == ConnectionLevel.OFFLINE ->
        if (french) "IA indisponible" else "AI unavailable"

    level == ConnectionLevel.RECONNECTING && aiHealth == AiHealth.DEGRADED ->
        if (french) "IA instable" else "AI unstable"
    level == ConnectionLevel.RECONNECTING -> if (french) "Reconnexion" else "Reconnecting"
    else -> if (french) "Connecté" else "Connected"
}
