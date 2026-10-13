package com.nexus.assistant.ui.modern

import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.core.local.Personality
import com.nexus.assistant.core.local.VoiceMode

/**
 * Textes de l'interface, portés 1:1 du zip (copy.ts FR/EN).
 * Web-only (PWA, install, preview) : volontairement absent.
 */
data class CommandItem(
    val title: String,
    val hint: String,
    val example: String,
    val instant: Boolean,
)

data class NexusCopy(
    val appName: String,
    val tagline: String,
    val stateIdle: String,
    val stateListening: String,
    val stateThinking: String,
    val stateSpeaking: String,
    val stateExecuting: String,
    val placeholder: String,
    val settings: String,
    val memory: String,
    val commands: String,
    val seeCommands: String,
    val commandsHint: String,
    val onboardingBody: String,
    val nameLabel: String,
    val namePlaceholder: String,
    val enter: String,
    val suggestions: List<String>,
    val emptyHint: String,
    val errorAi: String,
    val errorNet: String,
    val micDenied: String,
    val timerDone: String,
    val timerSet: String,
    val reminderSet: String,
    val savedMemory: String,
    val noteSaved: String,
    val settingsName: String,
    val settingsLang: String,
    val settingsVoice: String,
    val settingsPersona: String,
    val voiceNever: String,
    val voiceOnMic: String,
    val voiceAlways: String,
    val personaPrecise: String,
    val personaFriendly: String,
    val personaConcise: String,
    val clearChat: String,
    val clearMemory: String,
    val facts: String,
    val notes: String,
    val reminders: String,
    val noFacts: String,
    val noNotes: String,
    val noReminders: String,
    val close: String,
    val greeting: (String) -> String,
    val commandItems: List<CommandItem>,
    /** Envoi de photos depuis le chat (Phase 8). */
    val photoTitle: String,
    val photoCamera: String,
    val photoGallery: String,
    val photoHint: String,
    val photoDenied: String,
)

fun copy(locale: Locale): NexusCopy = if (locale == Locale.FR) frenchCopy else englishCopy

private val frenchCopy = NexusCopy(
    appName = "NEXUS",
    tagline = "Assistant personnel",
    stateIdle = "En veille",
    stateListening = "J'écoute",
    stateThinking = "Je réfléchis",
    stateSpeaking = "Je parle",
    stateExecuting = "J'exécute",
    placeholder = "Parle à Nexus…",
    settings = "Réglages",
    memory = "Mémoire",
    commands = "Commandes",
    seeCommands = "Toutes les commandes",
    commandsHint = "Ce que Nexus sait faire ici.",
    onboardingBody = "Un assistant personnel. Voix, mémoire, météo, rappels, web — depuis ici.",
    nameLabel = "Comment tu t'appelles ?",
    namePlaceholder = "Ton prénom",
    enter = "Entrer dans le Core",
    suggestions = listOf(
        "Quelle heure est-il ?",
        "Météo à Paris",
        "Minuteur 5 minutes",
        "Ouvre WhatsApp",
        "Cherche sur YouTube du lofi",
        "Retiens que j'habite à Dakar",
    ),
    emptyHint = "Touche le Core pour parler, ou écris ci-dessous.",
    errorAi = "Le cerveau cloud de Nexus est indisponible. Heure, météo, minuteurs et apps marchent encore.",
    errorNet = "Connexion instable. Réessaie dans un instant.",
    micDenied = "Micro refusé. Autorise-le dans les réglages du téléphone.",
    timerDone = "Minuteur terminé",
    timerSet = "Minuteur lancé",
    reminderSet = "Rappel créé",
    savedMemory = "Mémorisé",
    noteSaved = "Note enregistrée",
    settingsName = "Prénom",
    settingsLang = "Langue",
    settingsVoice = "Réponses parlées",
    settingsPersona = "Ton",
    voiceNever = "Jamais",
    voiceOnMic = "Après la voix",
    voiceAlways = "Toujours",
    personaPrecise = "Précis",
    personaFriendly = "Amical",
    personaConcise = "Concis",
    clearChat = "Vider la conversation",
    clearMemory = "Effacer la mémoire",
    facts = "Faits mémorisés",
    notes = "Notes",
    reminders = "Rappels",
    noFacts = "Rien en mémoire pour l'instant. Dis simplement « retiens que… ».",
    noNotes = "Aucune note.",
    noReminders = "Aucun rappel.",
    close = "Fermer",
    greeting = { name -> "Bonjour, $name." },
    photoTitle = "Envoyer une photo à Nexus",
    photoCamera = "Prendre une photo",
    photoGallery = "Choisir dans la galerie",
    photoHint = "Nexus regarde l'image et répond sur ce qu'il voit.",
    photoDenied = "Photo indisponible. Autorise la caméra dans les réglages du téléphone.",
    commandItems = listOf(
        CommandItem("Voix", "Touche le Core, dicte, Nexus répond.", "Qui es-tu ?", true),
        CommandItem("Heure", "Quelle heure est-il ?", "Quelle heure est-il ?", true),
        CommandItem("Météo", "Conditions actuelles d'une ville.", "Météo à Dakar", true),
        CommandItem("Minuteur", "Compte à rebours dans l'app.", "Minuteur 3 minutes", true),
        CommandItem("Rappel", "Notification à une heure donnée.", "Rappelle-moi dans 10 minutes de boire de l'eau", true),
        CommandItem("Mémoire", "Retiens un fait durable.", "Retiens que j'habite à Dakar", true),
        CommandItem("Apps", "WhatsApp, Gmail, Maps, Spotify…", "Ouvre WhatsApp", true),
        CommandItem("YouTube", "Recherche une vidéo.", "YouTube lofi", true),
        CommandItem("Web", "Recherche Google.", "Cherche recette thieboudienne", true),
        CommandItem("Actualités", "Dernières infos sur un sujet.", "Cherche actualité Sénégal", true),
        CommandItem("Alarme", "Réveil à une heure précise (app Horloge).", "Mets une alarme à 7h", true),
        CommandItem("Réglages", "Ouvre un panneau Android.", "Ouvre les paramètres Wi-Fi", true),
        CommandItem("Calcul", "Opérations simples.", "Calcule 24 * 18", true),
        CommandItem("Appel / SMS", "Ouvre tel: ou sms: avec un numéro.", "Appelle +221 77 000 00 00", false),
        CommandItem("Itinéraire", "Ouvre Maps pour un lieu.", "Itinéraire vers l'aéroport", true),
        CommandItem("Rendez-vous", "Crée un événement Calendar.", "Ajoute un rendez-vous médecin", true),
    ),
)

private val englishCopy = NexusCopy(
    appName = "NEXUS",
    tagline = "Personal assistant",
    stateIdle = "Idle",
    stateListening = "Listening",
    stateThinking = "Thinking",
    stateSpeaking = "Speaking",
    stateExecuting = "Executing",
    placeholder = "Talk to Nexus…",
    settings = "Settings",
    memory = "Memory",
    commands = "Commands",
    seeCommands = "All commands",
    commandsHint = "What Nexus can do here.",
    onboardingBody = "A personal assistant. Voice, memory, weather, reminders, web — from here.",
    nameLabel = "What should I call you?",
    namePlaceholder = "Your first name",
    enter = "Enter the Core",
    suggestions = listOf(
        "What time is it?",
        "Weather in Paris",
        "Timer 5 minutes",
        "Open WhatsApp",
        "Search YouTube for lofi",
        "Remember that I live in Dakar",
    ),
    emptyHint = "Tap the Core to speak, or type below.",
    errorAi = "Nexus cloud intelligence is unavailable. Time, weather, timers and web apps still work.",
    errorNet = "Unstable connection. Try again in a moment.",
    micDenied = "Microphone blocked. Allow it in the phone settings.",
    timerDone = "Timer finished",
    timerSet = "Timer started",
    reminderSet = "Reminder set",
    savedMemory = "Remembered",
    noteSaved = "Note saved",
    settingsName = "Name",
    settingsLang = "Language",
    settingsVoice = "Spoken replies",
    settingsPersona = "Tone",
    voiceNever = "Never",
    voiceOnMic = "After voice",
    voiceAlways = "Always",
    personaPrecise = "Precise",
    personaFriendly = "Friendly",
    personaConcise = "Concise",
    clearChat = "Clear conversation",
    clearMemory = "Erase memory",
    facts = "Remembered facts",
    notes = "Notes",
    reminders = "Reminders",
    noFacts = "Nothing stored yet. Just say “remember that…”",
    noNotes = "No notes.",
    noReminders = "No reminders.",
    close = "Close",
    greeting = { name -> "Hello, $name." },
    photoTitle = "Send a photo to Nexus",
    photoCamera = "Take a photo",
    photoGallery = "Choose from gallery",
    photoHint = "Nexus looks at the image and answers about what it sees.",
    photoDenied = "Photo unavailable. Allow the camera in the phone settings.",
    commandItems = listOf(
        CommandItem("Voice", "Tap the Core, speak, Nexus answers.", "Who are you?", true),
        CommandItem("Time", "What time is it?", "What time is it?", true),
        CommandItem("Weather", "Current conditions for a city.", "Weather in Dakar", true),
        CommandItem("Timer", "In-app countdown.", "Timer 3 minutes", true),
        CommandItem("Reminder", "A notification at a given time.", "Remind me in 10 minutes to drink water", true),
        CommandItem("Memory", "Store a durable fact.", "Remember that I live in Dakar", true),
        CommandItem("Apps", "WhatsApp, Gmail, Maps, Spotify…", "Open WhatsApp", true),
        CommandItem("YouTube", "Search a video.", "Search YouTube for lofi", true),
        CommandItem("Web", "Google search.", "Search thieboudienne recipe", true),
        CommandItem("News", "Latest headlines on a topic.", "Search Senegal news", true),
        CommandItem("Alarm", "Wake-up at a given time (Clock app).", "Set an alarm at 7am", true),
        CommandItem("Settings", "Opens an Android panel.", "Open Bluetooth settings", true),
        CommandItem("Math", "Simple arithmetic.", "Calculate 24 * 18", true),
        CommandItem("Call / SMS", "Opens tel: or sms: with a number.", "Call +1 555 0100", false),
        CommandItem("Directions", "Opens Maps for a place.", "Directions to the airport", true),
        CommandItem("Event", "Creates a Calendar event.", "Add a dentist appointment", true),
    ),
)

/** État du Core → libellé affiché (zip : stateLabel). */
fun coreStateLabel(locale: Locale, state: com.nexus.assistant.core.local.CoreState): String {
    val c = copy(locale)
    return when (state) {
        com.nexus.assistant.core.local.CoreState.IDLE -> c.stateIdle
        com.nexus.assistant.core.local.CoreState.LISTENING -> c.stateListening
        com.nexus.assistant.core.local.CoreState.THINKING -> c.stateThinking
        com.nexus.assistant.core.local.CoreState.SPEAKING -> c.stateSpeaking
        com.nexus.assistant.core.local.CoreState.EXECUTING -> c.stateExecuting
        com.nexus.assistant.core.local.CoreState.ERROR -> "ERROR"
    }
}

/** Code court monospace affiché dans l'en-tête (zip : stateCodes). */
fun coreStateCode(state: com.nexus.assistant.core.local.CoreState): String = when (state) {
    com.nexus.assistant.core.local.CoreState.IDLE -> "IDLE"
    com.nexus.assistant.core.local.CoreState.LISTENING -> "LISTENING"
    com.nexus.assistant.core.local.CoreState.THINKING -> "THINKING"
    com.nexus.assistant.core.local.CoreState.SPEAKING -> "SPEAKING"
    com.nexus.assistant.core.local.CoreState.EXECUTING -> "EXECUTING"
    com.nexus.assistant.core.local.CoreState.ERROR -> "ERROR"
}

/** Libellé court d'un réglage segmenté. */
fun personalityLabel(locale: Locale, p: Personality): String = when (p) {
    Personality.PRECISE -> if (locale == Locale.FR) "Précis" else "Precise"
    Personality.FRIENDLY -> if (locale == Locale.FR) "Amical" else "Friendly"
    Personality.CONCISE -> if (locale == Locale.FR) "Concis" else "Concise"
}

fun voiceModeLabel(locale: Locale, v: VoiceMode): String = when (v) {
    VoiceMode.NEVER -> if (locale == Locale.FR) "Jamais" else "Never"
    VoiceMode.VOICE -> if (locale == Locale.FR) "Après la voix" else "After voice"
    VoiceMode.ALWAYS -> if (locale == Locale.FR) "Toujours" else "Always"
}
