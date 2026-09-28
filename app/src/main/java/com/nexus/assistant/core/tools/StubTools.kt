package com.nexus.assistant.core.tools

import com.nexus.assistant.core.NexusAction
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.NexusTool
import com.nexus.assistant.core.ToolResult

/**
 * Outils planifiés mais pas encore implémentés (Phase H/I et au-delà).
 * Chacun se déclare indisponible et refuse toute exécution : Nexus ne
 * prétend jamais qu'une action a été effectuée.
 */
abstract class UnavailableTool(
    override val name: String,
    override val supportedIntents: Set<NexusIntent>,
    private val phase: String,
) : NexusTool {
    override val isAvailable: Boolean = false

    override suspend fun execute(action: NexusAction): ToolResult =
        ToolResult.Unavailable(
            "$name n'est pas encore implémenté (prévu $phase) : action non exécutée."
        )
}

class AppManager : UnavailableTool(
    name = "AppManager",
    supportedIntents = setOf(NexusIntent.OPEN_APP),
    phase = "Phase H",
)

class DeviceManager : UnavailableTool(
    name = "DeviceManager",
    supportedIntents = setOf(NexusIntent.SYSTEM_ACTION),
    phase = "Phase H",
)

class WebManager : UnavailableTool(
    name = "WebManager",
    supportedIntents = setOf(NexusIntent.SEARCH_WEB, NexusIntent.WEATHER, NexusIntent.MEDIA),
    phase = "Phase I",
)

class CommunicationManager : UnavailableTool(
    name = "CommunicationManager",
    supportedIntents = setOf(NexusIntent.CALL, NexusIntent.SMS),
    phase = "Phase I",
)

class ReminderManager : UnavailableTool(
    name = "ReminderManager",
    supportedIntents = setOf(NexusIntent.REMINDER, NexusIntent.CALENDAR),
    phase = "Phase I",
)
