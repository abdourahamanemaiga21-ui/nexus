package com.nexus.assistant.core.tools

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Partie 6 — catalogue des nouvelles commandes.
 *
 * Ce fichier est volontairement PUR (aucune dépendance Android) : il traduit
 * une phrase FR/EN en une [QuickCommand] typée, et calcule les valeurs qui
 * peuvent l'être hors Android (conversions, pourcentages, devises, délais).
 * L'exécution réelle (AudioManager, MediaStore, AlarmManager, IA…) vit dans
 * `android/` et dans le ViewModel : le parseur ne prétend jamais avoir agi.
 *
 * Aucune commande n'est inventée : quand la phrase ne correspond à rien,
 * [QuickCommandEngine.match] retourne null et le tour part vers l'IA.
 */
sealed interface QuickCommand {

    /** Radio à basculer (Wi-Fi, Bluetooth, données mobiles, mode avion). */
    data class ToggleRadio(val radio: Radio, val on: Boolean?) : QuickCommand

    /** Silencieux / ne pas déranger / sonnerie normale. */
    data class Silence(val mode: SilenceMode) : QuickCommand

    /** Photo, vidéo ou enregistrement audio. */
    data class Camera(val mode: CaptureMode) : QuickCommand

    /** Lire à voix haute l'écran courant ou une page web. */
    data class ReadAloud(val url: String?) : QuickCommand

    /** Liste de courses / de tâches : ajouter, lire, vider. */
    data class ListOp(val list: ListKind, val op: ListAction, val text: String?) : QuickCommand

    /** Notifications récentes, éventuellement d'une seule application. */
    data class Notifications(val app: String?) : QuickCommand

    /** Message vocal WhatsApp : Nexus ouvre la conversation, l'utilisateur parle. */
    data class WhatsAppVoice(val contact: String) : QuickCommand

    /** Envoi différé d'un SMS (AlarmManager + SmsManager). */
    data class ScheduledMessage(
        val recipient: String,
        val body: String,
        val atMillis: Long,
    ) : QuickCommand

    /** Recherche d'un fichier ou d'une photo dans le stockage partagé. */
    data class FindFile(val query: String, val imagesOnly: Boolean = false) : QuickCommand

    /** Identification des plus gros consommateurs d'espace. */
    data object FreeSpace : QuickCommand

    /** Verrouillage de l'écran (accessibilité) ou mode sécurisé. */
    data class LockScreen(val secure: Boolean) : QuickCommand

    /** Résumé du jour : agenda + météo + actualités. */
    data object DailySummary : QuickCommand

    /**
     * Tâche confiée à l'IA avec un prompt spécialisé (code, traduction,
     * résumé, revue de sécurité…). [input] est le texte exact de l'utilisateur
     * ou le contenu d'écran ; rien n'est reformulé avant l'envoi.
     */
    data class AiTask(val kind: AiTaskKind, val input: String) : QuickCommand

    /** Réponse calculée localement (conversion, pourcentage) : rien à exécuter. */
    data class LocalAnswer(val fr: String, val en: String) : QuickCommand

    /** Détection d'arnaque / lien suspect, locale puis IA si besoin. */
    data class ScamCheck(val text: String) : QuickCommand

    /** Conversion de devise (taux récupéré en ligne, jamais inventé). */
    data class Currency(val amount: Double, val from: String, val to: String) : QuickCommand

    /** Seuil de surveillance batterie (notification d'économie d'énergie). */
    data class BatteryGuard(val threshold: Int) : QuickCommand

    /** Dernières commandes exécutées. */
    data object CommandHistory : QuickCommand

    /** « fais ça dans dix minutes » : la phrase est rejouée plus tard. */
    data class Deferred(val text: String, val delayMillis: Long) : QuickCommand

    /** Apprend une phrase personnalisée associée à une action. */
    data class LearnCommand(val phrase: String, val action: String) : QuickCommand

    /** Exécute une routine nommée (« routine du matin »). */
    data class RunRoutine(val name: String) : QuickCommand

    /**
     * Crée une routine nommée à partir d'une phrase (« crée une routine du
     * matin : ouvre WhatsApp puis mets un minuteur de 5 minutes »). Les étapes
     * sont des phrases Nexus ordinaires : elles sont rejouées telles quelles.
     */
    data class CreateRoutine(val name: String, val steps: List<String>) : QuickCommand

    /** Auto-diagnostic : quelles fonctions répondent réellement. */
    data object Diagnostic : QuickCommand
}

enum class Radio { WIFI, BLUETOOTH, MOBILE_DATA, AIRPLANE }

enum class SilenceMode { SILENT, VIBRATE, NORMAL, DO_NOT_DISTURB }

enum class CaptureMode { PHOTO, VIDEO, AUDIO }

enum class ListKind { SHOPPING, TASKS }

enum class ListAction { ADD, SHOW, CLEAR }

enum class AiTaskKind {
    TRANSLATE,
    DEFINE,
    EXPLAIN_ERROR,
    EXPLAIN_CODE,
    WRITE_CODE,
    REVIEW_CODE,
    CONVERT_ALGORITHM,
    EXPLAIN_COMMAND,
    SECURITY_REVIEW,
    SUMMARIZE,
    LIVE_TRANSLATE,
    PRICE_COMPARE,
    /** Scan d'un document à la caméra : l'image est jointe par l'UI. */
    SCAN_DOCUMENT,
    /** Reconnaissance d'objet / code-barres / QR à la caméra. */
    RECOGNIZE_OBJECT,
}

/**
 * Parseur des commandes de la Partie 6.
 *
 * Les règles sont ordonnées du plus spécifique au plus générique : « mets le
 * téléphone en silencieux » ne doit pas être pris pour un réglage de volume,
 * et « explique cette erreur » ne doit pas partir comme une recherche web.
 */
object QuickCommandEngine {

    // --- Contrôle du téléphone ------------------------------------------------

    private val WIFI_RE = regex("(?:active|d[ée]sactive|allume|[ée]teins|coupe|enable|disable|turn on|turn off)\\s+(?:le\\s+|la\\s+|les\\s+|the\\s+)?(?:wi-?fi|wifi)")
    private val BLUETOOTH_RE = regex("(?:active|d[ée]sactive|allume|[ée]teins|coupe|enable|disable|turn on|turn off)\\s+(?:le\\s+|la\\s+|the\\s+)?bluetooth")
    private val DATA_RE = regex("(?:active|d[ée]sactive|allume|[ée]teins|coupe|enable|disable|turn on|turn off)\\s+(?:les\\s+|la\\s+|the\\s+)?(?:donn[ée]es\\s+mobiles?|donn[ée]es\\s+cellulaires?|mobile\\s+data|data)")
    private val AIRPLANE_RE = regex("(?:active|d[ée]sactive|allume|[ée]teins|enable|disable|turn on|turn off)\\s+(?:le\\s+|the\\s+)?mode\\s+avion|(?:avion|airplane)\\s+mode")
    private val OFF_RE = regex("(?:d[ée]sactive|d[ée]sactiver|[ée]teins|eteins|coupe|couper|disable|turn off|off)")

    private val DND_RE = regex("(?:ne\\s+pas\\s+d[ée]ranger|do\\s+not\\s+disturb|dnd)")
    private val SILENT_RE = regex("(?:silencieux|silencieuse|mute|silent)")
    private val VIBRATE_RE = regex("(?:vibreur|vibration|vibrate)")
    private val NORMAL_RE = regex(
        "(?:remets?|r[ée]active|active|mets|enable|turn\\s+on)\\s+(?:la\\s+|le\\s+|the\\s+)?" +
            "(?:sonnerie\\s+normale|sonnerie|son\\s+normal|ringer)",
    )

    /**
     * Photo : une phrase de CAPTURE explicite, jamais le mot « photo » isolé.
     * (« explique la photosynthèse » ou « cherche une photo de facture » ne
     * doivent pas ouvrir l'appareil photo — c'était le cas auparavant.)
     */
    private val PHOTO_RE = regex(
        "(?:prends?|prendre|take|capture)\\s+(?:moi\\s+)?(?:une\\s+|a\\s+)?(?:photo|picture)" +
            "|(?:ouvre|lance|open|start|d[ée]marre)\\s+(?:l['’]\\s*)?(?:appareil\\s+photo|cam[ée]ra|camera)" +
            "|^\\s*photo\\s*$",
    )
    private val VIDEO_RE = regex(
        "(?:enregistre|prends?|lance|d[ée]marre|record|take|start)\\s+(?:moi\\s+)?(?:une\\s+|a\\s+)?" +
            "(?:vid[ée]o|video|enregistrement\\s+vid[ée]o)",
    )
    private val AUDIO_REC_RE = regex(
        "(?:enregistre|d[ée]marre|lance|record|start)\\s+(?:moi\\s+)?(?:un\\s+|a\\s+)?" +
            "(?:audio|son|m[ée]mo\\s+vocal|voice\\s+memo|audio\\s+recording)",
    )

    private val READ_ALOUD_RE = regex("\\b(?:lis|lit|read)\\s+(?:moi\\s+)?(?:(?:à|a)\\s+voix\\s+haute\\s+)?(?:cette\\s+page|la\\s+page|le\\s+document|le\\s+texte|this\\s+page|the\\s+page|aloud)(?:\\s+(?:à|a)\\s+voix\\s+haute)?")
    private val URL_RE = regex("""https?://\S+""")

    private val LIST_ADD_RE = regex("(?:ajoute|add|mets)\\s+(.+?)\\s+(?:à|a|dans|in|to)\\s+(?:la\\s+|ma\\s+|mon\\s+|my\\s+)?(?:liste\\s+(?:de\\s+courses|des?\\s+t[âa]ches?)|shopping\\s+list|todo\\s+list|task\\s+list)")
    private val LIST_ADD_SHORT_RE = regex("(?:ajoute|add|mets)\\s+(.+?)\\s+(?:à|a|dans|in|to)\\s+(?:la\\s+|ma\\s+|mon\\s+|my\\s+)?(?:courses|t[âa]ches?|todo)")
    private val LIST_SHOW_RE = regex("(?:lis|montre|affiche|read|show|what(?:'s| is) on)\\s+(?:moi\\s+)?(?:la\\s+|ma\\s+|mon\\s+|my\\s+)?(?:liste\\s+(?:de\\s+courses|des?\\s+t[âa]ches?)|shopping\\s+list|todo\\s+list|task\\s+list)")
    private val LIST_CLEAR_RE = regex("(?:vide|efface|supprime|clear|empty)\\s+(?:la\\s+|ma\\s+|mon\\s+|my\\s+)?(?:liste\\s+(?:de\\s+courses|des?\\s+t[âa]ches?)|shopping\\s+list|todo\\s+list|task\\s+list)")

    private val NOTIF_RE = regex("(?:lis|lit|read)\\s+(?:moi\\s+)?(?:mes\\s+|my\\s+)?notifications?(?:\\s+(?:de|de\\s+la|de\\s+l['’]|from|for)\\s+(.+))?")
    /**
     * Message vocal WhatsApp. Deux groupes : le mot « whatsapp » (facultatif)
     * puis le CONTACT. Le code lit le groupe 2 : le groupe 1 doit donc exister
     * même quand « whatsapp » n'est pas dit — sinon toute phrase de ce type
     * levait « No group 2 » et tombait dans l'erreur interne.
     */
    private val WA_VOICE_RE = regex(
        "(?:envoie|send)\\s+(?:un\\s+|a\\s+)?(?:message\\s+vocal|vocal|voice\\s+(?:message|note))\\s+" +
            "(?:à|a|to)\\s+(?:(whatsapp)\\s+(?:à|a|to)\\s+)?(.+)",
    )

    private val SCHEDULED_MSG_RE = regex(
        "(?:envoie|send)\\s+(?:un\\s+|a\\s+)?(?:sms|message|text)\\s+(?:à|a|to)\\s+(.+?)\\s+" +
            "(?:dans|in)\\s+(\\d+)\\s*(minutes?|mins?|heures?|hours?|h|secondes?|secs?|s)\\b(?:\\s+(?:disant|pour dire|saying|:)\\s*(.+))?",
    )

    /**
     * Recherche d'un fichier/photo : un VERBE de recherche est exigé, et le mot
     * média fait partie de la requête (« cherche la photo de facture » →
     * facture, images seules).
     */
    private val FIND_FILE_RE = regex(
        "(?:cherche|recherche|trouve|retrouve|find|search|o[ùu]\\s+est)\\s+(?:moi\\s+)?" +
            "(?:le\\s+|la\\s+|les\\s+|l['’]\\s*|un\\s+|une\\s+|the\\s+)?" +
            "(?:fichier|photo|image|file|picture|document|vid[ée]o)\\s+" +
            "(?:de\\s+|du\\s+|des\\s+|d['’]\\s*|of\\s+)?(.+)",
    )
    private val FREE_SPACE_RE = regex("(?:lib[èe]re|lib[ée]rer|fais\\s+de\\s+la\\s+place|free\\s+(?:up\\s+)?space|espace\\s+libre|stockage\\s+plein)")
    private val LOCK_RE = regex(
        "(?:verrouille|verrouiller|bloque|lock)\\s+(?:l['’]\\s*)?" +
            "(?:[ée]cran|le\\s+t[ée]l[ée]phone|the\\s+screen|screen|phone)",
    )
    private val SECURE_RE = regex("(?:mode\\s+s[ée]curis[ée]|secure\\s+mode)")

    /**
     * Résumé du jour : uniquement sur une DEMANDE explicite.
     *
     * « ma journée » / « my day » tout seuls ont été retirés : ces mots
     * apparaissent dans des phrases ordinaires (« ma journée était dure »,
     * « bonne journée »), qui déclenchaient alors un résumé complet — agenda,
     * météo, actualités — et donc, sans permission calendrier, la phrase
     * « autorise l'accès au calendrier » en réponse à n'importe quoi. Le
     * résumé ne part plus que si l'utilisateur le demande vraiment.
     */
    private val DAILY_RE = regex(
        "(?:r[ée]sum[ée]\\s+du\\s+jour|briefing|daily\\s+briefing|" +
            "fais\\s+(?:moi\\s+)?(?:le\\s+point|un\\s+r[ée]sum[ée])\\s+(?:sur|de)\\s+ma\\s+journ[ée]e|" +
            "r[ée]sume(?:-moi)?\\s+ma\\s+journ[ée]e|point\\s+sur\\s+ma\\s+journ[ée]e|" +
            "(?:give\\s+me\\s+)?(?:a\\s+)?(?:daily|day)\\s+briefing|summari[sz]e\\s+my\\s+day)",
    )

    // --- Programmation / IA ---------------------------------------------------

    private val TRANSLATE_RE = regex("(?:traduis|traduire|translate)\\s+(.+?)(?:\\s+(?:en|to|in)\\s+(fran[çc]ais|anglais|english|french|espagnol|spanish|allemand|german|arabe|arabic|bambara|peul|wolof|chinois|chinese|italien|italian|portugais|portuguese))?$")
    /**
     * Définition : seules les formulations qui DEMANDENT une définition.
     * « qu'est-ce que » est volontairement absent : « qu'est-ce que j'ai
     * demain ? » est une question d'agenda, pas une définition de mot.
     */
    private val DEFINE_RE = regex(
        "(?:d[ée]finis|d[ée]finir|d[ée]finition\\s+de|define|que\\s+signifie|qu['’]est[- ]ce\\s+que\\s+c['’]est|what\\s+does)\\s+" +
            "(?:le\\s+mot\\s+|the\\s+word\\s+|means?\\s+)?(.+)$",
    )
    private val EXPLAIN_ERROR_RE = regex("(?:explique|explain|lis|read)\\s+(?:moi\\s+)?(?:cette\\s+|this\\s+)?(?:erreur|error|exception|stack\\s?trace|crash)")
    private val EXPLAIN_CODE_RE = regex("(?:explique|explain)\\s+(?:moi\\s+)?(?:ce\\s+|this\\s+)?(?:code|script|fonction|function)(?:\\s+ligne\\s+par\\s+ligne|\\s+line\\s+by\\s+line)?")
    private val WRITE_CODE_RE = regex("(?:[ée]cris|write|g[ée]n[èe]re|generate)\\s+(?:moi\\s+)?(?:une\\s+|a\\s+)?(?:fonction|function|script|programme|class|classe|code)\\b[\\s:]*(.*)$")
    private val REVIEW_CODE_RE = regex("(?:revois|review|am[ée]liore|improve|critique)\\s+(?:ce\\s+|this\\s+)?(?:fichier|file|code)")
    private val CONVERT_ALGO_RE = regex("(?:convertis|convert|traduis|translate)\\s+(?:cet\\s+|this\\s+)?(?:algorithme|algorithm|code|fonction|function)\\s+(?:de|from)\\s+(\\w+)\\s+(?:vers|en|to|into)\\s+(\\w+)")
    private val EXPLAIN_CMD_RE = regex("(?:explique|explain)\\s+(?:moi\\s+)?(?:la\\s+|the\\s+)?commande\\s+(?:git|gradle|termux|bash|shell)\\b[\\s:]*(.*)$")
    private val GENERATE_CMD_RE = regex("(?:g[ée]n[èe]re|generate|donne|give)\\s+(?:moi\\s+)?(?:une\\s+|a\\s+)?commande\\s+(git|gradle|termux|bash|shell)\\b[\\s:]*(.*)$")
    private val SECURITY_REVIEW_RE = regex("(?:revue\\s+de\\s+s[ée]curit[ée]|security\\s+review|audit\\s+de\\s+s[ée]curit[ée])")
    private val SCAN_DOC_RE = regex("(?:scanne|scan)\\s+(?:ce\\s+|this\\s+)?(?:document|doc|papier|paper)")
    private val RECOGNIZE_RE = regex("(?:reconnais|identifie|recognize|identify)\\s+(?:cet\\s+|this\\s+)?(?:objet|object|code[- ]barre|barcode|qr|qrcode)")
    /**
     * QR / code-barres : même tâche que la reconnaissance d'objet, mais le
     * décodeur local passe en premier (« code » dans l'entrée) — un code se lit
     * hors ligne, sans demander à l'IA d'inventer ce qu'elle ne voit pas.
     */
    private val QR_RE = regex(
        "(?:reconnais|identifie|recognize|identify|scanne|scan|lis|read)\\s+(?:ce\\s+|cet\\s+|this\\s+)?" +
            "(?:qr\\s*-?\\s*code|qrcode|qr|code[- ]barre|barcode)",
    )
    private val LIVE_TRANSLATE_RE = regex("(?:traduis\\s+en\\s+direct|traduis\\s+ce\\s+qui\\s+est\\s+affich[ée]|live\\s+translate|translate\\s+the\\s+screen)")
    private val SUMMARIZE_RE = regex("(?:r[ée]sume|summari[sz]e|summary)\\s+(?:moi\\s+)?(?:cet\\s+|this\\s+)?(?:article|page|texte|document|article|page|text)")
    private val PRICE_RE = regex("(?:compare|comparer|compare)\\s+(?:les\\s+)?prix\\s+(?:de|du|des|for|of)\\s+(.+)|(?:prix\\s+le\\s+moins\\s+cher\\s+pour|cheapest\\s+price\\s+for)\\s+(.+)")
    private val SCAM_RE = regex("(?:arnaque|scam|phishing|hame[çc]onnage|lien\\s+suspect|suspect\\s+link)")

    private val CURRENCY_RE = regex(
        "(?:convertis|convert|combien\\s+font?|how\\s+much\\s+is)\\s+(\\d+(?:[.,]\\d+)?)\\s*" +
            "(eur|euros?|usd|dollars?|xof|fcfa|f\\s*cfa|gbp|livres?|mad|dirhams?|cad|cfa)\\s+" +
            "(?:en|in|to|vers)\\s+(eur|euros?|usd|dollars?|xof|fcfa|f\\s*cfa|gbp|livres?|mad|dirhams?|cad|cfa)",
    )
    private val UNIT_HINT_RE = regex("(?:convertis|convert|combien\\s+font?|how\\s+much\\s+is)\\s+-?\\d")
    private val PERCENT_HINT_RE = regex("(?:combien\\s+font?|calcule|what\\s+is|what's)\\s+\\d+(?:[.,]\\d+)?\\s*%")

    private val BATTERY_GUARD_RE = regex("(?:pr[ée]viens?[- ]moi|avertis[- ]moi|alert(?:e)?\\s+me|warn\\s+me)\\s+(?:quand\\s+la\\s+|when\\s+the\\s+)?batterie\\s+(?:descend|passe|is|drops|goes)\\s+(?:sous|en\\s+dessous\\s+de|below|under)?\\s*(\\d{1,3})\\s*%?")
    private val BATTERY_LOW_DEFAULT_RE = regex("(?:surveille|monitor|watch)\\s+(?:la\\s+|the\\s+)?batterie")
    private val HISTORY_RE = regex("(?:historique\\s+des\\s+commandes|derni[èe]res\\s+commandes|command\\s+history|recent\\s+commands)")
    private val DEFERRED_RE = regex(
        "(?:fais|ex[ée]cute|lance|do|run)\\s+(.+?)\\s+(?:dans|in)\\s+(\\d+)\\s*(minutes?|mins?|heures?|hours?|h|secondes?|secs?|s)\\b",
    )
    private val LEARN_RE = regex(
        "(?:apprends|learn|retiens)\\s+(?:que\\s+)?(?:quand\\s+je\\s+dis\\s+|when\\s+i\\s+say\\s+)[\"«“]?(.+?)[\"»”]?\\s*[,:=]?\\s*(?:fais|lance|ex[ée]cute|do|run)\\s+(.+)",
    )
    private val ROUTINE_RE = regex("(?:lance|d[ée]marre|ex[ée]cute|run|start)\\s+(?:la\\s+|ma\\s+|the\\s+)?(?:routine\\s+(?:du\\s+|de\\s+|des\\s+|d['’])?|routine\\s+)(.+)")

    /**
     * Création d'une routine nommée : « crée une routine du matin : étape 1,
     * étape 2 ». Le nom vient avant le séparateur, les étapes après.
     */
    private val CREATE_ROUTINE_RE = regex(
        "(?:cr[ée]e|cr[ée]er|enregistre|ajoute|create|save)\\s+(?:moi\\s+)?(?:une\\s+|la\\s+|a\\s+|the\\s+)?routine\\s+" +
            "(?:du\\s+|de\\s+|des\\s+|d['’]|la\\s+|ma\\s+|mon\\s+|the\\s+)?([^:;\\-–]+?)\\s*[:;\\-–]\\s*(.+)",
    )

    /** Forme anglaise : le nom précède « routine » (« a morning routine: … »). */
    private val CREATE_ROUTINE_EN_RE = regex(
        "(?:create|save|add)\\s+(?:me\\s+)?(?:a\\s+|an\\s+|the\\s+)?([^:;]+?)\\s+routine\\s*[:;]\\s*(.+)",
    )

    /** Séparateurs des étapes d'une routine (« puis », « ensuite », « then »…). */
    private val STEP_SPLIT_RE = regex("\\s*(?:,|;|puis|ensuite|et\\s+ensuite|apr[èe]s\\s+[çc]a|and\\s+then|then|and)\\s*")
    private val DIAGNOSTIC_RE = regex("(?:auto[- ]?diagnostic|diagnostic|self[- ]?test|qu['’]est[- ]ce\\s+qui\\s+marche|what\\s+works)")

    /**
     * Correspondance phrase → commande. [nowMillis] sert uniquement aux
     * commandes différées (aucune horloge implicite ici).
     */
    fun match(raw: String, nowMillis: Long = System.currentTimeMillis()): QuickCommand? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase()

        // 1. Commandes les plus spécifiques (« apprends que quand je dis… »).
        LEARN_RE.find(text)?.let { m ->
            val phrase = m.groupValues[1].trim().trim('"', '«', '»', '“', '”')
            val action = m.groupValues[2].trim()
            if (phrase.isNotEmpty() && action.isNotEmpty()) return QuickCommand.LearnCommand(phrase, action)
        }
        if (SCHEDULED_MSG_RE.containsMatchIn(text)) {
            val m = SCHEDULED_MSG_RE.find(text)!!
            val delay = secondsOf(m.groupValues[2].toIntOrNull() ?: 0, m.groupValues[3]) * 1000L
            val recipient = m.groupValues[1].trim()
            val body = m.groupValues.getOrNull(4)?.trim().orEmpty()
            if (recipient.isNotEmpty() && delay > 0) {
                return QuickCommand.ScheduledMessage(recipient, body, nowMillis + delay)
            }
        }
        DEFERRED_RE.find(lower)?.let { m ->
            val what = m.groupValues[1].trim()
            val delay = secondsOf(m.groupValues[2].toIntOrNull() ?: 0, m.groupValues[3]) * 1000L
            // On évite de capturer « fais ça dans 10 minutes » comme commande
            // différée vide, et de doubler les rappels existants.
            val isReminder = Regex("(?:rappel|reminder|alarme|alarm|minuteur|timer)").containsMatchIn(what)
            if (what.isNotEmpty() && delay > 0 && !isReminder) {
                return QuickCommand.Deferred(what, delay)
            }
        }
        if (DAILY_RE.containsMatchIn(lower)) return QuickCommand.DailySummary
        if (DIAGNOSTIC_RE.containsMatchIn(lower)) return QuickCommand.Diagnostic
        if (HISTORY_RE.containsMatchIn(lower)) return QuickCommand.CommandHistory
        if (SCAM_RE.containsMatchIn(lower)) {
            // Le texte à vérifier est la phrase entière : le détecteur local
            // cherche les liens et les signaux, l'IA explique ensuite.
            return QuickCommand.ScamCheck(text)
        }
        SCAN_DOC_RE.find(lower)?.let { return QuickCommand.AiTask(AiTaskKind.SCAN_DOCUMENT, "") }
        QR_RE.find(lower)?.let { return QuickCommand.AiTask(AiTaskKind.RECOGNIZE_OBJECT, "code") }
        RECOGNIZE_RE.find(lower)?.let { return QuickCommand.AiTask(AiTaskKind.RECOGNIZE_OBJECT, "") }
        LIVE_TRANSLATE_RE.find(lower)?.let { return QuickCommand.AiTask(AiTaskKind.LIVE_TRANSLATE, "") }

        BATTERY_GUARD_RE.find(lower)?.let { m ->
            val threshold = m.groupValues[1].toIntOrNull() ?: 20
            if (threshold in 1..100) return QuickCommand.BatteryGuard(threshold)
        }
        if (BATTERY_LOW_DEFAULT_RE.containsMatchIn(lower)) return QuickCommand.BatteryGuard(20)

        CURRENCY_RE.find(lower)?.let { m ->
            val amount = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let
            return QuickCommand.Currency(amount, m.groupValues[2], m.groupValues[3])
        }
        // Conversions et pourcentages : calcul local exact, aucune IA requise.
        // La phrase est convertie telle quelle ; une unité inconnue retombe
        // sur le chemin suivant (IA), jamais sur un résultat inventé.
        if (UNIT_HINT_RE.containsMatchIn(lower)) {
            val fr = UnitConversion.convert(text, french = true)
            val en = UnitConversion.convert(text, french = false)
            if (fr != null && en != null) return QuickCommand.LocalAnswer(fr, en)
        }
        if (PERCENT_HINT_RE.containsMatchIn(lower)) {
            UnitConversion.percent(text)?.let { value ->
                return QuickCommand.LocalAnswer(fr = "Ça fait $value.", en = "That's $value.")
            }
        }

        // Réglages du téléphone : silence avant volume (pas de confusion).
        if (DND_RE.containsMatchIn(lower)) return QuickCommand.Silence(SilenceMode.DO_NOT_DISTURB)
        if (SILENT_RE.containsMatchIn(lower) && toggling(lower)) return QuickCommand.Silence(SilenceMode.SILENT)
        if (VIBRATE_RE.containsMatchIn(lower) && toggling(lower)) return QuickCommand.Silence(SilenceMode.VIBRATE)
        if (NORMAL_RE.containsMatchIn(lower) && toggling(lower)) return QuickCommand.Silence(SilenceMode.NORMAL)

        if (AIRPLANE_RE.containsMatchIn(lower)) return QuickCommand.ToggleRadio(Radio.AIRPLANE, !OFF_RE.containsMatchIn(lower))
        if (WIFI_RE.containsMatchIn(lower)) return QuickCommand.ToggleRadio(Radio.WIFI, !OFF_RE.containsMatchIn(lower))
        if (BLUETOOTH_RE.containsMatchIn(lower)) return QuickCommand.ToggleRadio(Radio.BLUETOOTH, !OFF_RE.containsMatchIn(lower))
        if (DATA_RE.containsMatchIn(lower)) return QuickCommand.ToggleRadio(Radio.MOBILE_DATA, !OFF_RE.containsMatchIn(lower))

        // Recherche d'un fichier/photo AVANT la caméra : « cherche la photo de
        // facture » est une recherche, pas une prise de vue.
        FIND_FILE_RE.find(lower)?.let { m ->
            val q = m.groupValues[1].trim()
            if (q.isNotEmpty()) {
                return QuickCommand.FindFile(q, imagesOnly = lower.contains("photo") || lower.contains("image"))
            }
        }

        if (AUDIO_REC_RE.containsMatchIn(lower)) return QuickCommand.Camera(CaptureMode.AUDIO)
        if (VIDEO_RE.containsMatchIn(lower)) return QuickCommand.Camera(CaptureMode.VIDEO)
        if (PHOTO_RE.containsMatchIn(lower)) return QuickCommand.Camera(CaptureMode.PHOTO)

        if (READ_ALOUD_RE.containsMatchIn(lower)) {
            return QuickCommand.ReadAloud(URL_RE.find(text)?.value)
        }
        if (NOTIF_RE.containsMatchIn(lower)) {
            val app = NOTIF_RE.find(lower)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
            return QuickCommand.Notifications(app)
        }
        WA_VOICE_RE.find(text)?.let { m ->
            val contact = m.groupValues[2].trim()
            if (contact.isNotEmpty()) return QuickCommand.WhatsAppVoice(contact)
        }
        if (FREE_SPACE_RE.containsMatchIn(lower)) return QuickCommand.FreeSpace
        if (SECURE_RE.containsMatchIn(lower)) return QuickCommand.LockScreen(secure = true)
        if (LOCK_RE.containsMatchIn(lower)) return QuickCommand.LockScreen(secure = false)

        LIST_ADD_RE.find(text)?.let { m ->
            return QuickCommand.ListOp(listKindOf(lower), ListAction.ADD, m.groupValues[1].trim())
        }
        LIST_ADD_SHORT_RE.find(text)?.let { m ->
            return QuickCommand.ListOp(listKindOf(lower), ListAction.ADD, m.groupValues[1].trim())
        }
        if (LIST_SHOW_RE.containsMatchIn(lower)) return QuickCommand.ListOp(listKindOf(lower), ListAction.SHOW, null)
        if (LIST_CLEAR_RE.containsMatchIn(lower)) return QuickCommand.ListOp(listKindOf(lower), ListAction.CLEAR, null)

        // Création AVANT lancement : « crée une routine… » ne doit pas être pris
        // pour « lance la routine… ».
        (CREATE_ROUTINE_RE.find(text) ?: CREATE_ROUTINE_EN_RE.find(text))?.let { m ->
            val name = m.groupValues[1].trim()
            val steps = splitRoutineSteps(m.groupValues[2])
            if (name.isNotEmpty() && steps.isNotEmpty()) return QuickCommand.CreateRoutine(name, steps)
        }

        ROUTINE_RE.find(lower)?.let { m ->
            val name = m.groupValues[1].trim()
            if (name.isNotEmpty()) return QuickCommand.RunRoutine(name)
        }

        // --- IA spécialisée ---------------------------------------------------

        if (SECURITY_REVIEW_RE.containsMatchIn(lower)) {
            return QuickCommand.AiTask(AiTaskKind.SECURITY_REVIEW, payloadAfter(text, listOf("code", ":")))
        }
        CONVERT_ALGO_RE.find(lower)?.let { m ->
            val from = m.groupValues[1]
            val to = m.groupValues[2]
            return QuickCommand.AiTask(AiTaskKind.CONVERT_ALGORITHM, "$from→$to\n${payloadAfter(text, listOf(":", "algorithme", "algorithm", "code"))}")
        }
        EXPLAIN_CMD_RE.find(lower)?.let { m ->
            val shell = m.groupValues.getOrNull(1).orEmpty()
            val body = payloadAfter(text, listOf(":"))
            return QuickCommand.AiTask(AiTaskKind.EXPLAIN_COMMAND, "$shell $body".trim())
        }
        GENERATE_CMD_RE.find(lower)?.let { m ->
            val shell = m.groupValues.getOrNull(1).orEmpty()
            val body = m.groupValues.getOrNull(2).orEmpty()
            return QuickCommand.AiTask(AiTaskKind.EXPLAIN_COMMAND, "generate $shell $body".trim())
        }
        if (EXPLAIN_ERROR_RE.containsMatchIn(lower)) {
            return QuickCommand.AiTask(AiTaskKind.EXPLAIN_ERROR, payloadAfter(text, listOf("erreur", "error", "exception", "crash")))
        }
        if (EXPLAIN_CODE_RE.containsMatchIn(lower)) {
            return QuickCommand.AiTask(AiTaskKind.EXPLAIN_CODE, payloadAfter(text, listOf("code", "script", "fonction", "function")))
        }
        if (REVIEW_CODE_RE.containsMatchIn(lower)) {
            return QuickCommand.AiTask(AiTaskKind.REVIEW_CODE, payloadAfter(text, listOf("fichier", "file", "code")))
        }
        WRITE_CODE_RE.find(text)?.let { m ->
            val description = m.groupValues.last().trim().ifBlank { payloadAfter(text, listOf("fonction", "function", "script", "programme", "code")) }
            return QuickCommand.AiTask(AiTaskKind.WRITE_CODE, description)
        }
        if (SUMMARIZE_RE.containsMatchIn(lower)) {
            return QuickCommand.AiTask(AiTaskKind.SUMMARIZE, URL_RE.find(text)?.value ?: payloadAfter(text, listOf("article", "page", "texte", "text")))
        }
        PRICE_RE.find(lower)?.let { m ->
            val product = (m.groupValues.getOrNull(1).orEmpty() + m.groupValues.getOrNull(2).orEmpty()).trim()
            if (product.isNotEmpty()) return QuickCommand.AiTask(AiTaskKind.PRICE_COMPARE, product)
        }
        TRANSLATE_RE.find(text)?.let { m ->
            val body = m.groupValues[1].trim()
            val target = m.groupValues.getOrNull(2)?.trim().orEmpty()
            if (body.isNotEmpty()) {
                return QuickCommand.AiTask(AiTaskKind.TRANSLATE, if (target.isEmpty()) body else "$target|$body")
            }
        }
        DEFINE_RE.find(text)?.let { m ->
            val word = m.groupValues[1].trim().trim('"', '«', '»')
            if (word.isNotEmpty() && word.split(' ').size <= 4) return QuickCommand.AiTask(AiTaskKind.DEFINE, word)
        }
        return null
    }

    private fun regex(pattern: String): Regex = Regex(pattern, RegexOption.IGNORE_CASE)

    /** Vrai si la phrase demande un basculement (active/désactive/coupe…). */
    private fun toggling(lower: String): Boolean =
        Regex("(?:active|d[ée]sactive|allume|[ée]teins|coupe|mets|met|passer?|mets?\\s+en|enable|disable|turn|switch|set|mode)")
            .containsMatchIn(lower)

    /** Type de liste visé ; par défaut « tâches » si le mot courses est absent. */
    private fun listKindOf(lower: String): ListKind =
        if (lower.contains("course") || lower.contains("shopping")) ListKind.SHOPPING else ListKind.TASKS

    /**
     * Texte utile après le mot-clé (code collé après « explique ce code : … »).
     * Retourne "" quand la phrase ne contient que la consigne : l'appelant
     * utilisera alors le texte de l'écran, jamais du contenu inventé.
     */
    private fun payloadAfter(text: String, markers: List<String>): String {
        val colon = text.indexOf(':')
        if (colon >= 0 && colon < text.length - 1) return text.substring(colon + 1).trim()
        val lower = text.lowercase()
        markers.forEach { marker ->
            val i = lower.indexOf(marker)
            if (i >= 0) {
                val rest = text.substring(i + marker.length).trim().trim(':', ',', '-', '—')
                if (rest.isNotEmpty()) return rest
            }
        }
        return ""
    }

    /**
     * Découpe les étapes d'une routine : « ouvre WhatsApp puis mets un
     * minuteur de 5 minutes, puis coupe la sonnerie » → 3 étapes, dans
     * l'ordre. Les séparateurs vides sont ignorés, jamais inventés.
     */
    fun splitRoutineSteps(raw: String): List<String> =
        raw.split(STEP_SPLIT_RE)
            .map { it.trim().trim('.', ',', ';', ':', '-', '–', '—') }
            .filter { it.length > 1 }

    /** Secondes d'un nombre + unité (« 10 minutes » → 600). */
    fun secondsOf(value: Int, unit: String): Long {
        val u = unit.lowercase()
        return when {
            u.startsWith("h") -> value * 3600L
            u.startsWith("s") -> value.toLong()
            else -> value * 60L
        }
    }

    fun trimNumber(value: Double): String {
        val rounded = (value * 1000).roundToLong() / 1000.0
        return if (abs(rounded - rounded.toLong()) < 1e-9) rounded.toLong().toString() else rounded.toString()
    }
}

/**
 * Conversions d'unités locales (aucune IA, aucun réseau) : longueurs, masses,
 * volumes, températures, durées et données. Retourne une phrase lisible ou
 * null si l'unité n'est pas connue — jamais un résultat approximatif caché.
 */
object UnitConversion {

    private data class Unit(val group: String, val factor: Double, val labelFr: String, val labelEn: String)

    private val units: Map<String, Unit> = buildMap {
        fun add(group: String, factor: Double, fr: String, en: String, vararg names: String) {
            val u = Unit(group, factor, fr, en)
            names.forEach { put(it, u) }
        }
        add("length", 1000.0, "kilomètre", "kilometer", "km", "kilomètre", "kilomètres", "kilometre", "kilometers", "kms")
        add("length", 1.0, "mètre", "meter", "m", "mètre", "mètres", "metre", "meters")
        add("length", 0.01, "centimètre", "centimeter", "cm", "centimètre", "centimètres", "centimeter", "centimeters")
        add("length", 0.001, "millimètre", "millimeter", "mm", "millimètre", "millimètres", "millimeter", "millimeters")
        add("length", 1609.344, "mile", "mile", "mi", "mile", "miles")
        add("mass", 1000.0, "kilogramme", "kilogram", "kg", "kilo", "kilos", "kilogramme", "kilogrammes", "kilogram", "kilograms")
        add("mass", 1.0, "gramme", "gram", "g", "gramme", "grammes", "gram", "grams")
        add("mass", 453.59237, "livre", "pound", "lb", "lbs", "livre", "livres", "pound", "pounds")
        add("volume", 1.0, "litre", "liter", "l", "litre", "litres", "liter", "liters")
        add("volume", 0.001, "millilitre", "milliliter", "ml", "millilitre", "millilitres", "milliliter", "milliliters")
        add("volume", 0.01, "centilitre", "centiliter", "cl", "centilitre", "centilitres", "centiliter", "centiliters")
        add("time", 60.0, "minute", "minute", "min", "minute", "minutes", "mins")
        add("time", 3600.0, "heure", "hour", "h", "heure", "heures", "hour", "hours")
        add("time", 1.0, "seconde", "second", "s", "seconde", "secondes", "second", "seconds")
        add("data", 1024.0, "kilo-octet", "kilobyte", "ko", "kb", "kilo-octet", "kilo-octets", "kilobyte", "kilobytes")
        add("data", 1048576.0, "méga-octet", "megabyte", "mo", "mb", "méga-octet", "méga-octets", "megabyte", "megabytes")
        add("data", 1073741824.0, "giga-octet", "gigabyte", "go", "gb", "giga-octet", "giga-octets", "gigabyte", "gigabytes")
    }

    private val pattern = Regex(
        "(?:convertis|convert|combien\\s+font?|how\\s+much\\s+is)\\s+(-?\\d+(?:[.,]\\d+)?)\\s*([a-z°]+)\\s+" +
            "(?:en|in|to|vers)\\s+([a-z°]+)",
        RegexOption.IGNORE_CASE,
    )

    /** Convertit la phrase ; null si elle n'est pas une conversion reconnue. */
    fun convert(text: String, french: Boolean = true): String? {
        val m = pattern.find(text) ?: return null
        val value = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val fromRaw = m.groupValues[2].lowercase()
        val toRaw = m.groupValues[3].lowercase()

        if (isCelsius(fromRaw) || isFahrenheit(fromRaw)) return temperature(value, fromRaw, toRaw, french)

        val from = units[fromRaw] ?: return null
        val to = units[toRaw] ?: return null
        if (from.group != to.group) return null
        val result = value * from.factor / to.factor
        val number = QuickCommandEngine.trimNumber(result)
        val start = QuickCommandEngine.trimNumber(value)
        return "$start ${label(from, value, french)} = $number ${label(to, result, french)}"
    }

    /** Libellé accordé en nombre (« 1 mètre », « 10 mètres »). */
    private fun label(unit: Unit, value: Double, french: Boolean): String {
        val base = if (french) unit.labelFr else unit.labelEn
        val singular = abs(abs(value) - 1.0) < 1e-9
        return if (singular) base else base + "s"
    }

    private fun isCelsius(u: String) = u == "c" || u == "°c" || u == "celsius"
    private fun isFahrenheit(u: String) = u == "f" || u == "°f" || u == "fahrenheit"

    private fun temperature(value: Double, from: String, to: String, french: Boolean): String? {
        if (!(isCelsius(to) || isFahrenheit(to))) return null
        val result = when {
            isCelsius(from) && isFahrenheit(to) -> value * 9 / 5 + 32
            isFahrenheit(from) && isCelsius(to) -> (value - 32) * 5 / 9
            else -> value
        }
        val number = QuickCommandEngine.trimNumber(result)
        val unit = if (isCelsius(to)) "°C" else "°F"
        return "${QuickCommandEngine.trimNumber(value)}° = $number $unit"
    }

    /** Pourcentage : « combien font 15 % de 240 ». */
    fun percent(text: String): String? {
        val m = Regex(
            "(?:combien\\s+font?|calcule|what\\s+is|what's)\\s+(\\d+(?:[.,]\\d+)?)\\s*%\\s*(?:de|of)\\s*(\\d+(?:[.,]\\d+)?)",
            RegexOption.IGNORE_CASE,
        ).find(text) ?: return null
        val p = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val of = m.groupValues[2].replace(',', '.').toDoubleOrNull() ?: return null
        return QuickCommandEngine.trimNumber(p / 100.0 * of)
    }
}
