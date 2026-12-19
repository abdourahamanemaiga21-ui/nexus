package com.nexus.assistant.core.local

/**
 * Partie 7 — commande d'urgence par mot-clé.
 *
 * Principe : l'utilisateur choisit UN mot-clé (« au secours »), UN contact et
 * UNE action (appel ou SMS). Quand la phrase prononcée ou écrite contient le
 * mot-clé, Nexus exécute l'action **immédiatement, sans confirmation** — c'est
 * la seule action de toute l'application qui court-circuite la demande de
 * validation, et c'est volontaire : en situation d'urgence, une question de
 * plus est un échec de plus.
 *
 * Garde-fous (tous volontaires) :
 *  - le mot-clé doit être renseigné (au moins 3 caractères) ET le contact
 *    aussi : une configuration incomplète n'arme rien du tout ;
 *  - correspondance sur MOT ENTIER, sans casse ni accents : « secours ! » et
 *    « AU SECOURS » déclenchent, « secouriste » ne déclenche pas ;
 *  - la détection est une fonction pure, testée en JVM ; elle ne connaît ni
 *    Android ni le contact lui-même (la résolution du nom se fait ensuite
 *    dans le carnet d'adresses, comme tous les appels et SMS de Nexus).
 *
 * Aucun numéro n'est inventé ici : [Trigger.contact] est le texte exact
 * saisi par l'utilisateur (nom ou numéro), résolu au moment de l'exécution.
 */
object EmergencyCommand {

    /** Action d'urgence choisie dans les réglages. */
    enum class Action { CALL, SMS;

        companion object {
            /** « call » (défaut) ou « sms », insensible à la casse. */
            fun of(raw: String): Action =
                if (raw.trim().equals("sms", ignoreCase = true)) SMS else CALL
        }
    }

    /** Mot-clé reconnu : de quoi exécuter sans rien demander de plus. */
    data class Trigger(
        val contact: String,
        val action: Action,
        /** Corps du message quand [action] vaut [Action.SMS] ; null pour un appel. */
        val message: String?,
    )

    /** Seuil minimal : en dessous, un mot-clé serait trop ambigu pour armer. */
    const val MIN_KEYWORD_LENGTH = 3

    /**
     * Cherche le mot-clé d'urgence dans [text]. Retourne null quand la
     * fonction n'est pas configurée (mot-clé ou contact absent) ou quand la
     * phrase ne contient pas le mot-clé exact.
     */
    fun detect(text: String, settings: NexusSettings, french: Boolean = settings.locale == Locale.FR): Trigger? {
        val keyword = settings.emergencyKeyword.trim()
        val contact = settings.emergencyContact.trim()
        if (keyword.length < MIN_KEYWORD_LENGTH || contact.isEmpty()) return null
        if (!containsKeyword(text, keyword)) return null
        val action = Action.of(settings.emergencyAction)
        return Trigger(
            contact = contact,
            action = action,
            message = if (action == Action.SMS) {
                if (french) "Urgence : j'ai besoin d'aide." else "Emergency: I need help."
            } else {
                null
            },
        )
    }

    /** true si [keyword] apparaît comme mot (ou groupe de mots) entier dans [text]. */
    fun containsKeyword(text: String, keyword: String): Boolean {
        val haystack = normalize(text)
        val needle = normalize(keyword)
        if (haystack.isEmpty() || needle.isEmpty()) return false
        // Bornes de mot : « au secours » ne doit pas déclencher sur
        // « au secouriste ». Les espaces internes du mot-clé sont respectés.
        val pattern = Regex("(?:^|[^a-z0-9])" + Regex.escape(needle) + "(?:[^a-z0-9]|$)")
        return pattern.containsMatchIn(haystack)
    }

    /** Minuscules, sans accents ni ponctuation : comparaison de mots-clés FR/EN. */
    fun normalize(text: String): String =
        java.text.Normalizer.normalize(text.lowercase().trim(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[’'`]"), " ")
            .replace(Regex("[^a-z0-9 ]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
