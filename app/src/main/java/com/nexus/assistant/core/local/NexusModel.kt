package com.nexus.assistant.core.local

import kotlinx.serialization.Serializable

/** Langue de l'interface et des réponses (zip : copy.ts FR/EN). */
@Serializable
enum class Locale { FR, EN }

/** Ton de la voix IA (zip : Personality). */
@Serializable
enum class Personality { PRECISE, FRIENDLY, CONCISE }

/** Mode de réponses parlées (zip : VoiceMode). */
@Serializable
enum class VoiceMode { NEVER, VOICE, ALWAYS }

/**
 * Mode d'écoute vocale : les deux façons de parler à Nexus.
 *
 * [SMART_SILENCE] — silence intelligent : une question, une réponse. Nexus
 *   écoute, comprend que tu as fini de parler dès que tu te tais et envoie
 *   tout seul ; il ne rouvre pas le micro ensuite.
 * [CONTINUOUS_CALL] — appel continu : le micro reste ouvert après chaque
 *   réponse, comme au téléphone ; Nexus se tait dès que tu reprends la parole
 *   (interruption) et la conversation se termine sur STOP ou après deux
 *   silences.
 */
@Serializable
enum class VoiceSessionMode { SMART_SILENCE, CONTINUOUS_CALL }

/** États du Core (zip : CoreState). */
enum class CoreState { IDLE, LISTENING, THINKING, SPEAKING, EXECUTING, ERROR }

/**
 * Une action produite par un intent local ou par le cloud, exactement le
 * modèle [ClientAction] du zip : timer, reminder, open, memory, note,
 * youtube, search, call, sms.
 */
@Serializable
sealed interface ClientAction {
    @Serializable
    data class Timer(val seconds: Int, val label: String) : ClientAction

    @Serializable
    data class Reminder(val text: String, val whenMillis: Long) : ClientAction

    /** Routine récurrente : re-programmée automatiquement après chaque déclenchement. */
    @Serializable
    data class Routine(val text: String, val whenMillis: Long, val repeat: String) : ClientAction

    @Serializable
    data class Open(val url: String, val title: String) : ClientAction

    @Serializable
    data class Memory(val fact: String) : ClientAction

    @Serializable
    data class Note(val title: String, val body: String) : ClientAction

    @Serializable
    data class Youtube(val query: String, val url: String) : ClientAction

    @Serializable
    data class Search(val query: String, val url: String) : ClientAction

    @Serializable
    data class Call(val number: String, val url: String) : ClientAction

    @Serializable
    data class Sms(val number: String, val url: String, val body: String? = null) : ClientAction
}

/** Fait mémorisé durablement (zip : MemoryFact). */
@Serializable
data class MemoryFact(
    val id: String,
    val fact: String,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Note utilisateur (zip : NoteItem). */
@Serializable
data class NoteItem(
    val id: String,
    val title: String,
    val body: String,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Rappel planifié (zip : ReminderItem). */
@Serializable
data class ReminderItem(
    val id: String,
    val text: String,
    val whenMillis: Long,
    val notified: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /** Routine récurrente : "daily" (chaque jour), "weekdays" ; null = one-shot. */
    val routine: String? = null,
)

/** Minuteur en cours (zip : TimerItem). */
@Serializable
data class TimerItem(
    val id: String,
    val label: String,
    val endsAt: Long,
)

/** Message de conversation avec ses chips d'actions (zip : ChatMessage). */
@Serializable
data class ChatLine(
    val id: String,
    val fromUser: Boolean,
    val text: String,
    val createdAt: Long = System.currentTimeMillis(),
    val imageDataBase64: String? = null,
    val actionLabels: List<String> = emptyList(),
)

/** Réglages persistés (zip : Settings). */
@Serializable
data class NexusSettings(
    val locale: Locale = Locale.FR,
    val personality: Personality = Personality.FRIENDLY,
    val voiceMode: VoiceMode = VoiceMode.VOICE,
    val userName: String = "",
    val onboarded: Boolean = false,
    /** Assistant actif en arrière-plan (service premier plan + notifications). */
    val assistantActive: Boolean = false,
    /** Activation vocale : réveil par le mot-clé « Nexus » depuis n'importe quelle app. */
    val wakeWord: Boolean = false,
    /**
     * Mode d'écoute vocale (deux modes : silence intelligent / appel continu).
     * Mémorisé ; l'écran vocal démarre l'écoute dans le mode choisi.
     */
    val voiceSession: VoiceSessionMode = VoiceSessionMode.SMART_SILENCE,
    /**
     * Ancien réglage binaire « conversation continue », conservé UNIQUEMENT
     * pour la migration : s'il était activé, [voiceSession] passe à
     * [VoiceSessionMode.CONTINUOUS_CALL] au chargement (voir NexusStore.load),
     * puis ce champ reste faux.
     */
    val voiceConversation: Boolean = false,
    /**
     * Voix de synthèse choisie (identifiant du moteur TTS) ; vide = voix par
     * défaut du système. Le catalogue est fourni par l'appareil.
     */
    val ttsVoice: String = "",
    /** Débit de lecture : 1.0 = naturelle, ~0.95 = plus posée. */
    val ttsRate: Float = 0.98f,
    /** Basculement automatique en ligne/hors ligne (réponses locales sans réseau). */
    val smartOffline: Boolean = true,
    /**
     * Moteur IA principal choisi dans les réglages (identifiant du catalogue
     * ai.AiEngineRegistry : "gemini", "groq", "xai", "openai", "openrouter",
     * "mistral", "deepseek", "cerebras", "anthropic"). Les autres moteurs
     * configurés restent en secours.
     */
    val aiProviderId: String = "gemini",
    /** Modèle personnalisé par moteur (id → nom du modèle) ; vide = défaut. */
    val aiModels: Map<String, String> = emptyMap(),
    /** Style de l'orbe : index dans le registre ui/orb.OrbStyles (0 = halo). */
    val orbStyle: Int = 0,
    /** Teinte de l'orbe (index dans ui.orb.OrbPalettes.list). */
    val orbTheme: Int = 0,
    /**
     * Orbe dynamique : la couleur de l'orbe suit l'état réel de Nexus
     * (cyan en écoute, violet en réflexion, saumon quand il parle, vert à
     * l'exécution d'une action, rouge en panne). Activé par défaut ; désactivé,
     * l'orbe garde la teinte choisie en toutes circonstances.
     */
    val orbDynamic: Boolean = true,
    /**
     * Logo au centre de l'orbe : le « N » en cristal facetté, petit et
     * translucide (≈ un quart du rayon) pour ne jamais masquer l'animation.
     * Désactivable d'un geste dans le sélecteur d'orbe.
     */
    val orbLogo: Boolean = true,
    /**
     * Catégories d'actions sensibles déjà autorisées globalement (identifiants
     * de core.agent.ActionCategory : "calls", "messages", "email",
     * "calendar"). L'autorisation est demandée une seule fois, au premier
     * essai d'une catégorie ; ensuite ses actions partent directement.
     */
    val approvedCategories: Set<String> = emptySet(),

    // --- Parties 6/7 : commandes avancées et fonctions Jarvis ----------------

    /** Ton des réponses : automatique (selon le contexte), formel ou détendu. */
    val tone: ResponseTone = ResponseTone.AUTO,
    /** Seuil d'alerte batterie en pourcentage ; null = surveillance désactivée. */
    val batteryGuard: Int? = null,
    /** Filtre de voix : n'obéit qu'à la voix enrôlée quand il est activé. */
    val voiceGate: Boolean = false,
    /** Mot-clé d'urgence (« au secours ») déclenchant l'action d'urgence. */
    val emergencyKeyword: String = "",
    /** Contact appelé/message sans confirmation quand le mot-clé est prononcé. */
    val emergencyContact: String = "",
    /** "call" ou "sms" : action d'urgence. */
    val emergencyAction: String = "call",

    // --- Agents spécialisés ---------------------------------------------------

    /**
     * Rôles spécialisés (code, débogage, plan, tests, revue, recherche) sur
     * les commandes qui en profitent. Désactivable : le chemin précédent est
     * alors strictement conservé.
     */
    val specialistsEnabled: Boolean = true,

    /**
     * Missions multi-agents (plan → réponse → vérification), déclenchées
     * UNIQUEMENT par « mission : … ». Désactivé par défaut : trois appels IA.
     */
    val specialistPipeline: Boolean = false,
)

/** Commande média standard (gateway MediaControllerGateway). */
@Serializable
enum class MediaCommand { PLAY, PAUSE, NEXT, PREVIOUS }

/**
 * Flux de volume Android réellement adressable par Nexus.
 * [MEDIA] = musique/vidéo, [RING] = sonnerie, [ALARM] = alarmes.
 */
enum class VolumeStream { MEDIA, RING, ALARM }

/** Sens d'un ajustement (volume ou luminosité). */
enum class VolumeStep { UP, DOWN }

/** Résultat d'un intent local (zip : LocalIntent). */
sealed interface LocalIntent {
    /** Réponse immédiate, avec actions éventuelles. */
    data class Reply(val text: String, val actions: List<ClientAction> = emptyList()) : LocalIntent

    /** Météo à charger en réseau (zip : { type: "weather", location }). */
    data class Weather(val location: String) : LocalIntent

    /** Stop / silence. */
    data object Stop : LocalIntent

    // --- Phase actions Android étendues ------------------------------------

    /** Ouvrir une application installée par son nom (résolution PackageManager). */
    data class OpenApp(val name: String) : LocalIntent

    /** Contrôle du média courant (lecture/pause/suivant/précédent). */
    data class MediaControl(val command: MediaCommand) : LocalIntent

    // --- Contrôle réel du téléphone (volume, luminosité, batterie, stockage) --

    /**
     * Volume d'un flux réglé à un pourcentage explicite (« volume à 60 % »).
     * Le pourcentage appliqué est relu après coup : Nexus annonce la valeur
     * RÉELLE, jamais celle qu'il a demandée.
     */
    data class SetVolume(val stream: VolumeStream, val percent: Int) : LocalIntent

    /** Volume d'un flux ajusté par crans (« monte le volume »). */
    data class AdjustVolume(val stream: VolumeStream, val step: VolumeStep, val clicks: Int = 1) : LocalIntent

    /** Coupe ou rétablit le son d'un flux (« coupe la sonnerie »). */
    data class MuteVolume(val stream: VolumeStream, val muted: Boolean) : LocalIntent

    /** Luminosité de l'écran à un pourcentage (« luminosité à 40 % »). */
    data class SetBrightness(val percent: Int) : LocalIntent

    /** Luminosité ajustée par palier (« baisse la luminosité »). */
    data class AdjustBrightness(val step: VolumeStep) : LocalIntent

    /** Niveau de batterie et état de charge (lecture seule, sans permission). */
    data object BatteryStatus : LocalIntent

    /** Espace de stockage interne disponible (lecture seule). */
    data object StorageStatus : LocalIntent

    /** Événement calendrier natif (gateway CalendarLauncher). */
    data class CalendarEvent(val title: String, val startMillis: Long, val endMillis: Long) : LocalIntent

    /**
     * Lecture de l'agenda réel par CalendarContract (« qu'est-ce que j'ai
     * demain ? »). [question] porte la période demandée ; Nexus répond avec les
     * événements réellement lus, jamais d'un résumé inventé.
     */
    data class Agenda(val question: String) : LocalIntent

    /**
     * Alarme système à une heure absolue (« mets une alarme à 7h30 »).
     * Pré-remplie dans l'application Horloge : l'utilisateur valide lui-même,
     * Nexus ne programme jamais de réveil sans confirmation visible.
     */
    data class Alarm(val hour: Int, val minute: Int) : LocalIntent

    /**
     * Ouverture d'un réglage Android (« ouvre les paramètres Wi-Fi »).
     * [key] suit les mêmes valeurs que DeviceManager : wifi, bluetooth,
     * network, location, display, sound, data, app_details, general.
     */
    data class DeviceSettings(val key: String) : LocalIntent

    /** Lire ce qui est affiché à l'écran (accessibilité). */
    data object ReadScreen : LocalIntent

    /** Toucher l'élément visible portant ce texte. */
    data class TapOn(val label: String) : LocalIntent

    /** Action globale d'accessibilité (retour/accueil/récents). */
    data class GlobalAction(val kind: com.nexus.assistant.core.vision.ScreenAction) : LocalIntent

    /**
     * Écran partagé : [first] et, si fournie, [second] côte à côte
     * (« mets WhatsApp et Chrome en écran partagé »).
     */
    data class SplitScreen(val first: String, val second: String? = null) : LocalIntent

    /** Fenêtre flottante : l'application [name] en petite fenêtre déplaçable. */
    data class FloatingWindow(val name: String) : LocalIntent

    /**
     * Lecture et réponse aux messages d'UNE application
     * (« vérifie les messages WhatsApp d'aujourd'hui et propose des réponses »).
     * [instruction] conserve la consigne exacte pour le résumé ; rien n'est
     * envoyé sans validation de l'utilisateur.
     */
    data class Messages(
        val channel: com.nexus.assistant.core.messages.MessageChannel,
        val instruction: String,
    ) : LocalIntent

    /** Mission pour l'agent autonome : planifier puis enchaîner. */
    data class AgentRun(val goal: String) : LocalIntent

    /**
     * Partie 6 : commande du catalogue `QuickCommandEngine` (radio, silence,
     * caméra, notifications, listes, fichiers, IA spécialisée…).
     */
    data class Quick(val command: com.nexus.assistant.core.tools.QuickCommand) : LocalIntent
}

/** Libellé d'une action pour les chips (zip : actionChipLabel). */
fun ClientAction.chipLabel(locale: Locale): String = when (this) {
    is ClientAction.Timer -> if (locale == Locale.FR) "Minuteur · $label" else "Timer · $label"
    is ClientAction.Reminder -> if (locale == Locale.FR) "Rappel · $text" else "Reminder · $text"
    is ClientAction.Routine -> if (locale == Locale.FR) "Routine $repeat · $text" else "Routine $repeat · $text"
    is ClientAction.Open -> title
    is ClientAction.Memory -> if (locale == Locale.FR) "Mémorisé" else "Remembered"
    is ClientAction.Note -> if (locale == Locale.FR) "Note · $title" else "Note · $title"
    is ClientAction.Youtube -> "YouTube · $query"
    is ClientAction.Search -> if (locale == Locale.FR) "Recherche · $query" else "Search · $query"
    is ClientAction.Call -> if (locale == Locale.FR) "Appel · $number" else "Call · $number"
    is ClientAction.Sms -> "SMS · $number"
}
