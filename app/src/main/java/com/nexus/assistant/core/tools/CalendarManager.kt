package com.nexus.assistant.core.tools

import com.nexus.assistant.core.NexusAction
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.NexusTool
import com.nexus.assistant.core.ToolResult
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Phase H — création d'événements via l'app Calendrier Android
 * (ACTION_INSERT côté implémentation : l'utilisateur vérifie avant
 * d'enregistrer). Nexus ne prétend jamais avoir enregistré l'événement :
 * il pré-remplit le formulaire et le dit honnêtement.
 * Gateway null = indisponible en JVM.
 */
class CalendarManager(
    private val launcher: CalendarLauncher? = null,
    private val clock: Clock = Clock { System.currentTimeMillis() },
    private val zone: ZoneId = ZoneId.systemDefault(),
) : NexusTool {

    override val name: String = "CalendarManager"
    override val supportedIntents: Set<NexusIntent> = setOf(NexusIntent.CALENDAR)
    override val isAvailable: Boolean get() = launcher != null

    override suspend fun execute(action: NexusAction): ToolResult {
        val l = launcher ?: return ToolResult.Unavailable(
            "$name n'est pas encore branché sur Android : action non exécutée.",
        )
        return try {
            createEvent(action, l)
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu préparer cet événement.", e.message)
        }
    }

    private fun createEvent(action: NexusAction, l: CalendarLauncher): ToolResult {
        val raw = action.parameters["event"]?.trim()
            ?: action.parameters["task"]?.trim()
            ?: action.parameters["raw"]?.trim().orEmpty()
        if (raw.isEmpty()) {
            return ToolResult.InvalidInput("Quel événement veux-tu ajouter, et quand ?")
        }

        val (title, whenText) = splitEvent(raw)
        if (title.isBlank()) {
            return ToolResult.InvalidInput("Quel est le titre de l'événement ?")
        }
        if (whenText.isEmpty()) {
            return ToolResult.InvalidInput(
                "Pour quel moment ? Dis par exemple « demain à 15h » ou « mardi à 10h ».",
            )
        }

        val now = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(clock.nowMillis()), zone)
        return when (val parsed = ActionParsers.parseWhen(whenText, now, zone)) {
            is ActionParsers.ParsedWhen.Invalid -> ToolResult.InvalidInput(parsed.reason)
            is ActionParsers.ParsedWhen.At -> {
                val durationMinutes = ActionParsers.parseDurationMinutes(whenText)
                val endMillis = parsed.epochMillis + durationMinutes * 60_000
                val result = l.insert(parsed.epochMillis, endMillis, title, null, null)
                if (result is ToolResult.Success) {
                    ToolResult.Success(
                        "J'ai préparé « $title » pour ${parsed.described}. Vérifie et enregistre-le dans ton calendrier.",
                    )
                } else {
                    result
                }
            }
        }
    }

    /**
     * Sépare le titre du moment : « cours de maths demain à 15h » →
     * (« cours de maths », « demain à 15h »). Même logique de marqueurs
     * temporels que [ReminderManager].
     */
    internal fun splitEvent(raw: String): Pair<String, String> {
        val firstIndex = ReminderManager.firstTimeMarkerIndex(raw) ?: return raw to ""
        val title = raw.substring(0, firstIndex).trim()
            .trimEnd(',', ';', ' ', '-', ':')
            .ifBlank { "" }
        return title to raw.substring(firstIndex).trim()
    }
}
