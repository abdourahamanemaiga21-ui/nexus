package com.nexus.assistant.core.tools

import com.nexus.assistant.core.NexusAction
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.NexusTool
import com.nexus.assistant.core.ToolResult

/**
 * Phase H — appels, SMS et e-mails réels, préparés jamais silencieux.
 *
 * Sécurité : Nexus n'appelle ni n'envoie jamais en silence. L'exécution n'a
 * lieu qu'après la confirmation Phase D (NexusBrain → requiresConfirmation →
 * executePending) ; côté Android, ACTION_DIAL/ACTION_SENDTO affiche une
 * interface que l'utilisateur vérifie. CALL_PHONE n'est pas utilisé en
 * Phase H : l'appel passe par le composeur (ACTION_DIAL), donc aucune
 * permission dangereuse n'est requise.
 *
 * Testable : gateways injectables ([DialerLauncher], [SmsLauncher],
 * [EmailLauncher], [ContactResolver]) ; null = indisponible en JVM.
 */
class CommunicationManager(
    private val dialer: DialerLauncher? = null,
    private val sms: SmsLauncher? = null,
    private val email: EmailLauncher? = null,
    private val contacts: ContactResolver? = null,
) : NexusTool {

    override val name: String = "CommunicationManager"
    override val supportedIntents: Set<NexusIntent> =
        setOf(NexusIntent.CALL, NexusIntent.SMS, NexusIntent.EMAIL)
    override val isAvailable: Boolean get() = dialer != null

    override suspend fun execute(action: NexusAction): ToolResult {
        val dial = dialer
            ?: return ToolResult.Unavailable("$name n'est pas branché sur Android : action non exécutée.")
        return try {
            when (action.intent) {
                NexusIntent.CALL -> handleCall(dial, action)
                NexusIntent.SMS -> handleSms(action)
                NexusIntent.EMAIL -> handleEmail(action)
                else -> ToolResult.Failure("Je ne sais pas faire cette action.")
            }
        } catch (e: SecurityException) {
            ToolResult.PermissionRequired("Android refuse cette action : permission nécessaire.", "android.permission.CALL_PHONE")
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu faire cette action.", e.message)
        }
    }

    // --- Appel -----------------------------------------------------------------

    private fun handleCall(dial: DialerLauncher, action: NexusAction): ToolResult {
        val number = action.parameters["number"]?.takeIf { it.isNotBlank() }
        if (number != null) {
            // Numéro déjà résolu (par IntentAnalyzer ou par l'utilisateur).
            return dial.dial(number)
        }
        val contact = action.parameters["contact"]?.trim().orEmpty()
        if (contact.isEmpty()) {
            return ToolResult.InvalidInput("Qui veux-tu que j'appelle ?")
        }
        if (ActionParsers.isExplicitNumber(contact)) {
            return dial.dial(contact)
        }
        val resolver = contacts
            ?: return ToolResult.Unavailable("Je ne peux pas chercher les contacts sans accès au téléphone.")
        return when (val match = resolver.find(contact)) {
            is ContactResolver.Match.Unique -> dial.dial(match.address)
            is ContactResolver.Match.Ambiguous ->
                ToolResult.InvalidInput(ContactMessages.ambiguous(match.displayName, match.candidates))
            is ContactResolver.Match.MultipleNumbers ->
                ToolResult.InvalidInput(ContactMessages.multipleNumbers(match.displayName, match.numbers))
            ContactResolver.Match.None ->
                ToolResult.NotFound(ContactMessages.NONE)
            ContactResolver.Match.PermissionMissing ->
                ToolResult.PermissionRequired(
                    "J'ai besoin de l'accès aux contacts pour trouver \"$contact\". Autorise-le dans les réglages.",
                    "android.permission.READ_CONTACTS",
                )
            is ContactResolver.Match.Error ->
                ToolResult.Failure("Je n'ai pas pu lire les contacts.", match.message)
        }
    }

    // --- SMS ----------------------------------------------------------------------

    private fun handleSms(action: NexusAction): ToolResult {
        val recipient = action.parameters["recipient"]?.trim().orEmpty()
        val body = action.parameters["body"]?.trim().orEmpty()
        if (recipient.isEmpty()) {
            return ToolResult.InvalidInput("À qui veux-tu envoyer un message ?")
        }
        if (ActionParsers.isExplicitNumber(recipient)) {
            return sms?.compose(recipient, body)
                ?: ToolResult.Unavailable("L'envoi de SMS n'est pas branché sur Android.")
        }
        val resolver = contacts
            ?: return ToolResult.Unavailable("Je ne peux pas chercher les contacts sans accès au téléphone.")
        return when (val match = resolver.find(recipient)) {
            is ContactResolver.Match.Unique -> sms?.compose(match.address, body)
                ?: ToolResult.Unavailable("L'envoi de SMS n'est pas branché sur Android.")
            is ContactResolver.Match.Ambiguous ->
                ToolResult.InvalidInput(ContactMessages.ambiguous(match.displayName, match.candidates))
            is ContactResolver.Match.MultipleNumbers ->
                ToolResult.InvalidInput(ContactMessages.multipleNumbers(match.displayName, match.numbers))
            ContactResolver.Match.None ->
                ToolResult.NotFound(ContactMessages.NONE)
            ContactResolver.Match.PermissionMissing ->
                ToolResult.PermissionRequired(
                    "J'ai besoin de l'accès aux contacts pour trouver \"$recipient\". Autorise-le dans les réglages.",
                    "android.permission.READ_CONTACTS",
                )
            is ContactResolver.Match.Error ->
                ToolResult.Failure("Je n'ai pas pu lire les contacts.", match.message)
        }
    }

    // --- E-mail ------------------------------------------------------------------

    private fun handleEmail(action: NexusAction): ToolResult {
        val emailLauncher = email
            ?: return ToolResult.Unavailable("L'e-mail n'est pas branché sur Android.")
        val to = action.parameters["to"]?.trim().orEmpty()
        if (to.isEmpty()) {
            return ToolResult.InvalidInput("À quelle adresse veux-tu envoyer cet e-mail ?")
        }
        if (!EMAIL_REGEX.matches(to)) {
            return ToolResult.InvalidInput("Cette adresse e-mail ne me semble pas valide.")
        }
        val subject = action.parameters["subject"]?.trim().orEmpty()
        val body = action.parameters["body"]?.trim().orEmpty()
        return emailLauncher.compose(to, subject, body)
    }

    private companion object {
        val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    }
}
