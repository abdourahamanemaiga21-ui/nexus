package com.nexus.assistant.ai

/**
 * Requête neutralisée envoyée à un fournisseur IA : aucun détail Gemini/Groq/xAI
 * ne remonte vers NexusBrain. Le contexte est déjà filtré (jamais toutes les
 * données brutes) et la mémoire permanente (Phase L) se branchera sur [history].
 */
data class AIRequest(
    val userMessage: String,
    val history: List<Turn> = emptyList(),
    val nexusStateLabel: String = "IDLE",
    val sessionHint: String? = null,
    /**
     * Nouveau Nexus (zip) : prompt système dynamique (locale, ton, prénom,
     * mémoire). Null = prompt de base [NexusPrompts.systemPrompt].
     */
    val systemPrompt: String? = null,
    /** Vision (zip : pièce jointe) : image base64 + type MIME, optionnelle. */
    val imageBase64: String? = null,
    val imageMime: String? = null,
) {
    /** Un tour de conversation neutralisé. */
    data class Turn(val fromUser: Boolean, val text: String)
}

/** Réponse IA neutralisée prête à être consommée par NexusBrain. */
data class AIReply(
    val text: String,
    val provider: String,
    val usedFallback: Boolean = false,
)

/**
 * Erreurs IA typées et récupérables : chaque cas indique explicitement si un
 * fallback vers un autre fournisseur a du sens.
 */
enum class AIError(val isFallbackCandidate: Boolean, val userMessage: String) {
    /** Aucune clé configurée pour le fournisseur : à configurer par l'utilisateur. */
    MISSING_KEY(false, "Aucune clé IA configurée. Ajoute ta clé dans les réglages de Nexus."),

    /** Absence de connexion réseau détectée avant l'appel. */
    NO_NETWORK(true, "Pas de connexion réseau. Reconnecte-toi puis réessaie."),

    /** Délai dépassé. */
    TIMEOUT(true, "L'IA a mis trop de temps à répondre. Réessaie."),

    /** Erreur HTTP typée (4xx/5xx) sans détail de corps. */
    HTTP(true, "Le service IA a répondu par une erreur. Réessaie dans un instant."),

    /** 429 : quota ou limite de débit atteint. */
    QUOTA(true, "Limite d'utilisation de l'IA atteinte. Réessaie plus tard."),

    /** 401/403 : clé refusée par le service. */
    AUTH(false, "Clé IA refusée. Vérifie ta clé dans les réglages de Nexus."),

    /** Réponse 2xx sans contenu exploitable. */
    EMPTY_RESPONSE(true, "L'IA n'a rien renvoyé. Reformule ou réessaie."),

    /**
     * Le moteur choisi ne sait pas lire une image : un autre moteur peut
     * prendre la main (Gemini lit les photos).
     */
    VISION_UNSUPPORTED(true, "Ce moteur IA ne lit pas les images. Ajoute une clé Gemini pour l'analyse de photos."),

    /** JSON illisible ou schéma inattendu. */
    INVALID_RESPONSE(true, "Réponse IA illisible. Réessaie."),

    /** Autre échec inattendu. */
    UNKNOWN(true, "Erreur IA inconnue. Réessaie."),
}

/** Résultat scellé d'un appel IA : soit une réponse, soit une erreur typée. */
sealed interface AiResult {
    data class Success(val reply: AIReply) : AiResult
    data class Failure(val error: AIError, val provider: String) : AiResult

    companion object {
        fun success(reply: AIReply): AiResult = Success(reply)
        fun failure(error: AIError, provider: String): AiResult = Failure(error, provider)
    }
}

/** Décodeur de contexte réseau injectable (aucune dépendance Android côté tests). */
fun interface NetworkChecker {
    fun isOnline(): Boolean
}
