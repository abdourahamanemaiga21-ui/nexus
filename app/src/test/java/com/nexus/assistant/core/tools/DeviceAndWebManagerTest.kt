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
 * Phase H — tests JVM de DeviceManager (réglages) et WebManager (web).
 */
class DeviceAndWebManagerTest {

    // --- DeviceManager -----------------------------------------------------

    /** SettingsLauncher factice : clés ouvertes enregistrées, résultat programmé. */
    private class FakeSettings(
        private val result: ToolResult = ToolResult.Success("J'ai ouvert le réglage demandé."),
    ) : SettingsLauncher {
        val opened = mutableListOf<String>()
        var appDetailsOpened = false

        override fun open(key: String): ToolResult {
            opened += key
            return result
        }

        override fun openAppDetails(): ToolResult {
            appDetailsOpened = true
            return result
        }
    }

    private suspend fun DeviceManager.exec(intent: NexusIntent, params: Map<String, String>): ToolResult =
        execute(NexusAction(intent, name, params))

    @Test
    fun `sans gateway DeviceManager est indisponible`(): Unit = runBlocking {
        val result = DeviceManager(null).exec(NexusIntent.DEVICE_SETTINGS, mapOf("setting" to "wifi"))
        assertIs<ToolResult.Unavailable>(result)
    }

    @Test
    fun `wifi ouvre la bonne action Settings`(): Unit = runBlocking {
        val fake = FakeSettings()
        val result = DeviceManager(fake).exec(NexusIntent.DEVICE_SETTINGS, mapOf("setting" to "wifi"))
        assertIs<ToolResult.Success>(result)
        assertEquals(listOf("wifi"), fake.opened)
    }

    @Test
    fun `bluetooth son ecran localisation sont routes`(): Unit = runBlocking {
        listOf("bluetooth", "sound", "display", "location").forEach { key ->
            val fake = FakeSettings()
            DeviceManager(fake).exec(NexusIntent.DEVICE_SETTINGS, mapOf("setting" to key))
            assertEquals(listOf(key), fake.opened, "clé $key")
        }
    }

    @Test
    fun `reglage inconnu produit INVALID_INPUT sans ouverture`(): Unit = runBlocking {
        val fake = FakeSettings()
        val result = DeviceManager(fake).exec(NexusIntent.DEVICE_SETTINGS, mapOf("setting" to "hyperdrive"))
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(fake.opened.isEmpty() && !fake.appDetailsOpened)
    }

    @Test
    fun `sans cle precise ouvre la page de l application`(): Unit = runBlocking {
        val fake = FakeSettings()
        DeviceManager(fake).exec(NexusIntent.DEVICE_SETTINGS, emptyMap())
        assertTrue(fake.appDetailsOpened)
    }

    @Test
    fun `security exception devient PermissionRequired`(): Unit = runBlocking {
        val refusing = object : SettingsLauncher {
            override fun open(key: String): ToolResult = throw SecurityException("refus")
            override fun openAppDetails(): ToolResult = throw SecurityException("refus")
        }
        val result = DeviceManager(refusing).exec(NexusIntent.DEVICE_SETTINGS, mapOf("setting" to "wifi"))
        assertIs<ToolResult.PermissionRequired>(result)
    }

    // --- WebManager -------------------------------------------------------------

    /** BrowserLauncher factice : URLs ouvertes enregistrées. */
    private class FakeBrowser : BrowserLauncher {
        val urls = mutableListOf<String>()
        override fun openUrl(url: String): ToolResult {
            urls += url
            return ToolResult.Success("J'ai ouvert la page dans ton navigateur.")
        }
    }

    private suspend fun WebManager.exec(intent: NexusIntent, params: Map<String, String>): ToolResult =
        execute(NexusAction(intent, name, params))

    @Test
    fun `sans gateway WebManager est indisponible`(): Unit = runBlocking {
        val result = WebManager(null).exec(NexusIntent.SEARCH_WEB, mapOf("query" to "test"))
        assertIs<ToolResult.Unavailable>(result)
    }

    @Test
    fun `recherche web produit une URL Google encodee`(): Unit = runBlocking {
        val fake = FakeBrowser()
        val result = WebManager(fake).exec(NexusIntent.SEARCH_WEB, mapOf("query" to "nombres complexes"))
        assertIs<ToolResult.Success>(result)
        assertEquals(listOf("https://www.google.com/search?q=nombres+complexes"), fake.urls)
    }

    @Test
    fun `recherche avec caracteres speciaux est encodee UTF-8`(): Unit = runBlocking {
        val fake = FakeBrowser()
        WebManager(fake).exec(NexusIntent.SEARCH_WEB, mapOf("query" to "théorème de Pythagore & suite"))
        val url = fake.urls.single()
        assertTrue(url.startsWith("https://www.google.com/search?q="))
        assertTrue(!url.contains(" ") && !url.contains("&s"))
    }

    @Test
    fun `recherche vide produit INVALID_INPUT sans ouverture`(): Unit = runBlocking {
        val fake = FakeBrowser()
        val result = WebManager(fake).exec(NexusIntent.SEARCH_WEB, mapOf("query" to ""))
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(fake.urls.isEmpty())
    }

    @Test
    fun `URL sans schema recoit https`(): Unit = runBlocking {
        val fake = FakeBrowser()
        WebManager(fake).exec(NexusIntent.OPEN_URL, mapOf("url" to "example.org/page"))
        assertEquals(listOf("https://example.org/page"), fake.urls)
    }

    @Test
    fun `URL invalide refusee sans ouverture`(): Unit = runBlocking {
        val fake = FakeBrowser()
        val result = WebManager(fake).exec(NexusIntent.OPEN_URL, mapOf("url" to "javascript:alert(1)"))
        assertIs<ToolResult.InvalidInput>(result)
        assertTrue(fake.urls.isEmpty())
    }

    @Test
    fun `WEATHER reste honnetement indisponible`(): Unit = runBlocking {
        val result = WebManager(FakeBrowser()).exec(NexusIntent.WEATHER, emptyMap())
        assertIs<ToolResult.Unavailable>(result)
    }
}
