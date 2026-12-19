package com.nexus.assistant.ui.vocal

/**
 * État réel de Nexus au moment où l'écran de diagnostic est affiché.
 *
 * Aucune valeur n'est simulée : les permissions viennent d'Android, le moteur
 * de la dernière réponse réellement reçue, et le journal du fichier écrit par
 * [com.nexus.assistant.CrashLog]. Le formatage est du Kotlin pur, testable en
 * JVM, pour que l'écran et les tests racontent la même chose.
 */
data class DiagnosticInfo(
    /** Intention comprise pour la dernière phrase (null = aucune depuis le démarrage). */
    val lastIntent: String?,
    /** Moteur qui a réellement répondu en dernier (null = aucun appel réussi). */
    val aiEngine: String?,
    val configuredEngines: Int,
    val totalEngines: Int,
    val contacts: Boolean,
    val calendar: Boolean,
    val sms: Boolean,
    val notifications: Boolean,
    val accessibility: Boolean,
    /** Contenu du journal de crash, ou null s'il n'y en a pas. */
    val crashLog: String?,
) {

    /** Lignes « libellé → valeur » affichées dans Paramètres → À propos. */
    fun lines(french: Boolean): List<Pair<String, String>> {
        fun status(ok: Boolean): String = when {
            ok && french -> "Accordée"
            ok -> "Granted"
            french -> "Non accordée"
            else -> "Not granted"
        }

        return listOf(
            (if (french) "Dernière intention" else "Last intent") to
                (lastIntent ?: if (french) "aucune depuis le démarrage" else "none since launch"),
            (if (french) "Moteur IA utilisé" else "AI engine used") to
                (aiEngine ?: if (french) "aucun appel réussi" else "no successful call"),
            (if (french) "Moteurs configurés" else "Configured engines") to
                "$configuredEngines/$totalEngines",
            (if (french) "Contacts" else "Contacts") to status(contacts),
            (if (french) "Agenda" else "Calendar") to status(calendar),
            (if (french) "SMS" else "SMS") to status(sms),
            (if (french) "Notifications" else "Notifications") to status(notifications),
            (if (french) "Accessibilité" else "Accessibility") to
                if (accessibility) {
                    if (french) "Actif" else "Active"
                } else {
                    if (french) "Inactif" else "Inactive"
                },
            (if (french) "Journal" else "Log") to when {
                crashLog == null -> if (french) "aucun incident enregistré" else "no incident recorded"
                french -> "disponible (${crashLog.lineSequence().count()} lignes)"
                else -> "available (${crashLog.lineSequence().count()} lines)"
            },
        )
    }

    /** Texte partagé (mail, note, messagerie) : lisible et sans secret. */
    fun shareText(french: Boolean): String = buildString {
        appendLine(if (french) "Nexus — diagnostic" else "Nexus — diagnostics")
        lines(french).forEach { (label, value) -> appendLine("$label : $value") }
        crashLog?.let { log ->
            appendLine()
            appendLine(if (french) "--- Journal ---" else "--- Log ---")
            append(log.take(MAX_LOG_CHARS))
        }
    }

    companion object {
        /** Le partage reste lisible : au-delà, le journal est tronqué. */
        const val MAX_LOG_CHARS = 8_000
    }
}
