package com.nexus.assistant.core

import com.nexus.assistant.core.tools.AppManager
import com.nexus.assistant.core.tools.CommunicationManager
import com.nexus.assistant.core.tools.DeviceManager
import com.nexus.assistant.core.tools.ReminderManager
import com.nexus.assistant.core.tools.WebManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Cerveau local de Nexus : reçoit une entrée + un contexte, détermine
 * l'intention, prépare l'action et produit une [NexusResponse] structurée.
 *
 * Indépendant de tout fournisseur IA : la Phase E branchera Gemini en amont
 * (génération du texte de CHAT), sans modifier ce contrat.
 *
 * Les outils indisponibles ne sont jamais exécutés : la réponse signale
 * l'indisponibilité au lieu de prétendre qu'une action a été faite.
 */
class NexusBrain(
    private val analyzer: IntentAnalyzer = IntentAnalyzer(),
    private val registry: ToolRegistry = ToolRegistry(
        listOf(
            AppManager(),
            DeviceManager(),
            WebManager(),
            CommunicationManager(),
            ReminderManager(),
        )
    ),
) {

    /**
     * Point d'entrée unique. Retourne une réponse dont le texte provient
     * de Nexus lui-même (jamais d'une chaîne simulée en dur côté UI).
     */
    suspend fun process(input: String, context: NexusContext): NexusResponse =
        withContext(Dispatchers.Default) {
            val analysis = analyzer.analyze(input)
            buildResponse(analysis, context)
        }

    /**
     * Exécute l'action portée par une réponse (typiquement après confirmation).
     * Résultat honnête : l'outil peut signaler son indisponibilité.
     */
    suspend fun executePending(response: NexusResponse): NexusResponse {
        val action = response.action
            ?: return response.copy(error = "aucune action à exécuter")
        val tool = registry.find(action.toolName)
            ?: return response.copy(error = "outil introuvable : ${action.toolName}")
        return when (val result = tool.execute(action)) {
            is ToolResult.Success -> NexusResponse(result.message, action.intent, NexusState.IDLE, action)
            is ToolResult.Unavailable -> response.copy(text = result.reason, error = result.reason)
            is ToolResult.Failure -> response.copy(text = result.message, error = result.message)
        }
    }

    private fun buildResponse(
        analysis: IntentAnalyzer.Analysis,
        context: NexusContext,
    ): NexusResponse {
        if (analysis.intent == NexusIntent.UNKNOWN) {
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

        // Intention purement conversationnelle : pas d'outil.
        if (analysis.intent == NexusIntent.CHAT) {
            return NexusResponse(
                text = chatReply(context),
                intent = NexusIntent.CHAT,
                state = NexusState.IDLE,
            )
        }

        // Intention actionnable : exécuter l'outil s'il est disponible.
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

        return NexusResponse(
            text = "C'est parti.",
            intent = analysis.intent,
            state = NexusState.EXECUTING,
            action = action,
        )
    }

    private fun confirmationText(analysis: IntentAnalyzer.Analysis): String = when (analysis.intent) {
        NexusIntent.CALL -> {
            val contact = analysis.parameters["contact"]?.takeIf { it.isNotBlank() } ?: "ce contact"
            "Veux-tu que j'appelle \"$contact\" ? Confirme pour que je lance l'appel."
        }
        NexusIntent.SMS -> {
            val recipient = analysis.parameters["recipient"]?.takeIf { it.isNotBlank() } ?: "ce contact"
            "Veux-tu envoyer un SMS à \"$recipient\" ? Confirme pour que je l'envoie."
        }
        else -> "Cette action est sensible. Confirme pour continuer."
    }

    private fun chatReply(context: NexusContext): String {
        val userMessage = context.userInput.trim()
        val greeting = listOf("bonjour", "salut", "hello", "coucou", "bonsoir", "hey")
            .any { userMessage.lowercase().startsWith(it) }
        val asksIdentity = listOf("qui es-tu", "c'est quoi nexus", "tu es qui")
            .any { userMessage.lowercase().contains(it) }

        return when {
            asksIdentity ->
                "Je suis Nexus, ton assistant personnel. Pour l'instant je fonctionne en local : " +
                    "je reconnais tes intentions et je prépare les actions. Mon IA complète (Gemini) arrive à la phase suivante."
            greeting ->
                "Bonjour ! Je suis Nexus. Je comprends tes demandes locales : ouvrir une app, un rappel, " +
                    "la météo... Pose-moi quelque chose."
            else ->
                "J'ai bien reçu ton message. L'analyse IA complète arrive à la phase suivante : " +
                    "pour l'instant je gère les intentions locales (apps, rappels, météo, appels...)."
        }
    }

    private fun unavailableText(intent: NexusIntent, toolName: String): String = when (intent) {
        NexusIntent.OPEN_APP -> "Je sais ouvrir des applications, mais cet outil n'est pas encore actif ($toolName). Il arrive à la Phase H."
        NexusIntent.WEATHER -> "La météo n'est pas encore branchée ($toolName). Ça arrive à la Phase I."
        NexusIntent.REMINDER -> "Les rappels ne sont pas encore actifs ($toolName). Phase I."
        NexusIntent.CALENDAR -> "Le calendrier n'est pas encore actif ($toolName). Phase I."
        NexusIntent.SEARCH_WEB -> "La recherche web n'est pas encore branchée ($toolName). Phase I."
        NexusIntent.MEDIA -> "Le contrôle média n'est pas encore actif ($toolName). Phase I."
        NexusIntent.SYSTEM_ACTION -> "Les actions système (lampe, volume, batterie) arrivent à la Phase H ($toolName)."
        else -> "Cet outil ($toolName) n'est pas encore disponible."
    }
}
