package com.nexus.assistant.core.local

import com.nexus.assistant.core.tools.ActionParsers
import com.nexus.assistant.core.tools.ReminderManager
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

    /**
     * Salutation en TÊTE de phrase, avec « nexus » et la ponctuation usuels.
     * Elle est retirée avant l'analyse : « salut, ouvre WhatsApp » doit ouvrir
     * WhatsApp, pas répondre « Nexus en ligne ».
     */
    private val GREET_PREFIX_RE = Regex(
        """^\s*(?:salut|bonjour|bonsoir|coucou|hello|hey|hi|yo)(?:\s+nexus)?(?:\s*[,!.:;\-–—]\s*|\s+)""",
        RegexOption.IGNORE_CASE,
    )

    /** Petit-talk pur : une salutation seule, ou « ça va ? » / « comment vas-tu ? ». */
    private val SMALL_TALK_RE = Regex(
        """^(?:(?:ça|ca)\s+va|comment\s+(?:vas[- ]?tu|ça\s+va|va[- ]?tu|allez[- ]?vous)|how\s+are\s+you|how(?:'s| is)\s+it\s+going|what(?:'s| is)\s+up|quoi\s+de\s+neuf)[\s!?.]*$""",
        RegexOption.IGNORE_CASE,
    )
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
        """(?:rappelle[- ]?moi|remind me|r[ée]veille[- ]moi)\s+(?:dans|in)\s+(\d+)\s*(minutes?|mins?|heures?|hours?|h|secondes?|secs?|s)\b(?:\s+(?:de|d['’]|to)\s+(.+))?""",
        RegexOption.IGNORE_CASE,
    )
    private val REMIND_AT_RE = Regex(
        """(?:rappelle[- ]?moi|remind me|r[ée]veille[- ]moi)\s+(?:à|a|at)\s+(\d{1,2})(?:\s*(?:h|:)\s*(\d{2})?)?\s*(am|pm)?(?:\s+(?:de|d['’]|to)\s+(.+))?""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Rappel générique (jour + heure, dans un ordre libre) :
     * « rappelle-moi demain à 8h de prendre mon sac », « rappelle-moi
     * d'appeler maman mardi à 15h ». Le moment réel est calculé plus bas.
     */
    private val REMIND_GENERIC_RE = Regex(
        """(?:rappelle[- ]?moi|rappel[- ]?moi|remind me|r[ée]veille[- ]moi)\b[:,]?\s+(.+)$""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Lecture des messages d'UNE application : « vérifie les messages WhatsApp
     * d'aujourd'hui et propose des réponses », « lis mes SMS d'aujourd'hui »,
     * « réponds à mes mails ». Le canal est déduit du texte, jamais deviné.
     */
    private val MESSAGES_RE = Regex(
        """(?:v[ée]rifie|lis|regarde|r[ée]sume|fais\s+le\s+point\s+sur|check|read|summari[sz]e)\s+""" +
            """(?:mes|les|le|aux|my|the)?\s*(?:nouveaux\s+)?""" +
            """(?:messages?|sms|mails?|e-?mails?|whatsapp|gmail|bo[îi]te)\b""" +
            """|(?:r[ée]ponds?|r[ée]ponds?\s+aux|reply\s+to)\s+(?:mes|aux|my)?\s*(?:messages?|sms|mails?|whatsapp|gmail)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Agenda : LECTURE du calendrier réel (« qu'est-ce que j'ai demain »,
     * « mon agenda », « mes rendez-vous vendredi »). Reconnaît une question,
     * jamais une création — les créations sont plus bas (eventTitleOf) et
     * contiennent un verbe (« ajoute », « crée »).
     */
    private val AGENDA_RE = Regex(
        """(?:\bqu['’]est[- ]ce que j['’]ai\b|\bqu['’]?ai[- ]je\b|\bj['’]ai quoi (?:de (?:pr[ée]vu|pr[ée]vue)|aujourd['’]hui|demain|ce soir|cette semaine|ce week[- ]end)\b|\bmon agenda\b|\bmon planning\b|\bmon programme(?:\s+(?:de|du|d['’]|pour)\s+(?:demain|aujourd['’]hui|ce soir|cette semaine|ce week[- ]end)|[?.!]*$)|\bmes rendez[- ]?vous\b|\bmes rdv\b|\bmes [ée]v[ée]nements\b|\bmes events\b|\bmes r[ée]unions\b|\bmon emploi du temps\b|\bma journ[ée]e (?:de |du )?(?:demain|aujourd['’]hui)\b|\bwhat(?:'s| is) on my (?:calendar|agenda|schedule)\b|\bmy (?:calendar|agenda|schedule|events)\b|\bwhat do i have (?:planned|on|today|tomorrow|this\s+(?:week|weekend|month))\b|\bwhat(?:'s| is) my (?:day|schedule) like\b|\banything (?:planned|on) (?:today|tomorrow|this week)\b|\bwhat have i got (?:on|planned)\b)""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Verbe d'action en tête (« ajoute un rendez-vous… », « supprime mon
     * rendez-vous ») : la phrase AGIT sur le calendrier, ce n'est pas une
     * question d'agenda, même si elle contient « rendez-vous ».
     */
    private val EVENT_CREATION_HINT = Regex(
        """^(?:ajoute|ajouter|cr[ée]e|cr[ée]er|planifie|planifier|programme|programmer|add|create|schedule|supprime|supprimer|annule|annuler|delete|cancel)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Alarme système : « mets une alarme à 7h », « set an alarm at 7am ».
     * L'alarme est une heure absolue (pas une durée) : « dans 10 minutes »
     * reste un minuteur, géré plus bas.
     */
    private val ALARM_AT_RE = Regex(
        """^(?:mets?|mettez|programme(?:r)?|cr[ée]e(?:r)?|ajoute(?:r)?|set|schedule|add)?\s*(?:moi\s+)?(?:une?\s+|an?\s+|the\s+)?(?:alarme|alarm|r[ée]veil)\b[\s:]*(?:à|a|pour|at|for)?\s*(\d{1,2})\s*(?:h|:)?\s*(\d{2})?\s*(am|pm)?(?:\s+(?:du\s+matin|du\s+soir|de\s+l['’]apr[èe]s[- ]midi|in\s+the\s+morning|in\s+the\s+evening|tonight|tomorrow|demain|ce\s+soir))*[.!]?$""",
        RegexOption.IGNORE_CASE,
    )
    private val WAKE_ME_RE = Regex(
        """^(?:r[ée]veille[- ]moi|wake\s+me(?:\s+up)?)\b[\s:]*(?:à|a|at|for)?\s*(\d{1,2})\s*(?:h|:)?\s*(\d{2})?\s*(am|pm)?(?:\s+(?:du\s+matin|du\s+soir|de\s+l['’]apr[èe]s[- ]midi|in\s+the\s+morning|in\s+the\s+evening|tonight|tomorrow|demain|ce\s+soir))*[.!]?$""",
        RegexOption.IGNORE_CASE,
    )

    /** Événement : « ajoute un rendez-vous médecin », « add an event sport ». */
    private val EVENT_FIRST_RE = Regex(
        """^(?:ajoute(?:r)?|cr[ée]e(?:r)?|planifie(?:r)?|programme(?:r)?|add|create|schedule)\s+(?:un\s+|une\s+|an?\s+|the\s+)?(?:rendez[- ]?vous|rdv|événement|evenement|event|meeting|appointment|r[ée]union)\b[\s:,\-–]*(.+)$""",
        RegexOption.IGNORE_CASE,
    )

    /** Ordre anglais inversé : « add a dentist appointment ». */
    private val EVENT_INVERTED_RE = Regex(
        """^(?:ajoute(?:r)?|cr[ée]e(?:r)?|planifie(?:r)?|add|create|schedule)\s+(?:un\s+|une\s+|an?\s+|the\s+)?(.+?)\s+(?:appointment|event|meeting|rendez[- ]?vous|rdv)\b[\s:,\-–]*(.*)$""",
        RegexOption.IGNORE_CASE,
    )

    /** Réglages système : « ouvre les paramètres Wi-Fi », « open Bluetooth settings ». */
    private val SETTINGS_RE = Regex(
        """^(?:ouvre|lance|affiche|montre|va\s+dans|open|show|go\s+to)\b.*\b(?:param[èe]tres?|r[ée]glages?|settings?)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Actualités : « cherche actualité Sénégal », « Search Senegal news ». */
    private val NEWS_RE = Regex(
        """^(.*?)\b(?:actualit[ée]s?|infos?|news)\b(?:\s+(?:de|du|d['’]|sur|about|on|à|au|in|for)\s+)?(.*)$""",
        RegexOption.IGNORE_CASE,
    )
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
    /**
     * Verbes d'étape : deux d'entre eux dans la même phrase = mission guidée
     * multi-étapes (« entre dans WhatsApp, clique sur Contact, écris-lui »).
     */
    private val STEP_VERB = Regex(
        """\b(ouvre|ouvrir|lance|entre dans|va dans|vas dans|navigue|clique|appuie|touche|sélectionne|selectionne|choisis|écris|ecris|envoie|cherche|recherche|remonte|descends|défile|defile|reviens|retourne|valide|confirme)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Multi-fenêtrage : « écran partagé », « split screen ». */
    private val SPLIT_HINT = Regex(
        """\b(écran partagé|ecran partage|écran divisé|split[- ]?screen|multi[- ]?fenêtrage)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Fenêtres flottantes : « en fenêtre flottante », « en petit », « freeform ». */
    private val FLOAT_HINT = Regex(
        """\b(fenêtre flottante|fenetre flottante|en flottant|flottante|freeform|mini[- ]?fenêtre)\b""",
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

    /** Recherche d'actualités : Google News, langue de l'utilisateur. */
    fun googleNewsUrl(query: String, locale: Locale): String =
        "https://news.google.com/search?q=${enc(query)}&hl=${if (locale == Locale.FR) "fr" else "en"}"

    /** Page d'accueil des actualités (aucun sujet précisé). */
    const val NEWS_HOME = "https://news.google.com/"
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
            // La préposition doit commencer un mot : sans cela, le « a » final
            // de « la météo » était pris pour « à » et la ville devenait
            // « météo » (« météo à Dakar » → Dakar).
            """(?:^|\s)(?:à|a|in|de|pour|for)\s+([A-Za-zÀ-ÿ][\wÀ-ÿ'’\-]+(?:\s+[A-Za-zÀ-ÿ][\wÀ-ÿ'’\-]+)?)""",
            RegexOption.IGNORE_CASE,
        ).find(text)?.groupValues?.get(1)?.trim() ?: "Paris"

    private fun extractPhone(text: String): String? = PHONE_RE.find(text)?.groupValues?.get(1)?.trim()

    /**
     * Application visée par une demande de lecture de messages, ou null quand
     * aucune n'est nommée (dans ce cas la demande suit le chemin habituel).
     * Une seule application à la fois : c'est la règle de la demande.
     */
    private fun messagesChannelOf(text: String): com.nexus.assistant.core.messages.MessageChannel? {
        val lower = text.lowercase()
        return when {
            Regex("""\b(whatsapp|whats\s?app|wathsapp|watsapp)\b""").containsMatchIn(lower) ->
                com.nexus.assistant.core.messages.MessageChannel.WHATSAPP
            Regex("""\bsms\b|messages?\s+textos?|textos?""").containsMatchIn(lower) ->
                com.nexus.assistant.core.messages.MessageChannel.SMS
            Regex("""\b(gmail|e-?mails?|mails?)\b|bo[îi]te\s+mail""").containsMatchIn(lower) ->
                com.nexus.assistant.core.messages.MessageChannel.EMAIL
            else -> null
        }
    }

    /**
     * Sépare destinataire et corps d'un SMS quand le destinataire est un nom :
     * « envoie un sms à Maman : je serai en retard », « … disant que … ».
     *
     * Sans séparateur explicite, tout le reste est le destinataire et le corps
     * reste vide : il sera écrit dans l'application de messagerie. Le corps
     * n'est jamais deviné, et un « nom » de plus de trois mots n'en est pas un.
     */
    internal fun splitNameAndBody(rest: String): Pair<String, String?> {
        val clean = rest.trim().trimEnd('.', '!', '?')
        if (clean.isEmpty()) return "" to null
        val separator = SMS_BODY_SPLIT.find(clean) ?: return clean to null
        val target = clean.substring(0, separator.range.first).trim()
        if (target.isEmpty() || target.split(' ').size > 3) return clean to null
        val body = clean.substring(separator.range.last + 1).trim().ifEmpty { null }
        return target to body
    }

    /** Séparateur corps/destinataire d'un SMS (« : », « disant que »…). */
    private val SMS_BODY_SPLIT = Regex(
        """\s*[:;]\s*|\s+(?:disant(?:\s+que)?|pour dire(?:\s+que)?|que)\s+""",
        RegexOption.IGNORE_CASE,
    )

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

    // --- Contrôle réel du téléphone (volume, luminosité, batterie, stockage) ---

    /** « paramètres » : la phrase reste une ouverture de réglages, pas un réglage. */
    private val SETTINGS_WORD_RE = Regex("""param[èe]tre|r[ée]glages?\b|settings?\b""", RegexOption.IGNORE_CASE)
    private val BRIGHTNESS_RE = Regex("""luminosit[ée]|brightness""", RegexOption.IGNORE_CASE)
    private val VOLUME_RE = Regex(
        """\bvolume|\bson\b|\bsonnerie\b|\bsons\b|\bsound\b|\baudio\b|\bring\b|\bringtone\b""",
        RegexOption.IGNORE_CASE,
    )
    private val BATTERY_RE = Regex("""batterie|battery|autonomie""", RegexOption.IGNORE_CASE)
    private val STORAGE_RE = Regex(
        """stockage|storage|espace (?:de stockage|libre|disponible)|place (?:libre|disponible)""",
        RegexOption.IGNORE_CASE,
    )
    private val UP_WORD_RE = Regex(
        """\b(monte|augmente|augmenter|remonte|hausse|plus fort|up|increase|raise|louder)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val DOWN_WORD_RE = Regex(
        """\b(baisse|baisser|diminue|diminuer|r[ée]duis|r[ée]duire|descends|moins fort|down|decrease|lower|quieter)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val MUTE_WORD_RE = Regex(
        """\b(coupe|couper|sourdine|silencieux|silence|mute|muet)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val UNMUTE_WORD_RE = Regex(
        """\b(remets|remet|r[ée]tablis|r[ée]tablir|unmute|d[ée]sourdine)\b""",
        RegexOption.IGNORE_CASE,
    )
    // « à fond »/« max » = 100 %. « fort » en est volontairement absent :
    // « le son est fort » est une remarque, pas une demande de monter à 100 %.
    private val MAX_WORD_RE = Regex(
        """\b(à fond|a fond|max|maximum|full)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val PERCENT_RE = Regex("""(\d{1,3})\s*(?:%|pour ?cent|percent|pct)""", RegexOption.IGNORE_CASE)
    private val AFTER_AT_RE = Regex("""(?:à|a|to|at|sur)\s+(\d{1,3})\b""", RegexOption.IGNORE_CASE)
    private val CLICKS_RE = Regex("""(\d{1,2})\s*(?:crans?|steps?)""", RegexOption.IGNORE_CASE)
    private val RING_STREAM_RE = Regex("""sonnerie|ring ?tone|ring\b|appels""", RegexOption.IGNORE_CASE)
    private val ALARM_STREAM_RE = Regex("""alarmes?|alarms?|r[ée]veils?""", RegexOption.IGNORE_CASE)

    /**
     * Commande de contrôle RÉELLE du téléphone, ou null.
     *
     * Ne devine jamais : « règle le son » sans valeur ni sens n'est pas une
     * instruction exécutable et repart vers l'IA. Et « ouvre les paramètres
     * son » reste une ouverture de réglages — un mot de réglages annule la
     * commande, sinon on réglerait le volume au lieu d'ouvrir le panneau.
     */
    private fun deviceControlOf(text: String): LocalIntent? {
        val lower = text.lowercase(java.util.Locale.FRENCH)
        if (SETTINGS_WORD_RE.containsMatchIn(lower)) return null

        // 1. Lecture seule : batterie, stockage.
        if (BATTERY_RE.containsMatchIn(lower) && text.length < 56) return LocalIntent.BatteryStatus
        if (STORAGE_RE.containsMatchIn(lower) && text.length < 64) return LocalIntent.StorageStatus

        // 2. Luminosité de l'écran.
        if (BRIGHTNESS_RE.containsMatchIn(lower) && text.length < 64) {
            percentOf(text)?.let { return LocalIntent.SetBrightness(it) }
            return when {
                DOWN_WORD_RE.containsMatchIn(lower) -> LocalIntent.AdjustBrightness(VolumeStep.DOWN)
                UP_WORD_RE.containsMatchIn(lower) -> LocalIntent.AdjustBrightness(VolumeStep.UP)
                else -> null
            }
        }

        // 3. Volume d'un flux précis.
        if (VOLUME_RE.containsMatchIn(lower) && text.length < 72) {
            val stream = when {
                ALARM_STREAM_RE.containsMatchIn(lower) -> VolumeStream.ALARM
                RING_STREAM_RE.containsMatchIn(lower) -> VolumeStream.RING
                else -> VolumeStream.MEDIA
            }
            percentOf(text)?.let { return LocalIntent.SetVolume(stream, it) }
            if (MUTE_WORD_RE.containsMatchIn(lower)) return LocalIntent.MuteVolume(stream, muted = true)
            if (UNMUTE_WORD_RE.containsMatchIn(lower)) return LocalIntent.MuteVolume(stream, muted = false)
            return when {
                DOWN_WORD_RE.containsMatchIn(lower) ->
                    LocalIntent.AdjustVolume(stream, VolumeStep.DOWN, clicks = clicksOf(lower))
                UP_WORD_RE.containsMatchIn(lower) ->
                    LocalIntent.AdjustVolume(stream, VolumeStep.UP, clicks = clicksOf(lower))
                else -> null
            }
        }
        return null
    }

    /**
     * Pourcentage demandé (« 60 % », « à fond »), ou null si la phrase n'en
     * donne aucun. Un pourcentage hors 0..100 est refusé (il partirait sinon
     * vers une valeur bornée en silence, ce qui tromperait l'utilisateur).
     */
    private fun percentOf(text: String): Int? {
        PERCENT_RE.find(text)?.let { return it.groupValues[1].toIntOrNull()?.takeIf { p -> p in 0..100 } }
        if (MAX_WORD_RE.containsMatchIn(text)) return 100
        AFTER_AT_RE.find(text)?.let { return it.groupValues[1].toIntOrNull()?.takeIf { p -> p in 0..100 } }
        return null
    }

    /** Nombre de crans demandés (« baisse de 3 crans ») : 1 par défaut. */
    private fun clicksOf(lower: String): Int =
        CLICKS_RE.find(lower)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 10) ?: 1

    /**
     * Heure d'une alarme explicite (« mets une alarme à 7h30 », « wake me
     * up at 7am »), ou null si la phrase n'en contient pas d'exploitable.
     * Une heure impossible (25h, 70 min) n'est jamais acceptée.
     */
    private fun alarmTimeOf(text: String): Pair<Int, Int>? {
        val match = ALARM_AT_RE.find(text) ?: WAKE_ME_RE.find(text) ?: return null
        var hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: 0
        val lower = text.lowercase(java.util.Locale.FRENCH)
        val evening = match.groupValues[3].lowercase() == "pm" ||
            Regex("""\b(soir|apr[èe]s[- ]midi|evening|tonight)\b""").containsMatchIn(lower)
        val morning = match.groupValues[3].lowercase() == "am" ||
            Regex("""\b(matin|morning)\b""").containsMatchIn(lower)
        if (evening && hour < 12) hour += 12
        if (morning && hour == 12) hour = 0
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }

    /**
     * Rappel « jour + heure » avec la tâche avant ou après le moment.
     * Le moment est calculé par [ActionParsers.parseWhen] (même parseur éprouvé
     * que les outils Phase H) : une heure déjà passée est refusée, jamais
     * repoussée en silence. Retourne null si la phrase n'est pas exploitable —
     * la demande repart alors vers le cerveau IA plutôt que d'inventer.
     */
    private fun genericReminder(rest: String, locale: Locale): LocalIntent.Reply? {
        val taskMarker = Regex("""\s+(?:de|d['’]|to)\s+(.+)$""", RegexOption.IGNORE_CASE).find(rest)
        val whenText: String
        val task: String
        if (taskMarker != null) {
            whenText = rest.substring(0, taskMarker.range.first).trim()
            task = taskMarker.groupValues[1].trim()
        } else {
            val cut = ReminderManager.firstTimeMarkerIndex(rest) ?: return null
            if (cut == 0) return null
            whenText = rest.substring(cut).trim()
            task = rest.substring(0, cut).trim()
                .trimEnd(',', ';', ' ', '-')
                .removePrefix("de ").removePrefix("d'").removePrefix("du ")
        }
        if (whenText.isEmpty() || task.isEmpty()) return null
        val parsed = try {
            ActionParsers.parseWhen(
                whenText,
                java.time.LocalDateTime.now(),
                java.time.ZoneId.systemDefault(),
            )
        } catch (_: Exception) {
            null
        }
        val at = parsed as? ActionParsers.ParsedWhen.At ?: return null
        return LocalIntent.Reply(
            if (locale == Locale.FR) "Rappel pour ${at.described} : $task."
            else "Reminder set: $task.",
            listOf(ClientAction.Reminder(task, at.epochMillis)),
        )
    }

    /**
     * Clé du réglage Android demandé, ou null si la phrase ne parle pas de
     * réglages. Nexus n'active rien lui-même : il ouvre le panneau Android
     * correspondant (voir AndroidSettingsLauncher).
     */
    private fun settingsKeyOf(text: String): String? {
        if (!SETTINGS_RE.containsMatchIn(text)) return null
        val lower = text.lowercase(java.util.Locale.FRENCH)
        fun has(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(lower)
        return when {
            has("""wi[- ]?fi""") -> "wifi"
            has("""bluetooth""") -> "bluetooth"
            has("""r[ée]seau|network""") -> "network"
            has("""donn[ée]es|data""") -> "data"
            has("""localisation|location|gps""") -> "location"
            has("""affichage|[ée]cran|display""") -> "display"
            has("""son|sound|volume""") -> "sound"
            has("""nexus""") -> "app_details"
            else -> "general"
        }
    }

    /**
     * Titre d'un événement reconnu, sans la partie horaire : « cours de maths
     * demain à 15h » → « cours de maths ». Le titre vide est refusé (on
     * préfère laisser la phrase au cerveau IA plutôt que créer un événement
     * sans nom).
     */
    private fun eventTitleOf(text: String): String? {
        val raw = EVENT_FIRST_RE.find(text)?.groupValues?.get(1)
            ?: EVENT_INVERTED_RE.find(text)?.groupValues?.get(1)
            ?: return null
        val cut = ReminderManager.firstTimeMarkerIndex(raw) ?: raw.length
        val title = stripEnd(
            raw.substring(0, cut).trim().trimEnd(',', ';', ':', '-', '–', '|'),
        )
        return title.ifEmpty { null }
    }

    /**
     * Sujet d'une demande d'actualités : après le mot-clé en priorité
     * (« actualité Sénégal » → Sénégal), sinon avant (« Search Senegal news »
     * → Senegal). Une formulation interrogative (« quelles sont les
     * actualités ? ») ne devient jamais un sujet de recherche.
     */
    private fun newsTopic(before: String, after: String): String {
        val tail = stripEnd(after.trim().trimStart(':', '-', '–'))
        if (tail.isNotEmpty()) return tail
        val head = stripEnd(before)
            .replace(
                Regex(
                    """^(?:(?:cherche|recherche|search|lis|montre|affiche|donne[- ]moi|show|tell\s+me|des|les|the|la|le|de|du|d['’]|sur|about|on)\s+)+""",
                    RegexOption.IGNORE_CASE,
                ),
                "",
            )
            .trim()
        if (head.isEmpty() || head.split(Regex("""\s+""")).size > 4) return ""
        if (Regex(
                """\b(quel(?:le|les|s)?|what|which|who|quand|when|combien|how|sont|est|are|is)\b""",
                RegexOption.IGNORE_CASE,
            ).containsMatchIn(head)
        ) {
            return ""
        }
        return head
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

    /**
     * Extrait les applications d'une demande d'écran partagé :
     * « mets WhatsApp et Chrome en écran partagé » → (« WhatsApp », « Chrome ») ;
     * « écran partagé avec WhatsApp » → (« WhatsApp », null).
     *
     * Aucune invention : les noms sont rendus tels quels, la résolution
     * (PackageManager) et les messages d'erreur appartiennent à l'exécuteur.
     */
    internal fun splitTargets(raw: String): Pair<String, String?> {
        var text = raw
        // Verbe d'ouverture en tête.
        text = text.replace(Regex("""(?i)^\s*(?:mets|met|affiche|ouvre|lance|passe|afficher|mettre)\s+"""), " ")
        // « en écran partagé » marque la fin de la liste des applications.
        text = text.replace(
            Regex("""(?i)\b(?:en|sur|dans)\s+(?:écran partagé|ecran partage|écran divisé|split[- ]?screen)\b"""),
            "|",
        )
        // Forme inversée : « écran partagé avec WhatsApp ».
        text = text.replace(
            Regex("""(?i)^\s*(?:écran partagé|ecran partage|split[- ]?screen|multi[- ]?fenêtrage)\s*(?:avec|et)?\s*"""),
            " ",
        )
        text = text.replace(Regex("""(?i)\b(?:avec|et|puis)\b"""), "|")
        text = text.replace(
            Regex("""(?i)\b(?:écran partagé|ecran partage|écran divisé|split[- ]?screen|multi[- ]?fenêtrage)\b"""),
            " ",
        )
        val parts = text.split('|')
            .map { it.trim().trim('.', ',', '?', '!', ':', ';', ' ') }
            .filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> "" to null
            parts.size == 1 -> parts[0] to null
            else -> parts[0] to parts[1]
        }
    }

    /**
     * Extrait l'application d'une demande de fenêtre flottante :
     * « ouvre WhatsApp en fenêtre flottante » → « WhatsApp ».
     */
    internal fun floatingTarget(raw: String): String {
        var text = raw
        text = text.replace(Regex("""(?i)^\s*(?:mets|met|affiche|ouvre|lance|passe|afficher|mettre)\s+"""), " ")
        text = text.replace(
            Regex("""(?i)\b(?:en|dans|sur)\s+(?:fenêtre flottante|fenetre flottante|flottante|freeform|mini[- ]?fenêtre|petit)\b"""),
            " ",
        )
        text = text.replace(
            Regex("""(?i)\b(?:fenêtre flottante|fenetre flottante|en flottant|flottante|freeform|mini[- ]?fenêtre)\b"""),
            " ",
        )
        text = text.replace(Regex("""(?i)^\s*(?:en|dans|avec)\s+"""), " ")
        return stripEnd(text).trim()
    }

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

        // Salutation : traitée EN PREMIER, avant tout autre intent. Un simple
        // « salut » ne doit jamais partir au cloud (et encore moins déclencher
        // un message sur l'agenda ou sur une clé manquante). Si une commande
        // suit la salutation (« salut, ouvre WhatsApp »), elle est exécutée.
        val greet = GREET_PREFIX_RE.find(text) ?: GREET_RE.find(text)
        if (greet != null) {
            val body = text.removeRange(greet.range)
                .trim()
                .trim(',', '!', '.', '?', ';', ':', '-', '–', '—')
                .trim()
            if (body.isEmpty() || SMALL_TALK_RE.matches(body)) {
                return LocalIntent.Reply(if (fr) "Salut ! Je t'écoute." else "Hi! I'm listening.")
            }
            // Le reste de la phrase est une vraie demande : on l'analyse
            // sans la salutation (et sans jamais perdre le message original).
            match(body, locale)?.let { return it }
        }

        if (SMALL_TALK_RE.matches(text)) {
            return LocalIntent.Reply(
                if (fr) "Ça va bien, merci. Je t'écoute." else "I'm doing well, thanks. I'm listening.",
            )
        }

        // Agent autonome : prioritaire (un plan peut contenir « ouvre… »).
        AGENT_RE.find(text)?.let { m ->
            val goal = stripEnd(m.groupValues[1])
            if (goal.isNotEmpty()) return LocalIntent.AgentRun(goal)
        }

        // Guidage multi-étapes implicite : « entre dans ça, clique là, fais
        // ça ». Deux verbes d'action ou plus dans la même phrase = une mission
        // pour l'agent, qui enchaîne les étapes via le service d'accessibilité.
        // Sans cette reconnaissance, la demande partait au cloud, qui
        // répondait qu'il n'en avait pas la capacité.
        if (text.length <= 200 && STEP_VERB.findAll(text).take(2).count() >= 2) {
            return LocalIntent.AgentRun(stripEnd(text))
        }

        // Contrôle réel du téléphone : vérifié AVANT le média et les réglages,
        // sinon « monte le volume » serait pris pour « pause » ou pour
        // l'ouverture du panneau son.
        deviceControlOf(text)?.let { return it }

        // Partie 6 — catalogue des nouvelles commandes. Placé avant la
        // recherche web et l'ouverture d'app pour que « cherche le fichier
        // facture », « lance la routine du matin » ou « lis mes notifications »
        // ne soient pas détournés vers un autre intent.
        com.nexus.assistant.core.tools.QuickCommandEngine.match(text)?.let {
            return LocalIntent.Quick(it)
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

        // Messages d'une application (SMS / WhatsApp / Gmail) : lecture puis
        // réponses PROPOSÉES, jamais envoyées d'office. Placé avant l'agenda et
        // les rappels : « lis mes messages d'aujourd'hui » n'est ni un rendez-vous
        // ni une alarme.
        if (MESSAGES_RE.containsMatchIn(text)) {
            messagesChannelOf(text)?.let { channel ->
                return LocalIntent.Messages(channel, text)
            }
        }

        // Agenda : lecture réelle du calendrier (CalendarContract). Placée
        // avant les alarmes et les rappels : « qu'est-ce que j'ai demain » est
        // une question, pas une programmation.
        // « j'ai quoi demain », « mon programme », « ma journée de demain » :
        // ces formulations courantes sont lues sur le VRAI calendrier. Sans
        // elles, la question partait à l'IA, qui répondait « je n'ai pas accès
        // à ton agenda » — et répétait cette phrase à chaque tour.
        if (AGENDA_RE.containsMatchIn(text) &&
            !TIMER_HINT.containsMatchIn(text) &&
            !EVENT_CREATION_HINT.containsMatchIn(text)
        ) {
            return LocalIntent.Agenda(text)
        }

        // Alarme système (heure absolue) : vérifiée avant les rappels, sinon
        // « réveille-moi à 7h » deviendrait un rappel générique « Rappel ».
        alarmTimeOf(text)?.let { (hour, minute) -> return LocalIntent.Alarm(hour, minute) }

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

        // Rappel jour + heure (« demain à 8h », « mardi à 15h ») : après les
        // formes directes (dans…, à…) pour ne pas les court-circuiter.
        REMIND_GENERIC_RE.find(text)?.let { m ->
            genericReminder(m.groupValues[1], locale)?.let { return it }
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

        eventTitleOf(text)?.let { title ->
            val (start, end) = parseEventTiming(text)
            return LocalIntent.CalendarEvent(title, start, end)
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
            val raw = stripEnd(m.groupValues[1])
            val number = extractPhone(raw)
            // Numéro écrit : composeur direct. Nom seul (« appelle Maman ») :
            // l'action part avec le nom, et c'est le carnet d'adresses de
            // l'appareil qui le résout à l'exécution (ContactTarget). Nexus
            // n'invente jamais un numéro : contact inconnu → message honnête.
            val target = number ?: raw
            if (target.isNotEmpty()) {
                return LocalIntent.Reply(
                    if (fr) "J'appelle $target." else "Calling $target.",
                    listOf(ClientAction.Call(target, telUrl(target))),
                )
            }
            return LocalIntent.Reply(
                if (fr) "Qui dois-je appeler ? Dis-moi un nom ou un numéro."
                else "Who should I call? Tell me a name or a number.",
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
            // Destinataire par son nom : le carnet d'adresses résout le numéro
            // à l'exécution ; le corps est pris tel quel après un séparateur
            // explicite (sinon il est écrit dans l'application de messagerie).
            val (target, namedBody) = splitNameAndBody(rest)
            if (target.isNotEmpty()) {
                return LocalIntent.Reply(
                    if (fr) "Je prépare un SMS à $target." else "Drafting a text to $target.",
                    listOf(ClientAction.Sms(target, smsUrl(target, namedBody), namedBody)),
                )
            }
            return LocalIntent.Reply(
                if (fr) "À qui dois-je écrire ? Dis-moi un nom ou un numéro."
                else "Who should I text? Tell me a name or a number.",
            )
        }

        // Multi-fenêtrage : avant OPEN_RE, sinon « mets WhatsApp en écran
        // partagé » serait pris pour un simple lancement d'application, et la
        // demande de volet serait silencieusement perdue.
        if (SPLIT_HINT.containsMatchIn(text) && text.length < 90) {
            val (first, second) = splitTargets(text)
            if (first.isNotEmpty()) return LocalIntent.SplitScreen(first, second)
        }
        if (FLOAT_HINT.containsMatchIn(text) && text.length < 90) {
            val target = floatingTarget(text)
            if (target.isNotEmpty()) return LocalIntent.FloatingWindow(target)
        }

        // Réglages système : avant OPEN_RE, sinon « paramètres Wi-Fi » serait
        // pris pour un nom d'application introuvable.
        settingsKeyOf(text)?.let { return LocalIntent.DeviceSettings(it) }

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

        // Actualités : avant la recherche web, pour que « cherche actualité
        // Sénégal » ouvre Google News et non une recherche générique.
        NEWS_RE.find(text)?.let { m ->
            val topic = newsTopic(m.groupValues[1], m.groupValues[2])
            return LocalIntent.Reply(
                when {
                    topic.isEmpty() -> if (fr) "J'ouvre les actualités." else "Opening the news."
                    fr -> "Voici les actualités sur « $topic »."
                    else -> "Here's the news about “$topic”."
                },
                listOf(
                    ClientAction.Search(
                        topic.ifEmpty { if (fr) "actualités" else "news" },
                        if (topic.isEmpty()) NEWS_HOME else googleNewsUrl(topic, locale),
                    ),
                ),
            )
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
