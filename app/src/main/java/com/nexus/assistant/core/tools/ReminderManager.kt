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
    /** Horloge native : alarme réelle programmée dans l'app Horloge. */
    private val nativeClock: NativeClockGateway? = null,
    /** Agenda : utilisé pour les rappels que l'Horloge ne sait pas viser (>24 h). */
    private val calendar: CalendarStore? = null,
) : NexusTool {

    override val name: String = "ReminderManager"
    override val supportedIntents: Set<NexusIntent> = setOf(NexusIntent.REMINDER)
    override val isAvailable: Boolean get() = scheduler != null || nativeClock != null || calendar != null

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
                // Rappel réel : alarme Horloge (≤ 24 h), sinon événement de
                // calendrier avec rappel Android, sinon notification locale.
                val plan = ReminderPlanner.plan(parsed.epochMillis, task, clock.nowMillis(), zone)
                val programmed = program(plan, sched)
                return when {
                    programmed is ToolResult.Success -> ToolResult.Success(
                        ReminderPlanner.announce(plan, parsed.described),
                    )
                    // Un refus net (permission, agenda absent) est dit tel quel :
                    // pas de repli silencieux qui changerait le sens du rappel.
                    programmed is ToolResult.PermissionRequired -> programmed
                    else -> replan(plan, sched, parsed.epochMillis, task)
                }
            }
        }
    }

    /**
     * Programme le plan choisi. Le repli suivant n'est tenté que si la
     * capacité visée est réellement indisponible (jamais si elle refuse).
     */
    private fun program(plan: ReminderPlanner.Plan, sched: ReminderScheduler): ToolResult =
        when (plan) {
            is ReminderPlanner.Plan.ClockAlarm -> nativeClock?.setAlarm(
                plan.hour,
                plan.minute,
                plan.label,
            ) ?: ToolResult.Unavailable("Aucune application Horloge disponible.")
            is ReminderPlanner.Plan.CalendarEvent -> {
                val store = calendar
                if (store == null || !store.canWrite()) {
                    ToolResult.Unavailable("Aucun agenda inscriptible disponible.")
                } else {
                    store.create(
                        plan.startMillis,
                        plan.endMillis,
                        plan.title,
                        description = "Rappel demandé à Nexus.",
                        reminderMinutes = 0,
                    )
                }
            }
            is ReminderPlanner.Plan.AppNotification ->
                sched.schedule(nextId++, plan.atMillis, plan.title, plan.body)
        }

    /**
     * Repli honnête quand la capacité native manque (pas de sortie Horloge,
     * pas d'agenda) : notification locale de Nexus à l'heure demandée.
     */
    private fun replan(
        plan: ReminderPlanner.Plan,
        sched: ReminderScheduler,
        targetMillis: Long,
        task: String,
    ): ToolResult = when (plan) {
        is ReminderPlanner.Plan.ClockAlarm -> {
            // Horloge absente : pour un rappel court, une alarme système Nexus
            // reste exacte à la minute — mieux qu'un rappel perdu.
            val result = sched.schedule(nextId++, targetMillis, "Nexus", "Rappel : $task")
            if (result is ToolResult.Success) {
                ToolResult.Success(
                    "C'est noté : $task. Pas d'application Horloge sur ce téléphone : c'est Nexus " +
                        "qui te préviendra, avec sa propre notification.",
                )
            } else {
                result
            }
        }
        // Reste : notification locale explicite, annoncée comme telle.
        is ReminderPlanner.Plan.CalendarEvent -> replan(
            ReminderPlanner.Plan.AppNotification(targetMillis, "Nexus", "Rappel : $task"),
            sched,
            targetMillis,
            task,
        )
        is ReminderPlanner.Plan.AppNotification -> {
            val result = sched.schedule(nextId++, plan.atMillis, plan.title, plan.body)
            if (result is ToolResult.Success) {
                ToolResult.Success(ReminderPlanner.announce(plan, "à l'heure demandée"))
            } else {
                result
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
