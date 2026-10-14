package com.nexus.assistant.core.agent

/**
 * Interprétation d'une réponse courte (« oui », « non », « vas-y ») à une
 * demande de confirmation en attente.
 *
 * Sert au chemin vocal : au lieu de demander à l'utilisateur de toucher
 * l'écran ou la notification, Nexus accepte une réponse parlée. La règle est
 * stricte — une phrase qui n'est pas clairement un oui/non renvoie null :
 * aucune action sensible n'est lancée sur une réponse ambiguë.
 *
 * 100 % pur Kotlin : testable en JVM.
 */
object ConfirmationAnswer {

    /**
     * true = accord, false = refus, null = ce n'est pas une réponse à une
     * confirmation (le texte doit donc être traité comme un message normal).
     */
    fun parse(text: String): Boolean? {
        val cleaned = normalize(text)
        if (cleaned.isEmpty()) return null

        // Un refus prime : « non, n'appelle pas » ne doit jamais devenir un
        // oui, même au milieu d'une phrase longue.
        if (NO_STRONG.any { cleaned == it } || NO_PREFIX.any { cleaned.startsWith(it) }) return false

        // Au-delà de quatre mots, c'est un message, pas une réponse à une
        // confirmation : aucun accord n'y est lu (une phrase qui commence par
        // « oui je crois que … » ne doit lancer aucune action sensible).
        val words = cleaned.split(' ').filter { it.isNotEmpty() }
        if (words.size > 4) {
            // Seul un refus reste lisible dans une phrase longue : refuser est
            // toujours sûr, accepter au jugé ne l'est jamais.
            if (NO_WORDS.any { words.contains(it) }) return false
            return null
        }

        if (YES_STRONG.any { cleaned == it } || YES_PREFIX.any { cleaned.startsWith(it) }) return true
        if (NO_WORDS.any { words.contains(it) }) return false
        if (YES_WORDS.any { words.contains(it) }) return true

        return null
    }

    private fun normalize(text: String): String = text
        .lowercase()
        .replace(Regex("""[.,!?;:"'«»]"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()

    /** Réponses négatives : un mot suffit, même seul. */
    private val NO_STRONG = setOf(
        "non", "no", "nope", "annule", "annuler", "cancel", "stop", "laisse", "laisse tomber",
        "oublie", "abandonne", "jamais", "pas maintenant", "ne fais pas ça", "ne le fais pas",
    )

    /** Négation en tête de phrase : « non merci », « annule l'appel ». */
    private val NO_PREFIX = setOf("non ", "no ", "annule ", "cancel ", "stop ", "laisse ", "oublie ", "abandonne ")

    /** Accords explicites : un mot suffit, même seul. */
    private val YES_STRONG = setOf(
        "oui", "ouais", "yes", "yeah", "yep", "ok", "d'accord", "daccord", "d accord", "dacc",
        "vas-y", "vas y", "confirme", "confirmer", "confirm", "sûr", "sur", "sure", "go",
        "je confirme", "c'est bon", "cest bon", "ça marche", "ca marche", "fais-le", "fais le",
    )

    private val YES_PREFIX = setOf("oui ", "ouais ", "yes ", "ok ", "d'accord ", "d'accord,", "vas-y ", "confirme ", "go ", "sûr ", "bien sûr", "je confirme")

    /** Mots-clés tolérés au milieu d'une phrase courte. */
    private val NO_WORDS = setOf("non", "no", "annule", "annuler", "cancel", "stop")

    private val YES_WORDS = setOf("oui", "ouais", "yes", "ok", "confirme", "d'accord", "go")
}
