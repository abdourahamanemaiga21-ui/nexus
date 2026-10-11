package com.nexus.assistant.core.local

import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.roundToInt

/**
 * Moteur d'intents locaux du zip (local-intent.ts), porté 1:1 :
 * réponses instantanées sans réseau (heure, date, minuteur, rappel,
 * mémoire, note, calcul, météo, YouTube, Maps, appel, SMS, ouverture,
 * recherche, événement). FR et EN.
 *
 * Retour :
 *  - Reply   → texte immédiat + actions éventuelles
 *  - Weather → à charger via WeatherClient
 *  - Stop    → silence
 *  - null    → aucun intent local → chemin cloud (Nexus AI)
 */
object LocalIntentEngine {

    // --- Patterns (identiques au zip) ----------------------------------------

    private val TIME_RE = Regex("""\b(quelle heure|l['’]heure|what time|current time)\b""", RegexOption.IGNORE_CASE)
    private val DATE_RE = Regex("""\b(quelle date|quel jour|on est quel jour|what(?:'s| is) the date|what day)\b""", RegexOption.IGNORE_CASE)
    private val STOP_RE = Regex("""^(stop|arr[eê]te|silence|taisez[- ]vous|shut up|be quiet)\.?$""", RegexOption.IGNORE_CASE)
    private val TIMER_HINT = Regex("""\b(minuteur|timer|compte[- ]?à[- ]?rebours|alarm(?:e)?|r[ée]veille[- ]moi dans)\b""", RegexOption.IGNORE_CASE)
    private val YT_RE = Regex("""(?:youtube|you tube)\s+(?:pour\s+|for\s+|de\s+|d['’])?(.+)$""", RegexOption.IGNORE_CASE)
    private val OPEN_RE = Regex("""^(?:ouvre|lance|d[ée]marre|open|launch|go to|va sur)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val GREET_RE = Regex("""^(salut|bonjour|hello|hey|coucou|bonsoir|hi)\b""", RegexOption.IGNORE_CASE)
    private val WHO_RE = Regex("""\b(qui es[- ]tu|t['’]es qui|who are you|pr[ée]sente[- ]toi|mode professeur|professor mode|mode prof|tutor(?:e)? mode)\b""", RegexOption.IGNORE_CASE)
    private val HELP_RE = Regex("""\b(aide[- ]moi|help|que peux[- ]tu|what can you do|tes (?:fonctions|commandes))\b""", RegexOption.IGNORE_CASE)
    private val HELP_EXACT_RE = Regex("""^(aide|help)\.?$""", RegexOption.IGNORE_CASE)
    private val WEATHER_RE = Regex("""\b(m[ée]t[ée]o|weather)\b""", RegexOption.IGNORE_CASE)
    private val THANKS_RE = Regex("""^(merci(?: beaucoup)?|thanks|thank you|nickel|parfait)\.?$""", RegexOption.IGNORE_CASE)
    private val REMEMBER_RE = Regex("""^(?:retiens(?:\s+que)?|souviens[- ]toi que|m[ée]morise(?:\s+que)?|remember(?:\s+that)?)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val NOTE_RE = Regex("""^(?:note\s*[:\-–]\s*|cr[ée]e(?:r)? une note(?:\s*[:\-–]\s*|\s+)|create a note(?:\s*[:\-–]\s*|\s+)|note (?:that |que ))(.+)$""", RegexOption.IGNORE_CASE)
    private val SEARCH_RE = Regex("""^(?:cherche(?:r)?|recherche|search(?:\s+for)?|google)\s+(?:sur (?:le )?web\s+)?(.+)$""", RegexOption.IGNORE_CASE)
    private val MAPS_RE = Regex("""(?:itin[ée]raire vers|directions to|ouvre maps|open maps|trouve sur (?:la )?carte|maps(?: de| of)?)\s+(.+)""", RegexOption.IGNORE_CASE)
    private val WHERE_RE = Regex("""^(?:o[ùu] (?:est|se trouve)|where is)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val CALL_RE = Regex("""^(?:appelle|call|lance un appel (?:vers|à))\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val SMS_RE = Regex("""^(?:envoie (?:un )?sms(?: à)?|send (?:an? )?sms(?: to)?|texte)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val CALC_RE = Regex("""^(?:calcule|calcul|combien font|combien fait|what(?:'s| is)|calculate)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val BARE_CALC_RE = Regex("""^[\d+\-*/().x×,\s]+$""")
    private val REMIND_IN_RE = Regex(
        """(?:rappelle[- ]?moi|remind me|r[ée]veille[- ]moi)\s+dans\s+(\d+)\s*(minute|minutes|min|heure|heures|h|secondes?|sec|s)\b(?:\s+(?:de|d['’]|to)\s+(.+))?""",
        RegexOption.IGNORE_CASE,
    )
    private val REMIND_AT_RE = Regex(
        """(?:rappelle[- ]?moi|remind me|r[ée]veille[- ]moi)\s+[àa]\s+(\d{1,2})\s*(?:h|:)\s*(\d{2})?(?:\s*(am|pm))?(?:\s+(?:de|d['’]|to)\s+(.+))?""",
        RegexOption.IGNORE_CASE,
    )
    private val EVENT_RE = Regex("""^(?:ajoute (?:un )?rendez[- ]vous|cr[ée]e(?:r)? (?:un )?rendez[- ]vous|add (?:an? )?event)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val PHONE_RE = Regex("""(\+?\d[\d\s().-]{6,}\d)""")

    // --- Phases étendues : apps natives, média, calendrier, écran, agent ------

    private val AGENT_RE = Regex(
        """^(?:agent|planifie(?:-?moi)?|encha[iî]ne(?:-?moi)?|plan(?:\s+for me)?|run plan)[:\s]+(.+)$""",
        RegexOption.IGNORE_CASE,
    )
    private val MEDIA_PAUSE_RE = Regex(
        """\b(pause|mets(?:\s+en)?\s+pause|stoppe(?:\s+la)?|arrête la (?:musique|lecture)|pause (?:the )?(?:music|playback))\b""",
        RegexOption.IGNORE_CASE,
    )
    private val MEDIA_PLAY_RE = Regex(
        """\b(reprends?(?: la)?|relance la (?:musique|lecture)|joue la musique|lance la musique|resume|play (?:the )?music)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val MEDIA_NEXT_RE = Regex(
        """\b((?:musique|chanson|piste|track|song) suivante?|next (?:song|track))\b""",
        RegexOption.IGNORE_CASE,
    )
    private val MEDIA_PREV_RE = Regex(
        """\b((?:musique|chanson|piste|track|song) précédente?|previous (?:song|track))\b""",
        RegexOption.IGNORE_CASE,
    )
    private val SCREEN_READ_RE = Regex(
        """\b(que vois[- ]?tu|lis (?:l['’]écran|mon écran)|analyse (?:l['’]écran|mon écran)|what(?:'s| is) on (?:my )?screen|read (?:my )?screen)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val TAP_RE = Regex(
        """^(?:clique|appuie|tapes?|touche|click|tap|press)(?:\s+(?:sur|on))?\s+(.+)$""",
        RegexOption.IGNORE_CASE,
    )
    private val BACK_RE = Regex("""^(?:retour|back|reviens? (?:en )?arrière)\.?$""", RegexOption.IGNORE_CASE)
    private val HOME_RE = Regex("""^(?:accueil|home|écran d['’]accueil)\.?$""", RegexOption.IGNORE_CASE)
    private val RECENTS_RE = Regex("""^(?:apps? récentes?|applications récentes?|multitâche|recents)\.?$""", RegexOption.IGNORE_CASE)

    // --- URL builders (zip : apps.ts) ----------------------------------------

    fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    fun youtubeSearchUrl(query: String) = "https://www.youtube.com/results?search_query=${enc(query)}"
    fun googleSearchUrl(query: String) = "https://www.google.com/search?q=${enc(query)}"
    fun mapsSearchUrl(query: String) = "https://www.google.com/maps/search/?api=1&query=${enc(query)}"
    fun mapsDirUrl(query: String) = "https://www.google.com/maps/dir/?api=1&destination=${enc(query)}"
    fun telUrl(number: String) = "tel:${enc(number)}"
    fun smsUrl(number: String, body: String? = null): String {
        val base = "sms:${enc(number)}?body=${enc(body.orEmpty())}"
        return if (body.isNullOrBlank()) "sms:${enc(number)}" else base
    }

    fun calendarEventUrl(title: String, startIso: String): String {
        val end = try {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
            val start = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).parse(startIso)
            sdf.format(Date(start.time + 3600_000L))
        } catch (_: Exception) {
            ""
        }
        return "https://calendar.google.com/calendar/render?action=TEMPLATE&text=${enc(title)}" +
            "&dates=$startIso/$end"
    }

    /** Résolution d'une cible « ouvre X » : app web du zip (zip : resolveWebTarget). */
    /**
     * Cibles web connues — uniquement pour les sites SANS application dédiée.
     * Les apps courantes (WhatsApp, YouTube, Gmail…) sont d'abord résolues
     * comme applications installées (LocalIntent.OpenApp) : c'est ce que
     * l'utilisateur attend quand il dit « ouvre WhatsApp ».
     */
    fun resolveWebTarget(raw: String): Pair<String, String>? {
        val t = raw.lowercase(java.util.Locale.FRENCH)
        if (raw.startsWith("http")) return raw to raw
        val sites = linkedMapOf(
            "github" to ("GitHub" to "https://github.com"),
            "wikip\u00e9dia" to ("Wikip\u00e9dia" to "https://fr.wikipedia.org"),
            "wikipedia" to ("Wikipedia" to "https://en.wikipedia.org"),
        )
        sites.forEach { (k, v) -> if (t.contains(k)) return v }
        return null
    }

    // --- Formatage (zip : formatClock/Date/Duration) --------------------------

    fun formatClock(locale: java.util.Locale, millis: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("HH:mm", locale).format(Date(millis))

    fun formatDate(locale: java.util.Locale, millis: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("EEEE d MMMM yyyy", locale).format(Date(millis))

    fun formatDuration(seconds: Int, locale: Locale): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (locale == Locale.FR) {
            when {
                h > 0 -> "$h h" + if (m > 0) " $m min" else ""
                m > 0 && s > 0 -> "$m min $s s"
                m > 0 -> "$m min"
                else -> "$s s"
            }
        } else {
            when {
                h > 0 -> "${h}h" + if (m > 0) " ${m}m" else ""
                m > 0 && s > 0 -> "${m}m ${s}s"
                m > 0 -> "${m}m"
                else -> "${s}s"
            }
        }
    }

    // --- Parsing helpers -------------------------------------------------------

    private fun parseDuration(text: String): Int? {
        var total = 0.0
        var found = false

        // Formes horaires : « 1h », « 1 heure », « 1h30 », « 1 h 30 min ».
        Regex(
            """(\d+(?:[.,]\d+)?)\s*(?:h|heure|heures)\s*(?:(\d{1,2}))?""",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            total += m.groupValues[1].replace(',', '.').toDouble() * 3600
            m.groupValues[2].takeIf { it.isNotEmpty() }?.let { total += it.toInt() * 60 }
            found = true
        }

        if (!found) {
            val mins = Regex("""(\d+(?:[.,]\d+)?)\s*(?:m|min|mins|minute|minutes)\b""", RegexOption.IGNORE_CASE).find(text)
            val secs = Regex("""(\d+(?:[.,]\d+)?)\s*(?:s|sec|secs|seconde|secondes)\b""", RegexOption.IGNORE_CASE).find(text)
            if (mins != null) {
                total += mins.groupValues[1].replace(',', '.').toDouble() * 60
                found = true
            }
            if (secs != null) {
                total += secs.groupValues[1].replace(',', '.').toDouble()
                found = true
            }
        }

        if (!found) {
            Regex("""(?:minuteur|timer|alarme|alarm)\s*(?:de\s+|of\s+|pour\s+|for\s+)?(\d+)\b""", RegexOption.IGNORE_CASE)
                .find(text)?.let {
                    total += it.groupValues[1].toInt() * 60
                    found = true
                }
        }

        if (!found || total <= 0 || total > 24 * 3600) return null
        return total.roundToInt()
    }

    private fun unitToSeconds(n: Int, unit: String): Int {
        val u = unit.lowercase(java.util.Locale.FRENCH)
        return when {
            u.startsWith("h") || u.startsWith("heure") -> n * 3600
            u.startsWith("m") -> n * 60
            else -> n
        }
    }

    private fun futureAt(hours: Int, minutes: Int, meridiem: String?): Long {
        var h = hours
        val mer = meridiem?.lowercase(java.util.Locale.US).orEmpty()
        if (mer == "pm" && h < 12) h += 12
        if (mer == "am" && h == 12) h = 0
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            set(java.util.Calendar.HOUR_OF_DAY, h)
            set(java.util.Calendar.MINUTE, minutes)
        }
        if (cal.timeInMillis <= System.currentTimeMillis()) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    private fun safeCalc(raw: String): Double? {
        val expr = raw
            .replace(",", ".")
            .replace(Regex("""[x×]""", RegexOption.IGNORE_CASE), "*")
            .replace(Regex("""\s+"""), "")
        if (expr.isEmpty() || !Regex("""^[\d+\-*/().]+$""").matches(expr)) return null
        return try {
            val v = eval(expr)
            if (v.isFinite()) v else null
        } catch (_: Exception) {
            null
        }
    }

    /** mini-eval descente récursive (identique à Brain.kt). */
    private fun eval(s: String): Double = ExprEval(s).eval()

    /** Descendante récursive (récursion mutuelle entre membres : autorisée). */
    private class ExprEval(private val s: String) {
        private var i = 0

        private fun peek() = if (i < s.length) s[i] else 0.toChar()

        private fun num(): Double {
            val start = i
            while (peek().isDigit() || peek() == '.') i++
            return s.substring(start, i).toDouble()
        }

        private fun parseFactor(): Double = when (peek()) {
            '+' -> { i++; parseFactor() }
            '-' -> { i++; -parseFactor() }
            '(' -> { i++; val v = parseExpr(); i++; v }
            else -> num()
        }

        private fun parseTerm(): Double {
            var v = parseFactor()
            while (peek() == '*' || peek() == '/') {
                val op = peek(); i++
                val r = parseFactor()
                v = if (op == '*') v * r else v / r
            }
            return v
        }

        private fun parseExpr(): Double {
            var v = parseTerm()
            while (peek() == '+' || peek() == '-') {
                val op = peek(); i++
                val r = parseTerm()
                v = if (op == '+') v + r else v - r
            }
            return v
        }

        fun eval(): Double = parseExpr()
    }

    private fun weatherLocation(text: String): String =
        Regex(
            """(?:à|a|in|de|pour|for)\s+([A-Za-zÀ-ÿ][\wÀ-ÿ'’\-]+(?:\s+[A-Za-zÀ-ÿ][\wÀ-ÿ'’\-]+)?)""",
            RegexOption.IGNORE_CASE,
        ).find(text)?.groupValues?.get(1)?.trim() ?: "Paris"

    private fun extractPhone(text: String): String? = PHONE_RE.find(text)?.groupValues?.get(1)?.trim()

    /** Détecte une commande média courte (« mets en pause », « piste suivante »…). */
    private fun mediaCommandOf(text: String): MediaCommand? {
        if (text.length > 48) return null
        return when {
            MEDIA_NEXT_RE.containsMatchIn(text) -> MediaCommand.NEXT
            MEDIA_PREV_RE.containsMatchIn(text) -> MediaCommand.PREVIOUS
            MEDIA_PAUSE_RE.containsMatchIn(text) -> MediaCommand.PAUSE
            MEDIA_PLAY_RE.containsMatchIn(text) -> MediaCommand.PLAY
            else -> null
        }
    }

    /**
     * Chronométrage d'un événement calendrier : « à 18h », « à 18h30 »,
     * « demain », « dans 2 h / 30 min ». Défaut : dans une heure, minute ronde.
     */
    private fun parseEventTiming(text: String): Pair<Long, Long> {
        val now = System.currentTimeMillis()
        val cal = java.util.Calendar.getInstance()

        Regex("""(?:à|a|at)\s+(\d{1,2})\s*(?:h|:)\s*(\d{2})?""", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                var h = m.groupValues[1].toInt()
                val min = m.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0
                if (Regex("""\bpm\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) && h < 12) h += 12
                if (h in 0..23 && min in 0..59) {
                    cal.set(java.util.Calendar.HOUR_OF_DAY, h)
                    cal.set(java.util.Calendar.MINUTE, min)
                    cal.set(java.util.Calendar.SECOND, 0)
                    cal.set(java.util.Calendar.MILLISECOND, 0)
                    if (cal.timeInMillis <= now) cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
                    val start = cal.timeInMillis
                    return start to start + 3600_000L
                }
            }

        Regex("""dans\s+(\d+)\s*(h|heure|heures|min|minutes?)""", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val n = m.groupValues[1].toLong()
                val unitMs = if (m.groupValues[2].startsWith("h")) 3600_000L else 60_000L
                val start = now + n * unitMs
                return start to start + 3600_000L
            }

        cal.add(java.util.Calendar.HOUR_OF_DAY, 1)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        val start = cal.timeInMillis
        return start to start + 3600_000L
    }

    // --- Mode professeur : ce flag est consommé par le cerveau dans le prompt ----

    /** true si l'utilisateur active explicitement le « mode professeur ». */
    fun isProfessorMode(text: String): Boolean =
        Regex("""mode\s+prof(?:esseur|s)?|professor\s+mode|tutor(?:e)?\s+mode""", RegexOption.IGNORE_CASE)
            .containsMatchIn(text)

    private fun stripEnd(text: String): String = text.trim().trimEnd('.', '?', '!').trim()

    // --- Point d'entrée ---------------------------------------------------------

    fun match(raw: String, locale: Locale): LocalIntent? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val fr = locale == Locale.FR
        val nowLocale = if (fr) java.util.Locale.FRENCH else java.util.Locale.US

        if (STOP_RE.matches(text)) return LocalIntent.Stop

        if (THANKS_RE.matches(text)) {
            return LocalIntent.Reply(if (fr) "Avec plaisir." else "Anytime.")
        }

        // Agent autonome : prioritaire (un plan peut contenir « ouvre… »).
        AGENT_RE.find(text)?.let { m ->
            val goal = stripEnd(m.groupValues[1])
            if (goal.isNotEmpty()) return LocalIntent.AgentRun(goal)
        }

        // Contrôle média (ordre : suivant/précédent avant pause/play).
        mediaCommandOf(text)?.let { return LocalIntent.MediaControl(it) }

        if (TIME_RE.containsMatchIn(text) && text.length < 48) {
            val clock = formatClock(nowLocale)
            return LocalIntent.Reply(if (fr) "Il est $clock." else "It's $clock.")
        }

        if (DATE_RE.containsMatchIn(text) && text.length < 56) {
            val day = formatDate(nowLocale)
            return LocalIntent.Reply(if (fr) "Nous sommes le $day." else "Today is $day.")
        }

        REMIND_IN_RE.find(text)?.let { m ->
            val n = m.groupValues[1].toInt()
            val seconds = unitToSeconds(n, m.groupValues[2])
            if (seconds in 1..(7 * 24 * 3600)) {
                val whenMillis = System.currentTimeMillis() + seconds * 1000L
                val task = stripEnd(m.groupValues.getOrNull(3).orEmpty()).ifEmpty {
                    if (fr) "Rappel" else "Reminder"
                }
                val desc = formatDuration(seconds, locale)
                return LocalIntent.Reply(
                    if (fr) "Rappel posé dans $desc : $task." else "Reminder in $desc: $task.",
                    listOf(ClientAction.Reminder(task, whenMillis)),
                )
            }
        }

        REMIND_AT_RE.find(text)?.let { m ->
            val whenMillis = futureAt(
                m.groupValues[1].toInt(),
                m.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0,
                m.groupValues[3].takeIf { it.isNotEmpty() },
            )
            val task = stripEnd(m.groupValues.getOrNull(4).orEmpty()).ifEmpty {
                if (fr) "Rappel" else "Reminder"
            }
            val at = formatClock(nowLocale, whenMillis)

            // Automatisation : routine récurrente (« tous les jours », « chaque semaine »).
            val routine = when {
                Regex("""tous les jours|chaque jour|every day""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "daily"
                Regex("""toutes les semaines|chaque semaine|every week""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "weekly"
                else -> null
            }
            if (routine != null) {
                return LocalIntent.Reply(
                    if (fr) "Routine posée ($routine) à $at : $task." else "Routine set ($routine) at $at: $task.",
                    listOf(ClientAction.Routine(task, whenMillis, routine)),
                )
            }

            return LocalIntent.Reply(
                if (fr) "Rappel à $at : $task." else "Reminder at $at: $task.",
                listOf(ClientAction.Reminder(task, whenMillis)),
            )
        }

        if (TIMER_HINT.containsMatchIn(text)) {
            parseDuration(text)?.let { seconds ->
                val label = formatDuration(seconds, locale)
                return LocalIntent.Reply(
                    if (fr) "Minuteur de $label lancé." else "$label timer started.",
                    listOf(ClientAction.Timer(seconds, label)),
                )
            }
        }

        REMEMBER_RE.find(text)?.let { m ->
            val fact = stripEnd(m.groupValues[1])
            if (fact.length > 2) {
                return LocalIntent.Reply(
                    if (fr) "C'est noté : $fact." else "Remembered: $fact.",
                    listOf(ClientAction.Memory(fact)),
                )
            }
        }

        NOTE_RE.find(text)?.let { m ->
            val body = m.groupValues[1].trim()
            if (body.length > 1) {
                val title = body.take(48)
                return LocalIntent.Reply(
                    if (fr) "Note enregistrée : $title." else "Note saved: $title.",
                    listOf(ClientAction.Note(title, body)),
                )
            }
        }

        CALC_RE.find(text)?.let { m ->
            safeCalc(m.groupValues[1])?.let { v ->
                return LocalIntent.Reply(if (fr) "Résultat : $v." else "Result: $v.")
            }
        } ?: run {
            if (BARE_CALC_RE.matches(text) && text.any { it in "+-*/x×" } && text.any { it.isDigit() }) {
                safeCalc(text)?.let { v ->
                    return LocalIntent.Reply(if (fr) "Résultat : $v." else "Result: $v.")
                }
            }
        }

        if (WEATHER_RE.containsMatchIn(text)) {
            return LocalIntent.Weather(weatherLocation(text))
        }

        if (WHO_RE.containsMatchIn(text)) {
            val modeDoc = if (text.contains("prof|professeur|professor|tutor", true)) {
                if (fr) "Je suis Nexus, ton assistant personnel."
                else "I'm Nexus, your personal assistant."
            } else {
                if (fr) {
                    "Je suis Nexus, ton assistant personnel. Je peux parler, mémoriser, lancer des minuteurs, ouvrir des apps, donner la météo et chercher sur YouTube."
                } else {
                    "I'm Nexus, your personal assistant. I can talk, remember, run timers, open apps, check the weather, and search YouTube."
                }
            }
            return LocalIntent.Reply(modeDoc)
        }

        if (HELP_RE.containsMatchIn(text) || HELP_EXACT_RE.matches(text)) {
            return LocalIntent.Reply(
                if (fr) {
                    "Essaie : « quelle heure », « météo à Dakar », « minuteur 5 minutes », « ouvre WhatsApp », « cherche sur YouTube lofi », ou « retiens que… »."
                } else {
                    "Try: “what time is it”, “weather in Dakar”, “timer 5 minutes”, “open WhatsApp”, “search YouTube lofi”, or “remember that…”"
                },
            )
        }

        if (GREET_RE.containsMatchIn(text) && text.length < 40) {
            return LocalIntent.Reply(if (fr) "Nexus en ligne. Je t'écoute." else "Nexus online. I'm listening.")
        }

        EVENT_RE.find(text)?.let { m ->
            val title = stripEnd(m.groupValues[1])
            if (title.isNotEmpty()) {
                val (start, end) = parseEventTiming(text)
                return LocalIntent.CalendarEvent(title, start, end)
            }
        }

        // Vision écran + contrôle d'autres apps (accessibilité).
        if (SCREEN_READ_RE.containsMatchIn(text)) return LocalIntent.ReadScreen

        TAP_RE.find(text)?.let { m ->
            val label = stripEnd(m.groupValues[1])
            if (label.isNotEmpty()) return LocalIntent.TapOn(label)
        }

        when {
            BACK_RE.matches(text) -> return LocalIntent.GlobalAction(com.nexus.assistant.core.vision.ScreenAction.BACK)
            HOME_RE.matches(text) -> return LocalIntent.GlobalAction(com.nexus.assistant.core.vision.ScreenAction.HOME)
            RECENTS_RE.matches(text) -> return LocalIntent.GlobalAction(com.nexus.assistant.core.vision.ScreenAction.RECENTS)
        }

        YT_RE.find(text)?.let { m ->
            val query = stripEnd(m.groupValues[1])
            if (query.isNotEmpty() && !query.equals("s'il te plaît", true) && !query.equals("please", true) && !query.equals("svp", true)) {
                return LocalIntent.Reply(
                    if (fr) "Je cherche « $query » sur YouTube." else "Searching YouTube for “$query”.",
                    listOf(ClientAction.Youtube(query, youtubeSearchUrl(query))),
                )
            }
        }

        (MAPS_RE.find(text) ?: WHERE_RE.find(text))?.let { m ->
            val query = stripEnd(m.groupValues[1])
            if (query.isNotEmpty()) {
                val dir = Regex("""itin[ée]raire|directions""", RegexOption.IGNORE_CASE).containsMatchIn(text)
                val url = if (dir) mapsDirUrl(query) else mapsSearchUrl(query)
                return LocalIntent.Reply(
                    if (fr) "J'ouvre Maps pour « $query »." else "Opening Maps for “$query”.",
                    listOf(ClientAction.Open(url, "Maps · $query")),
                )
            }
        }

        CALL_RE.find(text)?.let { m ->
            val number = extractPhone(m.groupValues[1])
            if (number != null) {
                return LocalIntent.Reply(
                    if (fr) "J'appelle $number." else "Calling $number.",
                    listOf(ClientAction.Call(number, telUrl(number))),
                )
            }
            return LocalIntent.Reply(
                if (fr) {
                    "Je n'ai pas lu les contacts ici. Donne-moi le numéro, par exemple « appelle +221 77 000 00 00 »."
                } else {
                    "I can't read contacts here. Give me the number, e.g. “call +1 555 0100”."
                },
            )
        }

        SMS_RE.find(text)?.let { m ->
            val rest = m.groupValues[1]
            val number = extractPhone(rest)
            if (number != null) {
                val body = rest.replace(number, "")
                    .replace(Regex("""(\+?\d[\d\s().-]{6,}\d)"""), "")
                    .replace(Regex("""^(à|to|:)\s*""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""\s{2,}"""), " ")
                    .trim()
                    .ifEmpty { null }
                return LocalIntent.Reply(
                    if (fr) "J'ouvre un SMS vers $number." else "Opening an SMS to $number.",
                    listOf(ClientAction.Sms(number, smsUrl(number, body), body)),
                )
            }
            return LocalIntent.Reply(
                if (fr) "Donne-moi le numéro : « envoie un SMS à +221… »."
                else "Give me the number: “send an SMS to +1…”",
            )
        }

        OPEN_RE.find(text)?.let { m ->
            val target = stripEnd(m.groupValues[1])
            resolveWebTarget(target)?.let { (title, url) ->
                return LocalIntent.Reply(
                    if (fr) "J'ouvre $title." else "Opening $title.",
                    listOf(ClientAction.Open(url, title)),
                )
            }
            // Pas une cible web connue → application installée (PackageManager).
            if (target.isNotEmpty()) return LocalIntent.OpenApp(target)
        }

        SEARCH_RE.find(text)?.let { m ->
            if (!Regex("""youtube""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                val query = stripEnd(m.groupValues[1])
                if (query.length > 1) {
                    return LocalIntent.Reply(
                        if (fr) "Je cherche « $query »." else "Searching for “$query”.",
                        listOf(ClientAction.Search(query, googleSearchUrl(query))),
                    )
                }
            }
        }

        return null
    }
}
