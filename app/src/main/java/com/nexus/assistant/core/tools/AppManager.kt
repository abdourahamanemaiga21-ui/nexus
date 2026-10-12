package com.nexus.assistant.core.tools

import com.nexus.assistant.core.NexusAction
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.NexusTool
import com.nexus.assistant.core.ToolResult

/**
 * Phase H — ouverture réelle d'applications et d'URLs.
 * Gateway injectable (PackageManager côté Android, fake en tests JVM) ;
 * null = indisponible en JVM. Toutes les erreurs deviennent des ToolResult.
 */
class AppManager(private val launcher: AppLauncher? = null) : NexusTool {

    override val name: String = "AppManager"
    override val supportedIntents: Set<NexusIntent> =
        setOf(NexusIntent.OPEN_APP, NexusIntent.OPEN_URL)
    override val isAvailable: Boolean get() = launcher != null

    override suspend fun execute(action: NexusAction): ToolResult {
        val l = launcher
            ?: return ToolResult.Unavailable("$name n'est pas branché sur Android : action non exécutée.")
        return try {
            when (action.intent) {
                NexusIntent.OPEN_APP -> openApp(l, action.parameters["appName"].orEmpty())
                NexusIntent.OPEN_URL -> openUrl(l, action.parameters["url"].orEmpty())
                else -> ToolResult.Failure("Je ne sais pas faire cette action.")
            }
        } catch (e: SecurityException) {
            ToolResult.PermissionRequired("Android refuse cette ouverture : permission nécessaire.", "android.permission.INTERNET")
        } catch (e: IllegalArgumentException) {
            ToolResult.Failure("Cette application ne peut pas être ouverte depuis Nexus.")
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu ouvrir ça.", e.message)
        }
    }

    private fun openApp(l: AppLauncher, appName: String): ToolResult {
        if (appName.isBlank()) {
            return ToolResult.InvalidInput("Quelle application veux-tu que j'ouvre ?")
        }
        return when (val resolved = l.resolve(appName)) {
            is AppLauncher.Resolved.Found -> l.launch(resolved.packageName)
            // Plusieurs apps proches : on demande laquelle plutôt que d'échouer.
            is AppLauncher.Resolved.Ambiguous ->
                ToolResult.InvalidInput(AppSearch.clarificationMessage(resolved.candidates))
            is AppLauncher.Resolved.NotFound ->
                ToolResult.NotFound(
                    "Nexus n'a pas trouvé cette application sur ton téléphone. " +
                        "Dis-moi son nom exact tel qu'il apparaît dans ton lanceur.",
                )
            is AppLauncher.Resolved.Error ->
                ToolResult.Failure("Je n'ai pas pu chercher cette application.", resolved.message)
        }
    }

    private fun openUrl(l: AppLauncher, rawUrl: String): ToolResult {
        val url = rawUrl.trim()
        if (url.isBlank()) {
            return ToolResult.InvalidInput("Quelle page veux-tu que j'ouvre ?")
        }
        val withScheme = if (!Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(url)) "https://$url" else url
        if (!withScheme.startsWith("http://") && !withScheme.startsWith("https://")) {
            return ToolResult.InvalidInput("Cette adresse ne me semble pas valide.")
        }
        return l.launch(withScheme)
    }
}
