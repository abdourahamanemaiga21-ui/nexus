package com.nexus.assistant.core.tools

import com.nexus.assistant.core.NexusAction
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.NexusTool
import com.nexus.assistant.core.ToolResult
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Phase H — rappels locaux réels (AlarmManager + notification, côté Android).
 * Aucun serveur, aucun Firebase : tout reste sur le téléphone.
 * Gateway null = indisponible en JVM.
 *
 * Le texte utilisateur est découpé en « quand » + « tâche » par [splitTask],
 * la date/heure par [ActionParsers.parseWhen] (pur JVM, horloge injectée).
 * Heure ambiguë → demande de précision ; date passée → refus honnête.
 */
class ReminderManager(
    private val scheduler: ReminderScheduler? = null,
    private val clock: Clock = Clock { System.currentTimeMillis() },
    private val zone: ZoneId = ZoneId.systemDefault(),
) : NexusTool {

    override val name: String = "ReminderManager"
    override val supportedIntents: Set<NexusIntent> = setOf(NexusIntent.REMINDER)
    override val isAvailable: Boolean get() = scheduler != null

    private var nextId: Int = 1

    override suspend fun execute(action: NexusAction): ToolResult {
        val sched = scheduler ?: return ToolResult.Unavailable(
            "$name n'est pas encore branché sur Android : action non exécutée.",
        )
        return try {
            createReminder(action, sched)
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu créer ce rappel.", e.message)
        }
    }

    private fun createReminder(action: NexusAction, sched: ReminderScheduler): ToolResult {
        val raw = action.parameters["task"]?.trim().orEmpty()
        if (raw.isEmpty()) {
            return ToolResult.InvalidInput("Que dois-je te rappeler, et quand ?")
        }

        val (task, whenText) = splitTask(raw)
        if (task.isBlank()) {
            return ToolResult.InvalidInput("Que dois-je te rappeler exactement ?")
        }
        if (whenText.isEmpty()) {
            return ToolResult.InvalidInput(
                "Pour quel moment ? Dis par exemple « à 18h » ou « dans 30 minutes ».",
            )
        }

        val now = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(clock.nowMillis()), zone)
        return when (val parsed = ActionParsers.parseWhen(whenText, now, zone)) {
            is ActionParsers.ParsedWhen.Invalid -> ToolResult.InvalidInput(parsed.reason)
            is ActionParsers.ParsedWhen.At -> {
                // Garde-fou horaire : l'instant programmé doit être strictement
                // futur. parseWhen compare en local date/time ; ici on revalide
                // en epoch (source de vérité) pour refuser une date déjà passée.
                val target = LocalDateTime.ofInstant(
                    java.time.Instant.ofEpochMilli(parsed.epochMillis),
                    zone,
                )
                if (!target.isAfter(now)) {
                    return ToolResult.InvalidInput(
                        "cette date est déjà passée. Choisis un moment à venir.",
                    )
                }
                val body = "Rappel : $task"
                val result = sched.schedule(nextId++, parsed.epochMillis, "Nexus", body)
                if (result is ToolResult.Success) {
                    ToolResult.Success("C'est noté : $task — ${parsed.described}.")
                } else {
                    result
                }
            }
        }
    }

    /**
     * Sépare la tâche du moment : « de réviser les maths à 18h » →
     * (« réviser les maths », « à 18h »). Le moment démarre au premier
     * marqueur temporel de la phrase.
     */
    internal fun splitTask(raw: String): Pair<String, String> {
        val firstIndex = firstTimeMarkerIndex(raw) ?: return raw to ""
        val task = raw.substring(0, firstIndex).trim()
            .trimEnd(',', ';', ' ', '-')
            .removePrefix("de ").removePrefix("d'").removePrefix("du ")
            .ifBlank { "" }
        return task to raw.substring(firstIndex).trim()
    }

    internal companion object {
        /** Index du premier marqueur temporel, ou null si aucun. */
        fun firstTimeMarkerIndex(raw: String): Int? {
            val markers = listOf(
                // --- Formes anglaises (Phase 9 : « in 10 minutes », « at 7pm ») ---
                Regex("(?i)\\bin\\s+\\d+\\s*(?:minutes?|mins?|hours?|hrs?|days?|weeks?)\\b"),
                Regex("(?i)\\bat\\s+\\d{1,2}\\s*(?::\\s*\\d{2})?\\s*(?:am|pm)?\\b"),
                Regex("(?i)\\b(tomorrow|tonight|noon|midnight)\\b"),
                Regex("(?i)\\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b"),
                Regex("(?i)\\bdans\\s+\\d+\\s*(?:minute|minutes|min)s?\\b"),
                Regex("(?i)\\bdans\\s+\\d+\\s*(?:heure|heures|h)\\b"),
                Regex("(?i)\\bdans\\s+\\d+\\s*(?:jour|jours|semaine|semaines)\\b"),
                Regex("(?i)\\b(?:à|a)\\s+\\d{1,2}\\s*[:h]\\s*\\d{2}\\b"),
                Regex("(?i)\\b(?:à|a)\\s+\\d{1,2}\\s*h\\b"),
                Regex("(?i)\\bdemain\\b"),
                Regex("(?i)\\bapr[èe]s[- ]?demain\\b"),
                Regex("(?i)\\b(lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)\\b"),
                Regex("(?i)\\bmidi\\b"),
                Regex("(?i)\\bminuit\\b"),
            )
            return markers.mapNotNull { it.find(raw)?.range?.first }.minOrNull()
        }
    }
}
