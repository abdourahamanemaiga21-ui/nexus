package com.nexus.assistant.voice

import java.text.Normalizer

/**
 * Règles du **mode appel continu** (« vrai appel ») : le micro reste ouvert
 * tant que l'utilisateur ne l'arrête pas, la conversation ne se coupe jamais
 * sur un silence, et les mots d'arrêt coupent la voix immédiatement.
 *
 * Toute la logique est pure (aucun Android) : les tests la pilotent sans
 * microphone ni haut-parleur. Elle est partagée par [VoiceSession] et le
 * service premier plan [VoiceCallService], pour que la règle « seul
 * l'utilisateur arrête » ne dépende d'aucune copie divergente.
 */
class CallModePolicy(
    /** Délai minimal avant de réécouter après une réponse (jamais 0). */
    val restartDelayMillis: Long = 120L,
    /** Plafond du délai après des échecs répétés du moteur STT. */
    val maxRestartDelayMillis: Long = 2_000L,
) {

    /**
     * Ralentissement progressif des redémarrages après un échec du moteur
     * (occupé, audio indisponible, réseau). Un succès remet le délai nominal :
     * le mode appel ne doit jamais marteler le moteur ni s'arrêter tout seul.
     */
    fun retryDelay(consecutiveFailures: Int): Long {
        if (consecutiveFailures <= 0) return restartDelayMillis
        val factor = 1L shl consecutiveFailures.coerceIn(0, 4)
        return (restartDelayMillis * factor).coerceAtMost(maxRestartDelayMillis)
    }

    /**
     * Un échec qui interdit physiquement de continuer (permission refusée) est
     * le seul qui arrête la conversation : sans micro, réécouter n'a aucun sens.
     * Tous les autres (moteur occupé, réseau, silence) sont récupérables.
     */
    fun isFatal(errorMessage: String): Boolean {
        val normalized = normalize(errorMessage)
        return normalized.contains("microphone n'est pas autorise") ||
            normalized.contains("microphone n est pas autorise") ||
            normalized.contains("permission") && normalized.contains("micro")
    }

    /**
     * true si [text] est une demande d'arrêt de la voix (« stop », « arrête »,
     * « tais-toi »…). Ces mots ne partent jamais vers l'IA : ils coupent le TTS
     * et rendent la parole à l'utilisateur.
     */
    fun isStopCommand(text: String): Boolean {
        val cleaned = normalize(text)
            .replace(Regex("[!.?,;:]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isEmpty()) return false
        if (cleaned in STOP_PHRASES) return true
        // « stop nexus », « arrête-toi maintenant » : le premier mot décide,
        // mais seulement s'il n'est suivi que d'un mot d'accompagnement — sinon
        // « stop le minuteur » ou « arrête la musique » sont de vraies demandes.
        val words = cleaned.split(' ').filter { it.isNotEmpty() }
        if (words.size > STOP_MAX_WORDS) return false
        if (words.firstOrNull() !in STOP_WORDS) return false
        return words.drop(1).all { it in FOLLOWERS }
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase().trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace('\'', ' ')
            .replace('’', ' ')
            // « arrête-toi », « tais-toi » : le trait d'union sépare deux mots.
            .replace('-', ' ')

    private companion object {
        /** Nombre maximal de mots pour qu'une phrase reste un ordre d'arrêt. */
        const val STOP_MAX_WORDS = 3

        /** Mots d'arrêt isolés ou en tête de phrase courte. */
        val STOP_WORDS = setOf(
            "stop", "stoppe", "arrete", "arretes", "silence", "chut", "coupe", "tais",
        )

        /**
         * Mots autorisés APRÈS le mot d'arrêt : « stop nexus », « arrête toi »,
         * « stop maintenant ». Tout autre mot transforme la phrase en vraie
         * demande (« stop le minuteur », « coupe la sonnerie »).
         */
        val FOLLOWERS = setOf(
            "nexus", "toi", "vous", "maintenant", "tout", "de", "suite", "please", "la", "le",
        )

        /** Formes complètes acceptées telles quelles. */
        val STOP_PHRASES = setOf(
            "stop", "stop nexus", "arrete", "arrete toi", "arretez", "arretez vous",
            "tais toi", "tais toi nexus", "silence", "silence nexus", "chut",
            "coupe la voix", "coupe le son de ta voix", "shut up", "quiet",
            "stop talking", "stop listening",
        )
    }
}
