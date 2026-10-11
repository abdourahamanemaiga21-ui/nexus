package com.nexus.assistant.core

import com.nexus.assistant.ai.AIOrchestrator
import com.nexus.assistant.ai.AiResult
import com.nexus.assistant.ai.ContextBridge
import com.nexus.assistant.core.tools.AppManager
import com.nexus.assistant.core.tools.CalendarManager
import com.nexus.assistant.core.tools.CommunicationManager
import com.nexus.assistant.core.tools.DeviceManager
import com.nexus.assistant.core.tools.MediaManager
import com.nexus.assistant.core.tools.ReminderManager
import com.nexus.assistant.core.tools.WebManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Cerveau local de Nexus : reçoit une entrée + un contexte, détermine
 * l'intention, prépare l'exécution et produit une [NexusResponse] structurée.
 *
 * Le cerveau orchestre, les outils agissent : aucune logique Android ici.
 * Le flux reste : input → IntentAnalyzer → NexusIntent → ToolRegistry →
 * NexusTool → ToolResult → NexusResponse. Quand l'intention est
 * conversationnelle (ou inconnue), il délègue la génération du texte à
 * [AIOrchestrator] via la passerelle [ContextBridge]. L'IA ne déclenche
 * JAMAIS d'action Android : seul le registre exécute, après confirmation
 * si l'action est sensible.
 *
 * Phase H : les actions non sensibles disponibles sont exécutées immédiatement
 * par [executePending] (même chemin que la confirmation : un seul mécanisme).
 * Les actions sensibles (CALL/SMS/EMAIL) attendent le « Oui » de l'utilisateur.
 */
/**
 * Contrat conversationnel consommé par la UI : comprendre une entrée, exécuter
 * une action confirmée. Dépendre de cette interface (et non de la classe
 * concrète) permet de tester ChatViewModel avec un cerveau factice.
 */
interface NexusCortex {
    suspend fun process(input: String, context: NexusContext): NexusResponse
    suspend fun executePending(response: NexusResponse): NexusResponse
}

class NexusBrain(
    private val analyzer: IntentAnalyzer = IntentAnalyzer(),
    /** Couche IA optionnelle : null = mode local pur (comportement Phase D). */
    private val ai: AIOrchestrator? = null,
    /**
     * Dispatcher injectable : le constructeur par défaut garde
     * Dispatchers.Default, les tests injectent StandardTestDispatcher.
     * Aucun appel réseau ici : la couche ai/ gère ses propres threads IO.
     */
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val registry: ToolRegistry = ToolRegistry(
        listOf(
            AppManager(),
            DeviceManager(),
            WebManager(),
            CommunicationManager(),
            ReminderManager(),
            CalendarManager(),
            MediaManager(),
        )
    ),
) : NexusCortex {

    /**
     * Point d'entrée unique. Retourne une réponse dont le texte provient
     * de Nexus lui-même (jamais d'une chaîne simulée en dur côté UI).
     */
    override suspend fun process(input: String, context: NexusContext): NexusResponse =
        withContext(dispatcher) {
            val analysis = analyzer.analyze(input)
            buildResponse(analysis, context)
        }

    /**
     * Exécute l'action portée par une réponse. Utilisé après confirmation
     * (actions sensibles) ou juste après process (actions non sensibles).
     * Résultat honnête : l'outil peut signaler son indisponibilité.
     */
    override suspend fun executePending(response: NexusResponse): NexusResponse {
        val action = response.action
            ?: return response.copy(error = "aucune action à exécuter")
        val tool = registry.find(action.toolName)
            ?: return response.copy(error = "outil introuvable : ${action.toolName}")
        return when (val result = tool.execute(action)) {
            is ToolResult.Success -> NexusResponse(
                result.message,
                action.intent,
                NexusState.IDLE,
                action,
            )
            is ToolResult.Unavailable -> response.copy(text = result.reason, error = result.reason)
            is ToolResult.Failure -> response.copy(text = result.message, error = result.message)
            is ToolResult.PermissionRequired -> response.copy(
                text = result.message,
                error = "permission requise : ${result.permission}",
                permissionNeeded = result.permission,
            )
            is ToolResult.NotFound -> response.copy(text = result.message, error = result.message)
            is ToolResult.InvalidInput -> response.copy(text = result.message, error = result.message)
            is ToolResult.Cancelled -> response.copy(text = result.message, error = result.message)
        }
    }

    private suspend fun buildResponse(
        analysis: IntentAnalyzer.Analysis,
        context: NexusContext,
    ): NexusResponse {
        // Demande hors des intentions locales : l'IA est la meilleure réponse.
        if (analysis.intent == NexusIntent.UNKNOWN) {
            ai?.let { return awaitAiReply(it, analysis, context) }
            return NexusResponse(
                text = "Je n'ai pas compris cette demande. Reformule, ou pose-moi une question.",
                intent = NexusIntent.UNKNOWN,
                state = NexusState.IDLE,
                error = "intention inconnue",
            )
        }

        val tool = registry.toolFor(analysis.intent)
        val action = NexusAction(
            intent = analysis.intent,
            toolName = tool?.name ?: "unknown",
            parameters = analysis.parameters,
        )

        // Action sensible : pas d'exécution avant confirmation utilisateur.
        if (analysis.sensitive) {
            return NexusResponse(
                text = confirmationText(analysis),
                intent = analysis.intent,
                state = NexusState.IDLE,
                action = action,
                requiresConfirmation = true,
            )
        }

        // Intention purement conversationnelle : pas d'outil, réponse IA.
        if (analysis.intent == NexusIntent.CHAT) {
            ai?.let { return awaitAiReply(it, analysis, context) }
            return NexusResponse(
                text = chatReply(context),
                intent = NexusIntent.CHAT,
                state = NexusState.IDLE,
                action = null,
            )
        }

        // Intention actionnable non sensible : exécuter immédiatement via le
        // chemin standard (executePending), comme une action confirmée.
        if (tool == null) {
            return NexusResponse(
                text = "Aucun outil n'est enregistré pour cette intention ($analysis.intent).",
                intent = analysis.intent,
                state = NexusState.IDLE,
                action = action,
                error = "outil manquant pour ${analysis.intent}",
            )
        }

        if (!tool.isAvailable) {
            return NexusResponse(
                text = unavailableText(analysis.intent, tool.name),
                intent = analysis.intent,
                state = NexusState.IDLE,
                action = action,
                error = "outil indisponible : ${tool.name}",
            )
        }

        return executePending(
            NexusResponse(
                text = "C'est parti.",
                intent = analysis.intent,
                state = NexusState.EXECUTING,
                action = action,
            ),
        )
    }

    /**
     * Délègue la génération du texte à la couche IA (Gemini + fallbacks).
     * Aucune action Android ici : la réponse reste purement conversationnelle.
     * En cas d'échec IA, le message utilisateur est propre (jamais de détail
     * technique ni de clé) et l'erreur typée est conservée pour le diagnostic.
     */
    private suspend fun awaitAiReply(
        manager: AIOrchestrator,
        analysis: IntentAnalyzer.Analysis,
        context: NexusContext,
    ): NexusResponse = try {
        when (val result = manager.complete(ContextBridge.toAIRequest(context))) {
            is AiResult.Success -> NexusResponse(
                text = result.reply.text,
                intent = NexusIntent.CHAT,
                state = NexusState.SPEAKING,
            )
            is AiResult.Failure -> NexusResponse(
                text = result.error.userMessage,
                intent = NexusIntent.CHAT,
                state = NexusState.IDLE,
                error = "ia:${result.error.name}",
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        NexusResponse(
            text = "Erreur IA inconnue. Réessaie.",
            intent = NexusIntent.CHAT,
            state = NexusState.IDLE,
            error = "ia:UNKNOWN",
        )
    }

    private fun confirmationText(analysis: IntentAnalyzer.Analysis): String = when (analysis.intent) {
        NexusIntent.CALL -> {
            val contact = analysis.parameters["contact"]?.takeIf { it.isNotBlank() } ?: "ce contact"
            "Veux-tu que j'appelle \"$contact\" ? Confirme pour que je lance l'appel."
        }
        NexusIntent.SMS -> {
            val recipient = analysis.parameters["recipient"]?.takeIf { it.isNotBlank() } ?: "ce contact"
            "Veux-tu envoyer un SMS à \"$recipient\" ? Confirme pour que je le prépare."
        }
        NexusIntent.EMAIL -> {
            val to = analysis.parameters["to"]?.takeIf { it.isNotBlank() } ?: "ce destinataire"
            "Veux-tu préparer un e-mail à \"$to\" ? Confirme pour que je l'ouvre."
        }
        else -> "Cette action est sensible. Confirme pour continuer."
    }

    /**
     * Réponses locales de repli : utilisées seulement sans couche IA
     * (ai = null). Avec IA configurée, CHAT passe toujours par le manager.
     */
    private fun chatReply(context: NexusContext): String {
        val userMessage = context.userInput.trim()
        val greeting = listOf("bonjour", "salut", "hello", "coucou", "bonsoir", "hey")
            .any { userMessage.lowercase().startsWith(it) }
        val asksIdentity = listOf("qui es-tu", "c'est quoi nexus", "tu es qui")
            .any { userMessage.lowercase().contains(it) }

        return when {
            asksIdentity ->
                "Je suis Nexus, ton assistant personnel. Je fonctionne ici en mode local : " +
                    "je reconnais tes intentions et je prépare les actions."
            greeting ->
                "Bonjour ! Je suis Nexus. Je comprends tes demandes locales : ouvrir une app, " +
                    "appeler, des rappels, la recherche web... Pose-moi quelque chose."
            else ->
                "J'ai bien reçu ton message. Je fonctionne en mode local : configure ta clé Gemini " +
                    "pour activer les réponses IA complètes."
        }
    }

    /**
     * Messages d'indisponibilité honnêtes. Phase H : seuls WEATHER et les
     * intentions sans outil restent non implémentées (Phase I+).
     */
    private fun unavailableText(intent: NexusIntent, toolName: String): String = when (intent) {
        NexusIntent.WEATHER -> "La météo n'est pas encore branchée ($toolName). Ça arrive à la Phase I."
        NexusIntent.MEDIA -> "Le contrôle média n'est pas encore actif ($toolName)."
        else -> "Cet outil ($toolName) n'est pas branché sur Android : cette action n'est pas encore disponible."
    }
}
