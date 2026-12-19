package com.nexus.assistant.core.messages

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Lecture des messages WhatsApp **à partir de l'écran**, seule méthode
 * techniquement possible : WhatsApp n'expose aucune API de lecture, donc
 * l'information ne peut venir que du service d'accessibilité.
 *
 * Ce composeur transforme les lignes lues à l'écran en messages datés.
 * Deux situations sont couvertes :
 *
 *  - **liste des conversations** (écran d'accueil WhatsApp) : chaque ligne
 *    nom + aperçu + horodatage donne le dernier message du jour de chaque
 *    conversation (« Aujourd'hui », « 08:15 ») ;
 *  - **conversation ouverte** : les bulles du jour sont lues avec leur auteur
 *    (« Maman », « Toi ») et excluent ce que l'utilisateur a lui-même écrit.
 *
 * Honnêteté : tout ce qui n'est pas reconnu comme un message du jour est
 * ignoré — jamais inventé. Les lignes de navigation (« Appels », « Statuts »,
 * « Archiver »…) sont explicitement écartées.
 *
 * 100 % pur Kotlin : testable en JVM sur des listes de lignes réelles.
 */
object WhatsAppScreenParser {

    /** Libellés d'interface toujours présents et jamais des messages. */
    private val navigation = setOf(
        "whatsapp", "chats", "appels", "calls", "statuts", "status", "communautés",
        "communities", "paramètres", "settings", "archiver", "archive", "nouvelle discussion",
        "new chat", "nouveau groupe", "new group", "rechercher", "search", "caméra", "camera",
        "messages", "discussions", "sélectionner", "select", "en ligne", "online", "typing",
        "écrit", "en train d'écrire", "aujourd'hui", "today", "hier", "yesterday",
        "message", "message envoyé", "envoyé", "lu", "delivered", "vu", "répondu",
    )

    /** Marqueurs de pièce jointe : ce n'est pas du texte à répondre. */
    private val attachment = Regex(
        """^\s*(photo|photos|vidéo|video|document|documents|audio|message vocal|voice message|gif|sticker|contact|contacts|localisation|location)\s*$""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Horodatage de liste de conversations : « 08:15 », « 8:15 », « hier »,
     * « 12/03/2026 ». Retourne (epochMillis, estAujourdHui) ou null.
     */
    private val listTime = Regex("""^\s*(\d{1,2})[:h](\d{2})\s*$""")
    private val shortDate = Regex("""^\s*(\d{1,2})/(\d{1,2})/(\d{2,4})\s*$""")

    /**
     * Extrait les messages du jour depuis les lignes lues à l'écran.
     *
     * @param lines lignes dans l'ordre d'affichage (haut vers bas)
     * @param channel canal concerné (WhatsApp en pratique)
     * @param nowMillis instant de référence (jour courant)
     */
    fun parse(
        lines: List<String>,
        channel: MessageChannel = MessageChannel.WHATSAPP,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<IncomingMessage> {
        val cleaned = lines.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return emptyList()
        val out = mutableListOf<IncomingMessage>()

        // Conversation ouverte : « Nom » puis texte des bulles, entrelacé avec
        // les heures (« 08:15 ») et les accusés de réception.
        val conversation = parseOpenConversation(cleaned, channel, nowMillis, zone)
        if (conversation.isNotEmpty()) return conversation

        // Liste des conversations : nom, aperçu, horodatage.
        var index = 0
        while (index < cleaned.size) {
            val name = cleaned[index]
            val snippet = cleaned.getOrNull(index + 1)
            val time = cleaned.getOrNull(index + 2)
            if (name.isNotAMessageName() || snippet == null || time == null) {
                index++
                continue
            }
            val stamp = todayStamp(time, nowMillis, zone)
            // L'aperçu est du texte de message : on vérifie seulement qu'il ne
            // s'agit pas d'un libellé d'interface ni d'une pièce jointe — une
            // question terminée par « ? » est un message parfaitement valide.
            val snippetIsText = snippet.isNotEmpty() &&
                !snippet.isNavigation() &&
                !listTime.matches(snippet) &&
                !attachment.matches(snippet)
            if (stamp != null && snippetIsText) {
                out += IncomingMessage(
                    id = "wa:${channel.name.lowercase()}:$index:${stamp / 60_000}",
                    channel = channel,
                    sender = name,
                    replyTo = name,
                    timestamp = stamp,
                    body = snippet,
                    conversation = name,
                )
                index += 3
            } else {
                index++
            }
        }
        return out
    }

    /**
     * Conversation ouverte : les bulles du jour. Les messages de l'utilisateur
     * (« Toi », « Vous », « You ») sont exclus — Nexus propose des réponses aux
     * messages REÇUS.
     */
    private fun parseOpenConversation(
        lines: List<String>,
        channel: MessageChannel,
        nowMillis: Long,
        zone: ZoneId,
    ): List<IncomingMessage> {
        val markers = lines.count { it.equals("Aujourd'hui", true) || it.equals("Today", true) }
        if (markers == 0) return emptyList()
        val out = mutableListOf<IncomingMessage>()
        val conversation = lines.firstOrNull { !it.isNavigation() && !it.equals("Aujourd'hui", true) }
        var index = lines.indexOfFirst { it.equals("Aujourd'hui", true) || it.equals("Today", true) }
        var lastTime = nowMillis
        while (index < lines.size) {
            val line = lines[index]
            when {
                line.equals("Aujourd'hui", true) || line.equals("Today", true) -> index++
                listTime.matches(line) -> {
                    lastTime = stampAt(line, nowMillis, zone) ?: lastTime
                    index++
                }
                line.isNavigation() || attachment.matches(line) -> index++
                line.isSentByMe() -> index++
                else -> {
                    out += IncomingMessage(
                        id = "wa:${channel.name.lowercase()}:open:$index:${lastTime / 60_000}",
                        channel = channel,
                        sender = conversation ?: "WhatsApp",
                        replyTo = conversation,
                        timestamp = lastTime,
                        body = line,
                        conversation = conversation,
                    )
                    index++
                }
            }
        }
        return out
    }

    /**
     * Horodatage d'une ligne de liste **du jour courant**, ou null : « hier »,
     * une date passée ou un texte non temporel ne sont jamais retenus.
     */
    private fun todayStamp(text: String, nowMillis: Long, zone: ZoneId): Long? {
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        listTime.find(text)?.let { m ->
            val hour = m.groupValues[1].toIntOrNull() ?: return null
            val minute = m.groupValues[2].toIntOrNull() ?: return null
            if (hour !in 0..23 || minute !in 0..59) return null
            val at = now.toLocalDate().atTime(hour, minute)
            val stamp = at.atZone(zone).toInstant().toEpochMilli()
            // Un horaire « dans le futur » appartient à hier (WhatsApp affiche
            // l'heure du jour, jamais celle de demain).
            return if (stamp > nowMillis) stamp - 24 * 3600_000L else stamp
        }
        val normalized = text.lowercase().trim()
        return when {
            // « hier » : le message n'est pas d'aujourd'hui, il est écarté.
            normalized.startsWith("hier") || normalized.startsWith("yesterday") -> null
            shortDate.matches(text) -> {
                val m = shortDate.find(text) ?: return null
                val day = m.groupValues[1].toIntOrNull() ?: return null
                val month = m.groupValues[2].toIntOrNull() ?: return null
                val rawYear = m.groupValues[3].toIntOrNull() ?: return null
                val year = if (rawYear < 100) 2000 + rawYear else rawYear
                val date = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: return null
                // Seule la date du jour compte : une date passée est ignorée.
                if (date != now.toLocalDate()) null
                else date.atStartOfDay(zone).toInstant().toEpochMilli()
            }
            else -> null
        }
    }

    /** Heure absolue d'un « 08:15 » du jour courant. */
    private fun stampAt(text: String, nowMillis: Long, zone: ZoneId): Long? {
        val m = listTime.find(text) ?: return null
        val hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        return now.toLocalDate().atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    }

    private fun String.isNavigation(): Boolean = lowercase().trim() in navigation

    private fun String.isSentByMe(): Boolean {
        val lower = lowercase().trim()
        return lower.startsWith("toi") || lower.startsWith("vous") ||
            lower.startsWith("you:") || lower == "you" ||
            lower.contains("✓✓") || lower.contains("••")
    }

    /** Une ligne qui porte le nom d'une conversation n'est pas un texte de message. */
    private fun String.isNotAMessageName(): Boolean {
        val value = trim()
        if (value.isEmpty()) return true
        if (isNavigation()) return true
        if (listTime.matches(value) || shortDate.matches(value)) return true
        if (value.length > 60) return true
        // Une ligne terminée par une ponctuation forte est un texte, pas un nom.
        if (value.last() in ".,!?;:") return true
        return false
    }
}
