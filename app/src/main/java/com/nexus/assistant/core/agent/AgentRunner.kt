package com.nexus.assistant.core.agent

import com.nexus.assistant.core.ToolResult
import com.nexus.assistant.core.security.SecurityPolicy
import com.nexus.assistant.core.security.SecurityPolicy.RiskLevel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Agent autonome — exécution d'un [AgentPlan] étape par étape.
 *
 * Contrats :
 *  - chaque étape passe par [SecurityPolicy] : FORBIDDEN → refusée,
 *    CONFIRM → [confirm] (porte suspendue branchée sur la UI) doit valider ;
 *  - [onStep] est appelé avant ET après chaque étape (progression UI) ;
 *  - une étape en échec n'arrête pas le plan : l'agent continue et le
 *    rapport final le dit honnêtement ;
 *  - 100 % pur Kotlin : les outils sont injectés, testable en JVM.
 */
class AgentRunner(
    private val tools: Map<String, AgentTool>,
    private val policy: SecurityPolicy = SecurityPolicy(),
    /**
     * Porte de confirmation : la UI affiche l'action et répond oui/non.
     *
     * L'outil est transmis avec sa description : l'appelant peut ainsi
     * reconnaître la catégorie (appels, messages, pilotage de l'écran…) déjà
     * autorisée une fois, et ne plus interrompre l'utilisateur à chaque geste
     * d'un guidage vocal multi-étapes.
     */
    private val confirm: suspend (PendingStep) -> Boolean,
) {

    /** Étape soumise à confirmation : quel outil, et comment le dire. */
    data class PendingStep(val tool: String, val description: String)

    /** Un outil exécutable, identifié par son nom (vocabulaire du prompt). */
    fun interface AgentTool {
        /** Suspendu : certains outils interrogent le réseau (météo, écran). */
        suspend fun execute(arg: String): ToolResult
    }

    data class StepOutcome(
        val index: Int,
        val total: Int,
        val tool: String,
        val arg: String,
        val ok: Boolean,
        /** Message utilisateur (texte court, déjà « honnête »). */
        val message: String,
        /** true si l'étape n'a pas été exécutée (refusée/annulée). */
        val skipped: Boolean = false,
    )

    data class AgentReport(
        val goal: String,
        val outcomes: List<StepOutcome>,
        val allDone: Boolean,
    ) {
        /** Résumé parlant pour la conversation. */
        fun summary(localeFr: Boolean): String {
            val done = outcomes.count { it.ok }
            val total = outcomes.size
            return when {
                total == 0 -> if (localeFr) "Aucune action nécessaire : j'ai répondu directement." else "No actions needed: I answered directly."
                done == total -> if (localeFr) "Plan terminé : $done/$total actions réussies." else "Plan done: $done/$total actions succeeded."
                else -> if (localeFr) "Plan partiel : $done/$total actions réussies." else "Partial plan: $done/$total actions succeeded."
            }
        }
    }

    /**
     * Exécute le plan. [onStep] reçoit (avant exécution, après exécution)
     * l'état de l'étape courante pour la progression en direct.
     */
    suspend fun run(plan: AgentPlan, onStep: (StepOutcome?) -> Unit): AgentReport {
        val outcomes = mutableListOf<StepOutcome>()
        val total = plan.steps.size

        plan.steps.forEachIndexed { i, step ->
            val toolName = step.tool.lowercase().trim()
            val pending = StepOutcome(i + 1, total, toolName, step.arg, ok = false, message = "")
            onStep(pending)

            val decision = policy.classify(toolName, step.arg)
            // Journal de sécurité : toute étape (exécutée, refusée, annulée) est tracée.
            policy.logAction(toolName, step.arg, decision.level)
            val outcome = when {
                decision.level == RiskLevel.FORBIDDEN -> pending.copy(
                    skipped = true,
                    message = decision.reason,
                )

                decision.level == RiskLevel.CONFIRM &&
                    !confirm(PendingStep(toolName, actionLabel(toolName, step.arg))) -> pending.copy(
                    skipped = true,
                    message = "Action annulée par l'utilisateur.",
                )

                else -> {
                    val tool = tools[toolName]
                    when {
                        tool == null -> pending.copy(
                            message = "Outil inconnu : $toolName.",
                        )

                        else -> try {
                            val result = tool.execute(step.arg)
                            pending.copy(
                                ok = result is ToolResult.Success,
                                message = messageOf(result),
                            )
                        } catch (_: Exception) {
                            pending.copy(message = "L'étape a échoué de façon inattendue.")
                        }
                    }
                }
            }
            outcomes += outcome
            onStep(outcome)
        }

        return AgentReport(
            goal = plan.goal,
            outcomes = outcomes,
            allDone = outcomes.isNotEmpty() && outcomes.all { it.ok || it.skipped },
        )
    }

    /** Libellé lisible d'une action pour la confirmation utilisateur. */
    private fun actionLabel(tool: String, arg: String): String {
        val target = arg.take(60)
        return when (tool) {
            "call" -> "Appeler $target"
            "sms" -> "Envoyer un SMS à $target"
            "email" -> "Préparer un e-mail à $target"
            "calendar" -> "Ajouter l'événement « $target » au calendrier"
            "tap" -> "Toucher « $target » à l'écran"
            "scroll", "back", "home", "recents" -> "Interagir avec l'écran ($tool)"
            "split_screen" -> "Afficher deux applications côte à côte ($target)"
            "floating_app" -> "Ouvrir $target en fenêtre flottante"
            "install", "uninstall" -> "Installer / désinstaller : $target"
            else -> "Exécuter « $tool » : $target"
        }
    }

    private fun messageOf(result: ToolResult): String = when (result) {
        is ToolResult.Success -> result.message
        is ToolResult.Unavailable -> result.reason
        is ToolResult.PermissionRequired -> result.message
        is ToolResult.NotFound -> result.message
        is ToolResult.InvalidInput -> result.message
        is ToolResult.Cancelled -> result.message
        is ToolResult.Failure -> result.message
    }
}

/**
 * Porte de confirmation pilotable depuis la UI : [await] suspend l'agent
 * jusqu'à [resolve] (bouton Confirmer/Annuler).
 *
 * Sans réponse au bout de [timeoutMillis], l'action est annulée : une demande
 * de confirmation jamais vue (téléphone posé, notification manquée) ne doit
 * pas laisser un agent suspendu pour toujours.
 */
class ConfirmationGate(
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
) {
    private var pending: CompletableDeferred<Boolean>? = null

    suspend fun await(): Boolean {
        val gate = CompletableDeferred<Boolean>()
        pending = gate
        return try {
            withTimeoutOrNull(timeoutMillis) { gate.await() } ?: false
        } finally {
            pending = null
        }
    }

    fun resolve(accepted: Boolean) {
        pending?.complete(accepted)
    }

    val hasPending: Boolean get() = pending != null

    companion object {
        /** Délai laissé à l'utilisateur pour répondre à une confirmation. */
        const val DEFAULT_TIMEOUT_MILLIS = 120_000L
    }
}
