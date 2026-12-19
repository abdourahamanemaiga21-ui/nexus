package com.nexus.assistant.core.messages

/**
 * Un message reçu, lu dans SON application d'origine.
 *
 * Règle de la Partie 4 : Nexus lit et répond dans l'application concernée, une
 * seule à la fois, et **jamais** sans validation explicite de l'utilisateur.
 * Chaque canal a sa méthode imposée :
 *  - [SMS] : lecture native Android (ContentResolver, READ_SMS), sans ouvrir
 *    l'application Messages ;
 *  - [EMAIL] : API Gmail officielle, en arrière-plan, avec OAuth ;
 *  - [WHATSAPP] : service d'accessibilité uniquement — aucune API ne permet la
 *    lecture sans passer par l'interface.
 */
enum class MessageChannel {
    SMS,
    WHATSAPP,
    EMAIL;

    /** Nom affiché du canal, tel que l'utilisateur le nomme. */
    fun label(fr: Boolean = true): String = when (this) {
        SMS -> "SMS"
        WHATSAPP -> "WhatsApp"
        EMAIL -> if (fr) "e-mails" else "emails"
    }

    /**
     * Permission nécessaire, ou null quand le canal passe par l'accessibilité
     * (WhatsApp) ou par un jeton OAuth (Gmail).
     */
    val permission: String? get() = when (this) {
        SMS -> "android.permission.READ_SMS"
        WHATSAPP, EMAIL -> null
    }
}

/** Un message reçu, prêt à être résumé et à recevoir une réponse proposée. */
data class IncomingMessage(
    /** Identifiant stable : sert à relier une réponse proposée à son message. */
    val id: String,
    val channel: MessageChannel,
    /** Nom du contact ou de la conversation (« Maman », « Travail »). */
    val sender: String,
    /**
     * Destination d'une réponse : numéro (SMS), adresse (e-mail) ou nom de
     * conversation (WhatsApp). Null = on ne sait pas répondre, et Nexus le dit.
     */
    val replyTo: String? = null,
    val timestamp: Long,
    val body: String,
    /** Fil/conversation d'origine (WhatsApp : nom du chat). */
    val conversation: String? = null,
) {
    /** Heure locale lisible (« 08:15 »). */
    fun timeLabel(zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
        val time = java.time.Instant.ofEpochMilli(timestamp).atZone(zone).toLocalTime()
        return "%02d:%02d".format(time.hour, time.minute)
    }
}

/** Résultat d'une lecture de messages : jamais d'exception, jamais de devinette. */
sealed interface MessageReadResult {

    data class Ok(val messages: List<IncomingMessage>) : MessageReadResult

    /** Permission Android manquante : Nexus propose de l'accorder. */
    data class PermissionMissing(val permission: String) : MessageReadResult

    /**
     * Compte ou autorisation non configurée (Gmail sans OAuth, par exemple).
     * [howTo] dit précisément quoi faire ; Nexus ne prétend jamais avoir lu.
     */
    data class NeedsAccount(val howTo: String) : MessageReadResult

    /** Fonction indisponible sur cet appareil (accessibilité inactive…). */
    data class Unavailable(val reason: String) : MessageReadResult

    /** Erreur technique réelle, avec sa cause. */
    data class Error(val message: String) : MessageReadResult
}

/**
 * Une réponse proposée par Nexus pour un message précis. Rien n'est envoyé
 * tant que l'utilisateur n'a pas validé : c'est la garantie de la Partie 4.
 */
data class ProposedReply(
    val messageId: String,
    val sender: String,
    val channel: MessageChannel,
    val replyTo: String?,
    val body: String,
    /**
     * Fil d'origine (Gmail : identifiant de conversation ; WhatsApp : nom du
     * chat). Sert à répondre dans la bonne conversation plutôt qu'en créer une.
     */
    val threadId: String? = null,
) {
    /** true quand la destination est connue : sinon l'envoi est impossible. */
    val sendable: Boolean get() = !replyTo.isNullOrBlank() && body.isNotBlank()
}

/** Un lot de réponses proposées, en attente de validation. */
data class PendingReplies(
    val channel: MessageChannel,
    val replies: List<ProposedReply>,
    val createdAt: Long = System.currentTimeMillis(),
)
