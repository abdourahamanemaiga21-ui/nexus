package com.nexus.assistant.core.messages

import com.nexus.assistant.core.tools.ContactMessages

/**
 * Transformation des messages lus en **résumé + réponses proposées**.
 *
 * Trois étapes, toutes pures (testables en JVM, aucune dépendance Android) :
 *
 *  1. [prompt] : la consigne envoyée à l'IA, qui contient les messages réels et
 *     impose un format de réponse strict — un résumé par message, puis une
 *     réponse courte proposée, jamais envoyée ;
 *  2. [parse] : la réponse de l'IA est relue en (résumé, réponses proposées) ;
 *     un message sans proposition est dit tel quel, jamais comblé d'office ;
 *  3. [render] : le texte montré à l'utilisateur, message par message, avec la
 *     question finale « je les envoie ? » — l'envoi n'a lieu qu'après un oui.
 */
object MessagesDigest {

    /** Marqueur de réponse proposée, écrit par l'IA : [REPONSE:id|texte]. */
    private val proposal: Regex = Regex(
        pattern = "\\[\\s*R[ÉE]PONSE\\s*:\\s*([^|\\]]+?)\\s*\\|\\s*(.*?)\\s*]",
        options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    /** Nombre maximum de messages traités d'un coup (lisibilité et coût). */
    const val MAX_MESSAGES = 12

    /**
     * Consigne envoyée à l'IA. [fr] suit la langue de l'interface.
     *
     * Les messages sont injectés avec leur identifiant : c'est cet identifiant
     * que l'IA doit réutiliser dans `[REPONSE:id|texte]`, ce qui rend chaque
     * proposition rattachable au bon destinataire — sans jamais deviner.
     */
    fun prompt(messages: List<IncomingMessage>, fr: Boolean = true): String {
        val channel = messages.firstOrNull()?.channel
        val header = if (fr) {
            "Voici les messages ${channel?.label(true) ?: ""} reçus aujourd'hui, dans l'ordre. " +
                "Résume chacun en une phrase, puis propose une réponse courte, naturelle et polie " +
                "dans la langue du message reçu."
        } else {
            "Here are today's received messages in order. Summarise each in one sentence, then " +
                "propose a short, natural, polite reply, in the language of the received message."
        }
        val format = if (fr) {
            "Format EXACT attendu, une ligne de résumé par message puis la réponse proposée :\n" +
                "1. <nom> — <résumé en une phrase>\n" +
                "[REPONSE:<id>|<réponse proposée>]\n" +
                "N'écris jamais d'autre crochet, ne commente pas, n'envoie rien : je validerai " +
                "les réponses avant tout envoi."
        } else {
            "EXACT format expected, one summary line per message then the proposed reply:\n" +
                "1. <name> — <one-sentence summary>\n" +
                "[REPONSE:<id>|<proposed reply>]\n" +
                "Never write any other bracket, do not comment, send nothing: I will confirm the " +
                "replies before any sending."
        }
        val body = messages.take(MAX_MESSAGES).joinToString("\n") { message ->
            "[id=${message.id}] ${message.sender} (${message.timeLabel()}) : ${message.body.replace('\n', ' ')}"
        }
        return listOf(header, format, body).joinToString("\n\n")
    }

    /** Résultat de la relecture de la réponse IA. */
    data class Digest(
        /** Texte de résumé affichable (marqueurs retirés). */
        val summary: String,
        val replies: List<ProposedReply>,
        /** Messages pour lesquels l'IA n'a rien proposé (jamais inventé ici). */
        val withoutProposal: List<IncomingMessage>,
    )

    /**
     * Relit la réponse de l'IA : le texte de résumé est séparé des marqueurs, et
     * chaque `[REPONSE:id|texte]` devient une [ProposedReply] rattachée au bon
     * message. Un identifiant inconnu est ignoré (aucune réponse inventée).
     */
    fun parse(aiText: String, messages: List<IncomingMessage>, fr: Boolean = true): Digest {
        val byId = messages.associateBy { it.id }
        val replies = mutableListOf<ProposedReply>()
        proposal.findAll(aiText).forEach { match ->
            val id = match.groupValues[1].trim()
            val body = cleanProposal(match.groupValues[2])
            val message = byId[id] ?: return@forEach
            if (body.isBlank()) return@forEach
            replies += ProposedReply(
                messageId = message.id,
                sender = message.sender,
                channel = message.channel,
                replyTo = message.replyTo,
                body = body,
                threadId = message.conversation,
            )
        }
        val summary = proposal.replace(aiText, "").trim()
        val answered = replies.map { it.messageId }.toSet()
        return Digest(
            summary = summary.ifBlank {
                if (fr) "${messages.size} message(s) d'aujourd'hui."
                else "${messages.size} message(s) today."
            },
            replies = replies,
            withoutProposal = messages.filterNot { it.id in answered },
        )
    }

    /** Une proposition tient sur une ligne et ne contient jamais de marqueur. */
    private fun cleanProposal(raw: String): String =
        raw.replace('\n', ' ')
            .replace(Regex("""\[/?[A-Z_]+[^]]*]"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()

    /**
     * Texte montré à l'utilisateur : résumé, puis chaque réponse proposée avec
     * son destinataire, et la question de validation. Rien n'est envoyé à ce stade.
     */
    fun render(digest: Digest, fr: Boolean = true, channel: MessageChannel? = null): String {
        val builder = StringBuilder(digest.summary)
        if (digest.replies.isEmpty()) {
            builder.append("\n\n")
            builder.append(
                if (fr) {
                    "Je n'ai proposé aucune réponse : dis-moi ce que tu veux répondre et je l'écris."
                } else {
                    "I proposed no reply: tell me what you want to say and I'll write it."
                },
            )
            return builder.toString()
        }
        builder.append("\n\n")
        builder.append(if (fr) "Réponses proposées (rien n'est encore envoyé) :" else "Proposed replies (nothing sent yet):")
        digest.replies.forEachIndexed { index, reply ->
            builder.append("\n")
            builder.append("${index + 1}. ${reply.sender} : « ${reply.body} »")
        }
        digest.withoutProposal.forEach { message ->
            builder.append("\n")
            builder.append(
                if (fr) "• ${message.sender} : pas de réponse proposée — dis-moi quoi écrire."
                else "• ${message.sender}: no reply proposed — tell me what to write.",
            )
        }
        builder.append("\n\n")
        val label = channel?.label(fr) ?: ""
        builder.append(
            if (fr) {
                "Je te demande de confirmer avant de les envoyer ($label)."
            } else {
                "I'll ask you to confirm before sending them ($label)."
            },
        )
        return builder.toString()
    }

    /** Description de la confirmation : ce qui partira, à qui, sur quel canal. */
    fun confirmation(digest: Digest, fr: Boolean = true): String {
        val sendable = digest.replies.count { it.sendable }
        val channels = digest.replies.map { it.channel }.distinct()
        val where = channels.joinToString(" et ") { it.label(fr) }
        return if (fr) {
            "Envoyer $sendable réponse${if (sendable > 1) "s" else ""} depuis $where " +
                "(${digest.replies.joinToString(", ") { it.sender }})"
        } else {
            "Send $sendable repl${if (sendable > 1) "ies" else "y"} from $where " +
                "(${digest.replies.joinToString(", ") { it.sender }})"
        }
    }

    /** Message final après un envoi réel, message par message. */
    fun sentReport(
        sent: List<ProposedReply>,
        failed: List<Pair<ProposedReply, String>>,
        fr: Boolean = true,
    ): String {
        val parts = mutableListOf<String>()
        if (sent.isNotEmpty()) {
            parts += if (fr) {
                "Envoyé : ${sent.joinToString(", ") { it.sender }}."
            } else {
                "Sent: ${sent.joinToString(", ") { it.sender }}."
            }
        }
        failed.forEach { (reply, reason) ->
            parts += if (fr) {
                "Échec pour ${reply.sender} : $reason"
            } else {
                "Failed for ${reply.sender}: $reason"
            }
        }
        return parts.joinToString(" ")
    }

    /**
     * Repli SANS IA : les messages réellement lus, sans aucune réponse
     * proposée. Nexus ne fabrique jamais un texte de réponse par lui-même.
     */
    fun listed(messages: List<IncomingMessage>, fr: Boolean = true): Digest = Digest(
        summary = if (fr) {
            "Messages reçus aujourd'hui :\n" +
                messages.joinToString("\n") { "• ${it.sender} (${it.timeLabel()}) : ${it.body}" }
        } else {
            "Messages received today:\n" +
                messages.joinToString("\n") { "• ${it.sender} (${it.timeLabel()}): ${it.body}" }
        },
        replies = emptyList(),
        withoutProposal = emptyList(),
    )

    /** Résumé du résultat d'une lecture, quand il n'y a rien à traiter. */
    fun emptyRead(channel: MessageChannel, fr: Boolean = true): String = if (fr) {
        "Aucun message ${channel.label(true)} reçu aujourd'hui."
    } else {
        "No ${channel.label(false)} messages received today."
    }

    /** Reformulation honnête d'un échec de lecture. */
    fun readFailure(result: MessageReadResult, fr: Boolean = true): String = when (result) {
        is MessageReadResult.Ok -> ""
        is MessageReadResult.PermissionMissing -> if (fr) {
            "Je n'ai pas la permission de lire ces messages. Autorise-la et redemande."
        } else {
            "I don't have permission to read those messages. Allow it and ask again."
        }
        is MessageReadResult.NeedsAccount -> result.howTo
        is MessageReadResult.Unavailable -> result.reason
        is MessageReadResult.Error -> if (fr) {
            "Je n'ai pas pu lire les messages : ${result.message}"
        } else {
            "I couldn't read the messages: ${result.message}"
        }
    }

    /** Partie du nom de contact utilisable pour retrouver une conversation. */
    fun conversationName(message: IncomingMessage): String =
        message.conversation?.takeIf { it.isNotBlank() } ?: message.sender

    /** Phrase d'aide quand un contact n'a pas de destination connue. */
    fun cannotReply(message: IncomingMessage, fr: Boolean = true): String = if (fr) {
        "${ContactMessages.NONE} Je ne peux pas répondre à ${message.sender} sans sa destination."
    } else {
        "I can't reply to ${message.sender} without a destination."
    }
}
