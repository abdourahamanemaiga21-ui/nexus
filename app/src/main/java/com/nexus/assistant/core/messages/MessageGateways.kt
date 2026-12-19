package com.nexus.assistant.core.messages

import com.nexus.assistant.core.ToolResult

/**
 * Lecture des messages d'une application, sur consigne explicite.
 *
 * Un seul appel = une seule application ([MessageChannel]) : « vérifie les
 * messages WhatsApp d'aujourd'hui » ne touche jamais aux SMS ni aux e-mails.
 * Aucune lecture en arrière-plan permanente : la méthode est appelée au moment
 * de la demande, et rien n'est conservé au-delà du tour de conversation.
 */
interface MessageReader {

    /** true si la lecture est possible tout de suite (permission/accessibilité/jeton). */
    fun canRead(channel: MessageChannel): Boolean

    /**
     * Lit les messages reçus depuis le début de la journée courante.
     * [nowMillis] est injecté : bornes déterministes en test.
     */
    fun readToday(channel: MessageChannel, nowMillis: Long): MessageReadResult
}

/**
 * Envoi d'une réponse dans l'application d'origine. Appelé UNIQUEMENT après
 * validation explicite de l'utilisateur (aucun envoi automatique).
 */
interface ReplySender {

    /**
     * Envoie [reply] et retourne un résultat honnête : succès seulement si le
     * message est réellement parti (WhatsApp, e-mail) ou réellement confié au
     * service d'envoi (SMS).
     */
    fun send(reply: ProposedReply): ToolResult
}
