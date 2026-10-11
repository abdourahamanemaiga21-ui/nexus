package com.nexus.assistant.core.tools

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.text.Normalizer

/**
 * Parseurs purs (zéro dépendance Android) des paramètres Phase H.
 * Ils transforment le langage naturel borné (« dans 30 minutes », « demain
 * à 8h », « mardi à 15h »...) en données typées, ou en résultat d'entrée
 * invalide quand c'est ambigu. Horloge injectée par [parseWhen] : tests
 * déterministes.
 *
 * Règles : si l'heure est ambiguë, on demande une précision plutôt que de
 * deviner ; une date/heure passée est refusée, jamais silencieusement
 * repoussée au lendemain.
 */
object ActionParsers {

    /** Résultat d'un parsing de date/heure : valeur typée ou raison d'échec. */
    sealed interface ParsedWhen {
        data class At(val epochMillis: Long, val described: String) : ParsedWhen
        data class Invalid(val reason: String) : ParsedWhen
    }

    // --- Expressions relatives ------------------------------------------------

    private val relativeMinutes = Regex("""(?i)dans\s+(\d{1,3})\s*(?:minute|minutes|min)s?\b""")
    private val relativeHours = Regex("""(?i)dans\s+(\d{1,2})\s*(?:heure|heures|h)\b""")
    private val relativeDays = Regex("""(?i)dans\s+(\d{1,2})\s*(?:jour|jours)\b""")
    private val relativeWeeks = Regex("""(?i)dans\s+(\d{1,2})\s*(?:semaine|semaines)\b""")
    private val demain = Regex("""(?i)\bdemain\b""")
    private val apresDemain = Regex("""(?i)\bapr[èe]s[- ]?demain\b""")
    private val midi = Regex("""(?i)\bmidi\b""")
    private val minuit = Regex("""(?i)\bminuit\b""")
    private val duSoir = Regex("""(?i)\bdu\s+soir\b""")
    private val weekdayRegex = Regex("""(?i)\b(lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)\b""")

    private val weekdays: Map<String, java.time.DayOfWeek> = mapOf(
        "lundi" to java.time.DayOfWeek.MONDAY,
        "mardi" to java.time.DayOfWeek.TUESDAY,
        "mercredi" to java.time.DayOfWeek.WEDNESDAY,
        "jeudi" to java.time.DayOfWeek.THURSDAY,
        "vendredi" to java.time.DayOfWeek.FRIDAY,
        "samedi" to java.time.DayOfWeek.SATURDAY,
        "dimanche" to java.time.DayOfWeek.SUNDAY,
    )

    /** 18h30 / 18:30, puis 18h, 9 h... (le premier motif gagnant est retenu). */
    private val timePatterns: List<Regex> = listOf(
        Regex("""(?i)\b(\d{1,2})\s*[:h]\s*(\d{2})\b"""),
        Regex("""(?i)\b(\d{1,2})\s*h\b"""),
    )

    private const val MAX_DAYS_AHEAD = 366L

    /**
     * Parse une expression « quand » depuis un texte libre. [now] est injecté
     * (horloge réelle côté Android, horloge fixe en tests), [zone] est le
     * fuseau cible. Retourne [ParsedWhen.Invalid] si rien n'est exploitable
     * ou si la cible est déjà passée.
     */
    fun parseWhen(text: String, now: LocalDateTime, zone: ZoneId): ParsedWhen {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return ParsedWhen.Invalid("aucune date ni heure détectée.")
        }
        parseRelative(trimmed, now, zone)?.let { return it }
        parseDayAndTime(trimmed, now, zone)?.let { return it }
        parseTimeOnly(trimmed, now, zone)?.let { return it }
        return ParsedWhen.Invalid(
            "je n'ai pas compris la date ou l'heure. Dis par exemple « à 18h », « dans 30 minutes » ou « demain à 8h ».",
        )
    }

    // --- Délais relatifs ---------------------------------------------------------

    private fun parseRelative(text: String, now: LocalDateTime, zone: ZoneId): ParsedWhen? {
        relativeMinutes.find(text)?.let { m ->
            val minutes = m.groupValues[1].toLongOrNull() ?: return invalidRelative()
            if (minutes !in 1..60 * 24 * 7) return invalidRelative()
            return at(now.plusMinutes(minutes), zone, "dans $minutes minute${plural(minutes)}")
        }
        relativeHours.find(text)?.let { m ->
            val hours = m.groupValues[1].toLongOrNull() ?: return invalidRelative()
            if (hours !in 1..24 * 7) return invalidRelative()
            return at(now.plusHours(hours), zone, "dans $hours heure${plural(hours)}")
        }
        relativeDays.find(text)?.let { m ->
            val days = m.groupValues[1].toLongOrNull() ?: return invalidRelative()
            if (days !in 1..MAX_DAYS_AHEAD) return invalidRelative()
            return at(now.plusDays(days), zone, "dans $days jour${plural(days)}")
        }
        relativeWeeks.find(text)?.let { m ->
            val weeks = m.groupValues[1].toLongOrNull() ?: return invalidRelative()
            if (weeks !in 1..52) return invalidRelative()
            return at(now.plusWeeks(weeks), zone, "dans $weeks semaine${plural(weeks)}")
        }
        return null
    }

    private fun invalidRelative(): ParsedWhen =
        ParsedWhen.Invalid("ce délai me semble irréaliste. Précise par exemple « dans 30 minutes ».")

    // --- Jour explicite (+ heure optionnelle) ------------------------------------

    private fun parseDayAndTime(text: String, now: LocalDateTime, zone: ZoneId): ParsedWhen? {
        val day: LocalDate? = when {
            apresDemain.containsMatchIn(text) -> now.toLocalDate().plusDays(2)
            demain.containsMatchIn(text) -> now.toLocalDate().plusDays(1)
            else -> weekdayRegex.find(text)?.let { m ->
                val target = weekdays[m.groupValues[1].lowercase()] ?: return null
                // Prochaine occurrence du jour nommé (aujourd'hui s'il correspond).
                var candidate = now.toLocalDate()
                while (candidate.dayOfWeek != target) candidate = candidate.plusDays(1)
                candidate
            }
        }
        val d = day ?: return null

        val time = extractTime(text)
            ?: if (midi.containsMatchIn(text)) LocalTime.NOON
            else if (minuit.containsMatchIn(text)) LocalTime.MIDNIGHT
            else LocalTime.of(9, 0) // pas d'heure → 9h, annoncé tel quel dans le label

        val label = "${describeDay(d, now)} à ${formatTime(time)}"
        return validate(LocalDateTime.of(d, time), now, zone, label)
    }

    // --- Heure seule ---------------------------------------------------------------

    private fun parseTimeOnly(text: String, now: LocalDateTime, zone: ZoneId): ParsedWhen? {
        val time = extractTime(text)
            ?: when {
                minuit.containsMatchIn(text) -> LocalTime.MIDNIGHT
                midi.containsMatchIn(text) -> LocalTime.NOON
                else -> return null
            }
        val today = LocalDateTime.of(now.toLocalDate(), time)
        return if (today.isAfter(now)) {
            validate(today, now, zone, "aujourd'hui à ${formatTime(time)}")
        } else {
            // Heure déjà passée aujourd'hui : ambiguïté (demain ?) → on demande.
            ParsedWhen.Invalid(
                "${formatTime(time)} est déjà passé aujourd'hui. Dis « demain à ${formatTime(time)} » pour programmer demain.",
            )
        }
    }

    /** Première heure exploitable du texte, ou null (midi/minuit gérés à part). */
    private fun extractTime(text: String): LocalTime? {
        for (pattern in timePatterns) {
            val m = pattern.find(text) ?: continue
            val hour = m.groupValues[1].toIntOrNull() ?: continue
            val minute = if (m.groupValues.size >= 3) m.groupValues[2].toIntOrNull() ?: 0 else 0
            var adjustedHour = hour
            if (duSoir.containsMatchIn(text) && hour in 1..11) adjustedHour = hour + 12
            if (adjustedHour !in 0..23 || minute !in 0..59) continue
            return LocalTime.of(adjustedHour, minute)
        }
        return null
    }

    private fun validate(dateTime: LocalDateTime, now: LocalDateTime, zone: ZoneId, label: String): ParsedWhen {
        if (!dateTime.isAfter(now)) {
            return ParsedWhen.Invalid("cette date est déjà passée. Choisis un moment à venir.")
        }
        if (Duration.between(now, dateTime).toDays() > MAX_DAYS_AHEAD) {
            return ParsedWhen.Invalid("c'est trop loin dans le futur pour un rappel.")
        }
        return ParsedWhen.At(dateTime.atZone(zone).toInstant().toEpochMilli(), label)
    }

    private fun at(dateTime: LocalDateTime, zone: ZoneId, label: String): ParsedWhen =
        ParsedWhen.At(dateTime.atZone(zone).toInstant().toEpochMilli(), label)

    private fun describeDay(d: LocalDate, now: LocalDateTime): String = when (d) {
        now.toLocalDate().plusDays(1) -> "demain"
        now.toLocalDate().plusDays(2) -> "après-demain"
        else -> "le ${d.dayOfMonth}/${d.monthValue}"
    }

    private fun formatTime(time: LocalTime): String =
        if (time.minute == 0) "${time.hour}h" else "${time.hour}h%02d".format(time.minute)

    private fun plural(n: Long): String = if (n > 1) "s" else ""

    // --- Durée d'événement ------------------------------------------------------

    /**
     * Durée d'un événement, exprimée explicitement (« pendant 90 minutes »,
     * « durée 2h ») ; 1 heure par défaut. Sans marqueur explicite, aucune
     * durée n'est déduite (évite de confondre l'heure de début et une durée).
     */
    fun parseDurationMinutes(text: String): Long {
        Regex("""(?i)(?:pendant|dur[ée]e(?:\s+de)?)\s+(\d{1,2})\s*h\s*(\d{2})?""").find(text)?.let { m ->
            val hours = m.groupValues[1].toLongOrNull() ?: return@let
            return hours * 60 + (m.groupValues[2].toLongOrNull() ?: 0)
        }
        Regex("""(?i)(?:pendant|dur[ée]e(?:\s+de)?)\s+(\d{1,3})\s*(?:minutes?|min)s?\b""").find(text)?.let { m ->
            return m.groupValues[1].toLongOrNull() ?: 60
        }
        Regex("""(?i)(?:pendant|dur[ée]e(?:\s+de)?)\s+(\d{1,2})\s*(?:heures?|h)\b""").find(text)?.let { m ->
            return (m.groupValues[1].toLongOrNull() ?: 1) * 60
        }
        return 60
    }

    // --- Numéros de téléphone ------------------------------------------------------

    /**
     * Extrait un numéro explicite (« appelle le 76 12 34 56 ») : chiffres,
     * espaces, points et tirets uniquement. Null si aucun numéro crédible
     * (au moins 3 chiffres).
     */
    fun extractExplicitNumber(text: String): String? {
        val m = Regex("""(?:\+?\d[\d\s.\-]{2,}\d|\+?\d{3,})""").find(text.trim()) ?: return null
        val raw = m.value.trim()
        return if (raw.count { it.isDigit() } >= 3) raw else null
    }

    /** true si la chaîne est un numéro pur (aucune lettre hors préfixe +). */
    fun isExplicitNumber(text: String): Boolean {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return false
        if (cleaned.count { it.isDigit() } < 3) return false
        return cleaned.none { it.isLetter() && it != '+' }
    }

    /**
     * Normalise un nom pour la recherche : minuscules, accents retirés,
     * tirets et espaces compactés en espaces simples. « Maman » et « maman »
     * correspondent, « Marie-Claire » se cherche « marie claire ».
     */
    fun normalizeName(name: String): String {
        val decomposed = Normalizer.normalize(name.trim().lowercase(), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[-_.]+"), " ")
            .replace(Regex("\\s+"), " ")
    }

    /** Filtre des noms de contacts candidats selon une requête normalisée. */
    fun filterContacts(names: List<String>, query: String): List<String> {
        val q = normalizeName(query)
        if (q.isEmpty()) return emptyList()
        return names.filter { normalizeName(it).contains(q) }
    }
}
