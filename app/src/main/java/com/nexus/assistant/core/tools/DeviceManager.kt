package com.nexus.assistant.core.tools

import com.nexus.assistant.core.NexusAction
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.NexusTool
import com.nexus.assistant.core.ToolResult

/**
 * Phase H — ouverture réelle des réglages Android (Wi-Fi, Bluetooth, son...).
 * Nexus n'active/désactive rien lui-même : Android moderne interdit ces
 * changements depuis une app normale ; on ouvre le panneau correspondant et
 * le résultat l'explique honnêtement. Testable : [SettingsLauncher] injectable,
 * null = indisponible en JVM.
 */
class DeviceManager(
    private val settings: SettingsLauncher? = null,
) : NexusTool {

    override val name: String = "DeviceManager"
    override val supportedIntents: Set<NexusIntent> =
        setOf(NexusIntent.DEVICE_SETTINGS, NexusIntent.SYSTEM_ACTION)
    override val isAvailable: Boolean get() = settings != null

    /** Clés de réglage reconnues (alignées sur IntentAnalyzer + AndroidGateways). */
    private val knownKeys = setOf(
        "wifi", "bluetooth", "network", "location", "display", "sound", "data", "app_details",
    )

    override suspend fun execute(action: NexusAction): ToolResult {
        val s = settings
            ?: return ToolResult.Unavailable("$name n'est pas branché sur Android : action non exécutée.")
        return try {
            val key = action.parameters["setting"]?.trim().orEmpty()
            when {
                key.isEmpty() ->
                    // « Ouvre les paramètres » : page de l'application Nexus elle-même.
                    s.openAppDetails()
                key in knownKeys -> s.open(key)
                else -> ToolResult.InvalidInput(
                    "Je ne connais pas ce réglage. Essaie Wi-Fi, Bluetooth, son, écran, localisation...",
                )
            }
        } catch (e: SecurityException) {
            ToolResult.PermissionRequired("Android refuse cette ouverture : permission nécessaire.", "android.permission.INTERNET")
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu ouvrir ce réglage.", e.message)
        }
    }
}
