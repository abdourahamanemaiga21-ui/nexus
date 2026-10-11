package com.nexus.assistant.core.tools

import com.nexus.assistant.core.NexusAction
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.NexusTool
import com.nexus.assistant.core.ToolResult

/**
 * Phase H — recherche web et ouverture d'URL via le navigateur Android.
 * Pas de WebView intégré : ACTION_VIEW vers un navigateur disponible.
 * L'encodage des requêtes est fait ici (pur JVM, testable) ; l'effet Android
 * est délégué à [BrowserLauncher]. Gateway null = indisponible en JVM.
 * La météo (WEATHER) reste hors Phase H : intention non actionnable ici.
 */
class WebManager(
    private val browser: BrowserLauncher? = null,
) : NexusTool {

    override val name: String = "WebManager"
    // WEATHER reste routé ici mais honnêtement indisponible en Phase H.
    override val supportedIntents: Set<NexusIntent> =
        setOf(NexusIntent.SEARCH_WEB, NexusIntent.OPEN_URL, NexusIntent.WEATHER)
    override val isAvailable: Boolean get() = browser != null

    override suspend fun execute(action: NexusAction): ToolResult {
        val b = browser
            ?: return ToolResult.Unavailable("$name n'est pas branché sur Android : action non exécutée.")
        return try {
            when (action.intent) {
                NexusIntent.WEATHER ->
                    // Pas de fournisseur météo en Phase H : on le dit, jamais simulé.
                    ToolResult.Unavailable("La météo n'est pas encore disponible sur Nexus.")
                NexusIntent.SEARCH_WEB -> search(b, action)
                NexusIntent.OPEN_URL -> open(b, action)
                else -> ToolResult.Failure("Je ne sais pas faire cette action.")
            }
        } catch (e: SecurityException) {
            ToolResult.PermissionRequired("Android refuse cette ouverture : permission nécessaire.", "android.permission.INTERNET")
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu ouvrir ça.", e.message)
        }
    }

    private fun search(b: BrowserLauncher, action: NexusAction): ToolResult {
        val query = action.parameters["query"].orEmpty().trim()
        if (query.isEmpty()) {
            return ToolResult.InvalidInput("Que veux-tu que je cherche ?")
        }
        return b.openUrl(searchUrl(query))
    }

    private fun open(b: BrowserLauncher, action: NexusAction): ToolResult {
        val url = action.parameters["url"].orEmpty().trim()
        val normalized = normalizeUrl(url)
            ?: return ToolResult.InvalidInput("Cette adresse ne me semble pas valide.")
        return b.openUrl(normalized)
    }

    /** URL de recherche Google, requête correctement encodée (UTF-8). */
    internal fun searchUrl(query: String): String {
        val encoded = java.net.URLEncoder.encode(query, Charsets.UTF_8.name())
        return "https://www.google.com/search?q=$encoded"
    }

    /**
     * Ajoute https:// si aucun schéma, refuse tout schéma non web (et le
     * schéma vide type « javascript: ») : un texte sans hôte pointé n'est
     * jamais ouvert.
     */
    internal fun normalizeUrl(raw: String): String? {
        val url = raw.trim()
        if (url.isEmpty()) return null
        val withScheme =
            if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(url)) url else "https://$url"
        if (!withScheme.startsWith("http://") && !withScheme.startsWith("https://")) return null
        // Un vrai site a un hôte avec un point (« example.org ») : refuse
        // « https://alert(1) » ou tout autre texte sans domaine.
        val host = withScheme.removePrefix("https://").removePrefix("http://").substringBefore('/')
        if (!host.contains('.')) return null
        return withScheme
    }
}
