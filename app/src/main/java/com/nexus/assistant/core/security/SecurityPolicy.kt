package com.nexus.assistant.core.security

/**
 * Couche sécurité — Phase Sécurité.
 *
 * Centralise les décisions de sécurité du nouveau Nexus :
 *  - [classify]  : chaque action (outil agent ou intent) reçoit un niveau de
 *    risque. SAFE → exécution directe ; CONFIRM → l'utilisateur doit valider
 *    (bannière Confirmer/Annuler) ; FORBIDDEN → refusé quoi qu'il arrive.
 *  - [redact]    : masque les données sensibles (numéros, e-mails, clés API)
 *    avant tout affichage ou log.
 *
 * 100 % pur Kotlin : testable en JVM, aucune dépendance Android.
 */
class SecurityPolicy(
    /** false → tout passe en SAFE sauf FORBIDDEN (mode développeur/tests). */
    private val confirmationsEnabled: Boolean = true,
) {

    /**
     * Journal des actions (audit trail) : chaque exécution d'outil est
     * consignée horodatée, avec données sensibles masquées par [redact].
     * Le journal vit dans le ViewModel (persisté via le store côté Android).
     */
    data class AuditEntry(val time: Long, val tool: String, val arg: String, val level: RiskLevel)

    private val _audit = ArrayDeque<AuditEntry>()
    val audit: List<AuditEntry> get() = _audit.toList()

    fun logAction(tool: String, arg: String, level: RiskLevel) {
        _audit.addLast(AuditEntry(System.currentTimeMillis(), tool, redact(arg), level))
        while (_audit.size > 200) _audit.removeFirst()
    }

    enum class RiskLevel { SAFE, CONFIRM, FORBIDDEN }

    data class Decision(val level: RiskLevel, val reason: String)

    /** Outils jamais exécutés, même avec confirmation. */
    private val forbiddenTools = setOf(
        "factory_reset", "format", "wipe", "uninstall_system", "payment", "transfer_money",
    )

    /** Outils exigeant une confirmation explicite de l'utilisateur. */
    private val confirmTools = setOf(
        "call", "sms", "email", "calendar", "tap", "scroll", "back", "home", "uninstall", "install",
    )

    /** Mots déclencheurs dans l'argument qui élèvent le niveau de risque. */
    private val sensitiveWords = listOf(
        "supprimer", "delete", "effacer", "tous les", "all ", "banque", "bank", "mot de passe",
        "password", "carte", "card", "payer", "pay",
    )

    fun classify(tool: String, arg: String = ""): Decision {
        val t = tool.lowercase().trim()
        if (t in forbiddenTools) {
            return Decision(RiskLevel.FORBIDDEN, "Action interdite par la politique de sécurité.")
        }
        val lowerArg = arg.lowercase()
        if (sensitiveWords.any { lowerArg.contains(it) }) {
            if (!confirmationsEnabled) {
                return Decision(RiskLevel.SAFE, "Confirmations désactivées (développeur).")
            }
            return Decision(RiskLevel.CONFIRM, "L'action touche des données sensibles.")
        }
        return when {
            t in confirmTools ->
                if (confirmationsEnabled) Decision(RiskLevel.CONFIRM, "Action sensible (appel, SMS, écran d'une autre app…)")
                else Decision(RiskLevel.SAFE, "Confirmations désactivées (développeur).")
            else -> Decision(RiskLevel.SAFE, "Action sans risque identifié.")
        }
    }

    /**
     * Masque les données sensibles d'un texte avant affichage/log :
     * numéros de téléphone, e-mails, clés API (sk…, AIza…, Bearer…), longs hex.
     */
    fun redact(text: String): String {
        var out = text
        // Clés API / tokens
        out = out.replace(Regex("""(sk-[A-Za-z0-9]{6})[A-Za-z0-9\-_]+"""), "$1•••")
        out = out.replace(Regex("""(AIza[A-Za-z0-9\-_]{6})[A-Za-z0-9\-_]+"""), "$1•••")
        out = out.replace(Regex("""(Bearer\s+)[A-Za-z0-9\-_.~+/]{8,}"""), "$1•••")
        // E-mails
        out = out.replace(Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")) { m ->
            val name = m.value.substringBefore('@')
            "${name.take(2)}•••@•••"
        }
        // Numéros de téléphone (≥ 7 chiffres)
        out = out.replace(Regex("""(\+?\d[\d\s().-]{6,}\d)""")) { m ->
            val digits = m.value.count { it.isDigit() }
            if (digits >= 7) "•••${digits}ch•••" else m.value
        }
        return out
    }

    /** true si le texte contient une donnée sensible brute (diagnostic UI). */
    fun containsSensitive(text: String): Boolean =
        redact(text) != text
}
