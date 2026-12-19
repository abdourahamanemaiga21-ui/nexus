package com.nexus.assistant.core.tools

import com.nexus.assistant.core.NexusAction
import com.nexus.assistant.core.NexusIntent
import com.nexus.assistant.core.NexusTool
import com.nexus.assistant.core.ToolResult
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Calendrier Android — LECTURE et ÉCRITURE par CalendarContract.
 *
 * Deux passerelles, jamais devinées :
 *  - [store] ([CalendarStore]) : lecture des événements d'une période et
 *    création directe de l'événement, sans formulaire ;
 *  - [launcher] ([CalendarLauncher]) : repli ACTION_INSERT, quand l'écriture
 *    directe n'est pas possible (aucun agenda inscriptible, permission
 *    d'écriture refusée). L'utilisateur vérifie alors lui-même.
 *
 * Dans tous les cas, Nexus n'annonce que ce qui a réellement eu lieu : un
 * événement directement écrit est dit « ajouté », un formulaire pré-rempli est
 * dit « préparé, à enregistrer ».
 *
 * 100 % testable en JVM : [Clock], [ZoneId] et les passerelles sont injectés.
 */
class CalendarManager(
    private val launcher: CalendarLauncher? = null,
    private val clock: Clock = Clock { System.currentTimeMillis() },
    private val zone: ZoneId = ZoneId.systemDefault(),
    /** Lecture + écriture directes CalendarContract (null = non branché). */
    private val store: CalendarStore? = null,
) : NexusTool {

    override val name: String = "CalendarManager"
    override val supportedIntents: Set<NexusIntent> = setOf(NexusIntent.CALENDAR)
    override val isAvailable: Boolean get() = store != null || launcher != null

    override suspend fun execute(action: NexusAction): ToolResult {
        // Lecture d'agenda (« qu'est-ce que j'ai demain ? ») : paramètre
        // « mode » = read, ou question explicite dans « query ».
        val readQuestion = action.parameters["query"]?.trim().orEmpty()
        if (action.parameters["mode"]?.equals("read", true) == true || readQuestion.isNotEmpty()) {
            return readAgenda(readQuestion)
        }
        val l = launcher
        if (store == null && l == null) {
            return ToolResult.Unavailable(
                "$name n'est pas encore branché sur Android : action non exécutée.",
            )
        }
        return try {
            createEvent(action, l)
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu préparer cet événement.", e.message)
        }
    }

    // --- Lecture ---------------------------------------------------------------------

    /**
     * Lit les événements d'une période décrite en langage naturel
     * (« demain », « aujourd'hui », « cette semaine », « vendredi »).
     * Sans indication, la journée en cours.
     */
    fun readAgenda(question: String, fr: Boolean = true): ToolResult {
        val s = store ?: return ToolResult.Unavailable(
            "La lecture du calendrier n'est pas disponible sur cet appareil.",
        )
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock.nowMillis()), zone)
        val (from, to, label) = AgendaWindow.resolve(question, now, zone)
        return when (val read = s.read(from, to, 50)) {
            CalendarStore.Read.PermissionMissing -> ToolResult.PermissionRequired(
                if (fr) "Pour lire ton agenda, autorise l'accès au calendrier."
                else "To read your calendar, allow calendar access.",
                "android.permission.READ_CALENDAR",
            )
            is CalendarStore.Read.Unavailable -> ToolResult.Unavailable(read.reason)
            is CalendarStore.Read.Error -> ToolResult.Failure(
                if (fr) "Je n'ai pas pu lire ton agenda." else "I couldn't read your calendar.",
                read.message,
            )
            is CalendarStore.Read.Ok -> if (read.entries.isEmpty()) {
                ToolResult.Success(
                    if (fr) "Rien de prévu $label : ton agenda est libre."
                    else "Nothing scheduled $label: your calendar is clear.",
                )
            } else {
                ToolResult.Success(AgendaWindow.describe(read.entries, label, zone, fr))
            }
        }
    }

    // --- Création ---------------------------------------------------------------------

    private fun createEvent(action: NexusAction, launcher: CalendarLauncher?): ToolResult {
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

        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock.nowMillis()), zone)
        return when (val parsed = ActionParsers.parseWhen(whenText, now, zone)) {
            is ActionParsers.ParsedWhen.Invalid -> ToolResult.InvalidInput(parsed.reason)
            is ActionParsers.ParsedWhen.At -> {
                val durationMinutes = ActionParsers.parseDurationMinutes(whenText)
                val endMillis = parsed.epochMillis + durationMinutes * 60_000

                // 1) Écriture directe CalendarContract quand elle est possible :
                //    l'événement existe réellement, avec une notification Android.
                val s = store
                if (s != null && s.canWrite()) {
                    when (val created = s.create(parsed.epochMillis, endMillis, title)) {
                        is ToolResult.Success -> return ToolResult.Success(
                            "« $title » est ajouté à ton calendrier pour ${parsed.described}.",
                        )
                        // Permission/agenda manquant : on le dit tel quel, sans
                        // retomber sur un formulaire qui échouerait pareil.
                        is ToolResult.PermissionRequired,
                        is ToolResult.Unavailable,
                        -> return created
                        else -> Unit // autre échec : repli sur le formulaire
                    }
                }

                // 2) Repli honnête : formulaire natif pré-rempli.
                val l = launcher ?: return ToolResult.Unavailable(
                    "Aucun agenda inscriptible n'est configuré sur ce téléphone.",
                )
                val result = l.insert(parsed.epochMillis, endMillis, title, null, null)
                return if (result is ToolResult.Success) {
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

/**
 * Fenêtre temporelle d'une question d'agenda : « aujourd'hui », « demain »,
 * « cette semaine », un jour nommé, ou rien (aujourd'hui par défaut).
 * Pur Kotlin, testable en JVM : aucune dépendance Android.
 */
object AgendaWindow {

    /** Bornes de la période demandée : début inclus, fin exclue. */
    fun resolve(
        question: String,
        now: LocalDateTime,
        zone: ZoneId,
    ): Triple<Long, Long, String> {
        val text = question.lowercase()
        val today = now.toLocalDate()

        val (from, to, label) = when {
            Regex("""\bapr[èe]s[- ]?demain\b""").containsMatchIn(text) ->
                Triple(today.plusDays(2), today.plusDays(3), "après-demain")
            Regex("""\bdemain\b|\btomorrow\b""").containsMatchIn(text) ->
                Triple(today.plusDays(1), today.plusDays(2), "demain")
            Regex("""\bsemaine\b|\bweek\b""").containsMatchIn(text) ->
                Triple(today, today.plusDays(7), "cette semaine")
            Regex("""\bmois\b|\bmonth\b""").containsMatchIn(text) ->
                Triple(today, today.plusDays(31), "ce mois-ci")
            else -> {
                val weekday = WEEKDAYS.entries.firstOrNull { (name, _) ->
                    Regex("""\b$name\b""").containsMatchIn(text)
                }
                if (weekday == null) {
                    Triple(today, today.plusDays(1), "aujourd'hui")
                } else {
                    var day = today
                    while (day.dayOfWeek != weekday.value) day = day.plusDays(1)
                    Triple(day, day.plusDays(1), "le ${day.dayOfMonth}/${day.monthValue}")
                }
            }
        }
        return Triple(
            from.atStartOfDay(zone).toInstant().toEpochMilli(),
            to.atStartOfDay(zone).toInstant().toEpochMilli(),
            label,
        )
    }

    /** Phrase de réponse : heure locale + titre, dans l'ordre chronologique. */
    fun describe(
        entries: List<CalendarEntry>,
        label: String,
        zone: ZoneId,
        fr: Boolean = true,
    ): String {
        val lines = entries.map { entry ->
            val start = LocalDateTime.ofInstant(Instant.ofEpochMilli(entry.startMillis), zone)
            val time = if (start.hour == 0 && start.minute == 0) {
                if (fr) "toute la journée" else "all day"
            } else {
                "${start.hour}h${start.minute.toString().padStart(2, '0')}"
            }
            val place = entry.location?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
            "$time — ${entry.title}$place"
        }
        if (entries.isEmpty()) {
            return if (fr) {
                "Rien de prévu $label : ton agenda est libre."
            } else {
                "Nothing scheduled $label: your calendar is clear."
            }
        }
        val header = if (fr) {
            "Ton agenda $label (${entries.size} événement${if (entries.size > 1) "s" else ""}) :"
        } else {
            "Your calendar $label (${entries.size} event${if (entries.size > 1) "s" else ""}):"
        }
        return (listOf(header) + lines).joinToString("\n")
    }

    private val WEEKDAYS: Map<String, java.time.DayOfWeek> = mapOf(
        "lundi" to java.time.DayOfWeek.MONDAY,
        "mardi" to java.time.DayOfWeek.TUESDAY,
        "mercredi" to java.time.DayOfWeek.WEDNESDAY,
        "jeudi" to java.time.DayOfWeek.THURSDAY,
        "vendredi" to java.time.DayOfWeek.FRIDAY,
        "samedi" to java.time.DayOfWeek.SATURDAY,
        "dimanche" to java.time.DayOfWeek.SUNDAY,
        "monday" to java.time.DayOfWeek.MONDAY,
        "tuesday" to java.time.DayOfWeek.TUESDAY,
        "wednesday" to java.time.DayOfWeek.WEDNESDAY,
        "thursday" to java.time.DayOfWeek.THURSDAY,
        "friday" to java.time.DayOfWeek.FRIDAY,
        "saturday" to java.time.DayOfWeek.SATURDAY,
        "sunday" to java.time.DayOfWeek.SUNDAY,
    )
}
