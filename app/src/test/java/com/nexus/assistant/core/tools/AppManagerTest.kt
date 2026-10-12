package com.nexus.assistant.core.tools

import com.nexus.assistant.core.NexusAction
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.ToolResult
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Phase H — tests JVM purs d'AppManager (gateways factices, zéro Android).
 */
class AppManagerTest {

    /** AppLauncher factice : apps « installées » programmées, lancements enregistrés. */
    private class FakeLauncher(
        private val apps: Map<String, String> = emptyMap(),
        private val launchResult: ToolResult? = null,
    ) : AppLauncher {
        val launched = mutableListOf<String>()

        override fun resolve(query: String): AppLauncher.Resolved {
            val wanted = ActionParsers.normalizeName(query)
            apps.entries.firstOrNull { ActionParsers.normalizeName(it.value) == wanted }
                ?.let { return AppLauncher.Resolved.Found(it.key, it.value) }
            apps.entries.firstOrNull { ActionParsers.normalizeName(it.value).contains(wanted) }
                ?.let { return AppLauncher.Resolved.Found(it.key, it.value) }
            return AppLauncher.Resolved.NotFound
        }

        override fun launch(target: String): ToolResult {
            launched += target
            return launchResult ?: ToolResult.Success("J'ai lancé l'application.")
        }
    }

    /** Passerelle factice qui répond « ambigu » : deux apps impossibles à trancher. */
    private class AmbiguousLauncher(private val candidates: List<String>) : AppLauncher {
        var launched: String? = null

        override fun resolve(query: String): AppLauncher.Resolved =
            AppLauncher.Resolved.Ambiguous(candidates)

        override fun launch(target: String): ToolResult {
            launched = target
            return ToolResult.Success("lancé")
        }
    }

    private fun tool(launcher: AppLauncher?) = AppManager(launcher)

    private fun exec(t: AppManager, intent: NexusIntent, params: Map<String, String>): ToolResult =
        runBlocking { t.execute(NexusAction(intent, t.name, params)) }

    @Test
    fun `sans gateway l outil est indisponible sans simuler`(): Unit = runBlocking {
        val result = exec(tool(null), NexusIntent.OPEN_APP, mapOf("appName" to "WhatsApp"))
        assertIs<ToolResult.Unavailable>(result)
    }

    @Test
    fun `application trouvee est lancee avec le bon package`() {
        val fake = FakeLauncher(mapOf("com.whatsapp" to "WhatsApp"))
        val result = exec(tool(fake), NexusIntent.OPEN_APP, mapOf("appName" to "WhatsApp"))
        assertIs<ToolResult.Success>(result)
        assertEquals(listOf("com.whatsapp"), fake.launched)
    }

    @Test
    fun `application introuvable produit NOT_FOUND avec message clair`() {
        val result = exec(tool(FakeLauncher()), NexusIntent.OPEN_APP, mapOf("appName" to "TrucInexistant"))
        assertIs<ToolResult.NotFound>(result)
        assertTrue(result.message.contains("pas trouvé"))
    }

    @Test
    fun `nom vide produit INVALID_INPUT`() {
        val result = exec(tool(FakeLauncher()), NexusIntent.OPEN_APP, mapOf("appName" to ""))
        assertIs<ToolResult.InvalidInput>(result)
    }

    @Test
    fun `plusieurs apps proches demandent une precision sans rien lancer`() {
        val fake = AmbiguousLauncher(listOf("WhatsApp", "WhatsApp Business"))
        val result = exec(tool(fake), NexusIntent.OPEN_APP, mapOf("appName" to "whatsapp"))
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(result.message.contains("WhatsApp"))
        assertTrue(result.message.contains("WhatsApp Business"))
        assertEquals(null, fake.launched)
    }

    @Test
    fun `URL sans schema recoit https`() {
        val fake = FakeLauncher()
        exec(tool(fake), NexusIntent.OPEN_URL, mapOf("url" to "example.org"))
        assertEquals(listOf("https://example.org"), fake.launched)
    }

    @Test
    fun `URL non web refusee sans launch`() {
        val fake = FakeLauncher()
        val result = exec(tool(fake), NexusIntent.OPEN_URL, mapOf("url" to "ftp://example.org"))
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(fake.launched.isEmpty())
    }
}
