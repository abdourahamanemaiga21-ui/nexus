package com.nexus.assistant.voice

/**
 * Fin de tour détectée localement — le « silence intelligent ».
 *
 * Brancher un micro n'est pas suffisant : il faut savoir quand l'utilisateur a
 * **fini** de parler, sinon l'écoute reste ouverte et l'orbe tourne dans le
 * vide. À partir du flux de niveaux micro normalisés (0..1) — les mêmes que
 * ceux qui animent l'orbe — ce détecteur rend la main :
 *
 *  - dès que la parole a été confirmée (un son soutenu, pas un claquement)
 *    puis que le silence dure [silenceMillis] (l'utilisateur a fini) ;
 *  - ou, si personne n'a rien dit, au bout de [maxTurnMillis] : une écoute
 *    silencieuse ne reste jamais ouverte indéfiniment.
 *
 * `update` ne renvoie true qu'**une seule fois** par tour : le signal de fin
 * ne peut pas être rejoué. [hasSpoken] dit si quelque chose a réellement été
 * dit — Nexus ne répond pas au silence, mais il ne jette pas non plus un texte
 * partiel déjà entendu.
 *
 * Logique pure (aucun Android) : les tests la pilotent frame par frame.
 */
class SpeechEndDetector(
    /** Niveau minimal (0..1) pour considérer un frame comme « voix ». */
    private val threshold: Float = 0.16f,
    /** Durée minimale au-dessus du seuil avant de considérer qu'il a parlé. */
    private val minSpeechMillis: Long = 220L,
    /** Silence toléré après la parole avant de conclure que le tour est fini. */
    private val silenceMillis: Long = 1_500L,
    /** Durée maximale d'un tour sans aucune parole (jamais d'écoute infinie). */
    private val maxTurnMillis: Long = 12_000L,
) {

    private var startedAt: Long = -1L
    private var speechSince: Long = -1L
    private var lastLoudAt: Long = -1L
    private var spoke: Boolean = false
    private var finished: Boolean = false

    /** true si l'utilisateur a réellement parlé pendant ce tour. */
    val hasSpoken: Boolean get() = spoke

    /** true dès que la fin du tour a été annoncée (une seule fois). */
    val isFinished: Boolean get() = finished

    /** Commence un nouveau tour à l'instant [nowMillis]. */
    fun start(nowMillis: Long) {
        startedAt = nowMillis
        speechSince = -1L
        lastLoudAt = -1L
        spoke = false
        finished = false
    }

    /** Remet le détecteur au repos (aucun tour en cours). */
    fun reset() {
        startedAt = -1L
        speechSince = -1L
        lastLoudAt = -1L
        spoke = false
        finished = false
    }

    /**
     * Ajoute un niveau mesuré à [nowMillis] et retourne true **au frame exact**
     * où le tour est terminé. Sans tour en cours ([start] non appelé), false.
     */
    fun update(level: Float, nowMillis: Long): Boolean {
        if (startedAt < 0L || finished) return false
        val loud = level.coerceIn(0f, 1f) >= threshold

        if (loud) {
            lastLoudAt = nowMillis
            if (speechSince < 0L) speechSince = nowMillis
            if (!spoke && nowMillis - speechSince >= minSpeechMillis) spoke = true
            return false
        }

        if (!spoke) {
            // Rien d'entendu pour l'instant : l'accumulation repart de zéro et
            // un tour silencieux finit par expirer.
            speechSince = -1L
            if (nowMillis - startedAt >= maxTurnMillis) {
                finished = true
                return true
            }
            return false
        }

        // Parole confirmée puis silence prolongé : le tour est terminé.
        if (lastLoudAt >= 0L && nowMillis - lastLoudAt >= silenceMillis) {
            finished = true
            return true
        }
        return false
    }

    companion object {
        /**
         * Silence toléré en mode « appel continu ». Volontairement AU-DESSUS des
         * 2 s de silence complet configurés dans le moteur de reconnaissance
         * (AndroidSpeechEngine) : sur un appareil qui fonctionne, c'est le moteur
         * qui conclut — le détecteur ne fait que rattraper un moteur muet. Le
         * seuil ne peut donc jamais couper une phrase en deux.
         */
        const val CALL_SILENCE_MILLIS = 2_600L

        /**
         * Silence toléré en mode « silence intelligent » : encore plus large,
         * pour laisser finir une phrase. Même rôle de filet de sécurité.
         */
        const val SMART_SILENCE_MILLIS = 3_200L

        /** Détecteur du mode demandé. */
        fun forMode(mode: com.nexus.assistant.core.local.VoiceSessionMode): SpeechEndDetector =
            when (mode) {
                com.nexus.assistant.core.local.VoiceSessionMode.SMART_SILENCE ->
                    SpeechEndDetector(silenceMillis = SMART_SILENCE_MILLIS)
                com.nexus.assistant.core.local.VoiceSessionMode.CONTINUOUS_CALL ->
                    SpeechEndDetector(silenceMillis = CALL_SILENCE_MILLIS)
            }
    }
}
