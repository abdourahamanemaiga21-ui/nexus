package com.nexus.assistant.voice

/**
 * Détection d'activité vocale (VAD) minimale et déterministe : à partir d'un
 * flux de niveaux micro normalisés (0..1), décide quand l'utilisateur a
 * *commencé* à parler. Utilisée pour interrompre la synthèse vocale (barge-in).
 *
 * Deux garde-fous évitent les déclenchements parasites :
 *  - [minSpeechMillis] : il faut un son soutenu, pas un claquement ;
 *  - [hangoverMillis]  : une fois la parole détectée, on ne redescend pas
 *    pendant une courte pause (l'utilisateur respire).
 *
 * La logique est pure (aucun Android) : les tests la pilotent frame par frame.
 */
class VoiceActivityDetector(
    /** Niveau minimal (0..1) pour considérer un frame comme « voix ». */
    private val threshold: Float = 0.16f,
    /** Durée minimale au-dessus du seuil avant de conclure « il parle ». */
    private val minSpeechMillis: Long = 260L,
    /** Silence toléré avant de considérer que la parole est finie. */
    private val hangoverMillis: Long = 600L,
) {

    private var aboveSince: Long = -1L
    private var speaking: Boolean = false
    private var lastLoudAt: Long = -1L

    /** true tant que le détecteur considère qu'une voix est présente. */
    val isSpeaking: Boolean get() = speaking

    /**
     * Ajoute un niveau mesuré à l'instant [nowMillis].
     * Retourne true **au premier frame** où la parole est confirmée : c'est le
     * signal d'interruption, émis une seule fois par prise de parole.
     */
    fun update(level: Float, nowMillis: Long): Boolean {
        val loud = level.coerceIn(0f, 1f) >= threshold
        if (!loud) {
            if (speaking) {
                // Silence franc et prolongé : la prise de parole est terminée.
                if (lastLoudAt >= 0L && nowMillis - lastLoudAt > hangoverMillis) {
                    speaking = false
                    aboveSince = -1L
                }
            } else {
                // Hors parole, l'accumulation repart de zéro à chaque silence.
                aboveSince = -1L
            }
            return false
        }

        lastLoudAt = nowMillis
        if (aboveSince < 0L) aboveSince = nowMillis
        if (!speaking && nowMillis - aboveSince >= minSpeechMillis) {
            speaking = true
            return true
        }
        return false
    }

    /** Remet le détecteur à zéro (nouvelle écoute, nouvelle lecture vocale). */
    fun reset() {
        aboveSince = -1L
        speaking = false
        lastLoudAt = -1L
    }
}
