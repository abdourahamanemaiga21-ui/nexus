package com.nexus.assistant.core.tools

import com.nexus.assistant.core.Words

/**
 * Partie 6 — garde-fous et rapports locaux, testables en JVM.
 *
 * Rien n'est deviné : chaque signal est observable (raccourcisseur, adresse
 * IP, urgence, demande de code…). Le verdict reste prudent : Nexus signale un
 * risque, il ne condamne pas un site à partir d'un seul indice.
 */
object ScamDetector {

    /** Niveau de risque lisible par l'UI et la voix. */
    enum class Risk { LOW, MEDIUM, HIGH }

    data class Verdict(
        val risk: Risk,
        val reasons: List<String>,
        val links: List<String>,
    ) {
        val suspicious: Boolean get() = risk != Risk.LOW
    }

    private val urlRe = Regex("""(?:https?://|www\.)[^\s<>"]+""", RegexOption.IGNORE_CASE)

    /** Quadruplet d'octets, comparé à l'hôte seul (sans schéma, port ni chemin). */
    private val ipRe = Regex("""\d{1,3}(?:\.\d{1,3}){3}""")

    /**
     * Un hôte n'est une adresse IP que si chaque octet tient dans [0, 255] :
     * « 999.1.1.1 » a la forme d'une IP mais n'en est pas une, et ne doit donc
     * pas ajouter un signal inventé au verdict.
     */
    private fun isIpv4(host: String): Boolean =
        ipRe.matches(host) && host.split('.').all { octet -> octet.toIntOrNull() in 0..255 }

    private val shorteners = listOf(
        "bit.ly", "tinyurl.com", "goo.gl", "t.co", "ow.ly", "is.gd", "buff.ly",
        "cutt.ly", "rb.gy", "shorturl.at", "bit.do", "rebrand.ly",
    )
    private val redFlags = listOf(
        "mot de passe" to "demande un mot de passe",
        "password" to "asks for a password",
        "code de vérification" to "demande un code de vérification",
        "verification code" to "asks for a verification code",
        "carte bancaire" to "demande des informations bancaires",
        "credit card" to "asks for card details",
        "bitcoin" to "paiement en cryptomonnaie",
        "crypto" to "crypto payment",
        "urgent" to "pression d'urgence",
        "immédiatement" to "pression d'urgence",
        "immediately" to "urgency pressure",
        "suspendu" to "compte prétendument suspendu",
        "suspended" to "account allegedly suspended",
        "gagné" to "promesse de gain",
        "gagnez" to "promesse de gain",
        "you won" to "prize promise",
        "cliquez ici" to "invitation à cliquer",
        "click here" to "click invitation",
        "colis" to "faux avis de livraison",
        "package delivery" to "fake delivery notice",
    )

    /** Analyse [text] et rend un verdict explicable. */
    fun analyze(text: String, french: Boolean = true): Verdict {
        val links = urlRe.findAll(text).map { it.value }.toList()
        val reasons = mutableListOf<String>()

        links.forEach { link ->
            // Hôte seul : sans schéma, sans identifiants, sans port ni chemin.
            val host = link.substringAfter("://")
                .substringBefore('/')
                .substringAfter('@')
                .substringBefore(':')
                .lowercase()
            if (shorteners.any { host == it || host.endsWith(".$it") }) {
                reasons += if (french) "lien raccourci ($host)" else "shortened link ($host)"
            }
            if (isIpv4(host)) {
                reasons += if (french) "adresse IP au lieu d'un nom de domaine" else "IP address instead of a domain"
            }
            if (host.count { it == '-' } >= 3) {
                reasons += if (french) "domaine à tirets multiples ($host)" else "hyphen-heavy domain ($host)"
            }
            if (host.endsWith(".zip") || host.endsWith(".mov")) {
                reasons += if (french) "extension trompeuse ($host)" else "deceptive extension ($host)"
            }
        }
        // Mots entiers (frontières Unicode, casse et accents ignorés) : « crypto »
        // ne se déclenche plus dans « cryptographie » ni « urgent » dans
        // « urgentiste ». Même fonction partagée que les compétences (Words).
        redFlags.forEach { (needle, reason) ->
            if (Words.contains(text, needle)) reasons += reason
        }

        val risk = when {
            reasons.size >= 3 -> Risk.HIGH
            reasons.isNotEmpty() -> Risk.MEDIUM
            else -> Risk.LOW
        }
        return Verdict(risk, reasons.distinct(), links)
    }

    /** Phrase affichée/parlée. Les limites sont dites : ce n'est pas un antivirus. */
    fun report(verdict: Verdict, french: Boolean): String {
        val head = when (verdict.risk) {
            Risk.HIGH -> if (french) "Risque élevé d'arnaque." else "High scam risk."
            Risk.MEDIUM -> if (french) "Signaux suspects." else "Suspicious signals."
            Risk.LOW -> if (french) "Aucun signal évident." else "No obvious signal."
        }
        val body = if (verdict.reasons.isEmpty()) "" else " " + verdict.reasons.joinToString(" ; ")
        val tail = if (french) {
            " Je ne remplace pas un antivirus : n'ouvre pas le lien si tu as un doute."
        } else {
            " I'm not an antivirus: don't open the link if in doubt."
        }
        return head + body + tail
    }
}

/** Ligne d'un rapport d'espace (fichier, dossier ou application). */
data class SpaceItem(val label: String, val bytes: Long)

/**
 * Rapport d'espace : trie les plus gros consommateurs et explique quoi faire.
 * Le calcul vient d'Android ; la mise en forme et le tri sont purs.
 */
object SpaceReport {

    fun sorted(items: List<SpaceItem>, limit: Int = 10): List<SpaceItem> =
        items.sortedByDescending { it.bytes }.take(limit)

    fun format(items: List<SpaceItem>, freeBytes: Long?, french: Boolean): String {
        if (items.isEmpty()) {
            return if (french) "Je n'ai trouvé aucun élément volumineux accessible."
            else "I found no large accessible items."
        }
        val header = if (french) "Les plus gros éléments accessibles :" else "Largest accessible items:"
        val lines = sorted(items).joinToString("\n") { "• ${it.label} — ${DeviceControl.bytes(it.bytes, french)}" }
        val free = freeBytes?.let {
            if (french) "\nEspace libre : ${DeviceControl.bytes(it, true)}."
            else "\nFree space: ${DeviceControl.bytes(it, false)}."
        }.orEmpty()
        val hint = if (french) {
            "\nTu peux supprimer les fichiers listés depuis leur application ; Nexus ne supprime rien sans ton accord."
        } else {
            "\nYou can delete the listed files from their app; Nexus deletes nothing without your approval."
        }
        return "$header\n$lines$free$hint"
    }
}

/** Mise en forme de l'historique des commandes (pur). */
object HistoryReport {

    fun format(
        records: List<com.nexus.assistant.core.local.CommandRecord>,
        french: Boolean,
        limit: Int = 10,
    ): String {
        if (records.isEmpty()) {
            return if (french) "Aucune commande enregistrée pour l'instant." else "No command recorded yet."
        }
        val head = if (french) "Dernières commandes :" else "Recent commands:"
        val formatter = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        val lines = records.take(limit).joinToString("\n") { record ->
            val time = formatter.format(java.util.Date(record.atMillis))
            val outcome = record.outcome.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
            "• $time · ${record.text}$outcome"
        }
        return "$head\n$lines"
    }
}
