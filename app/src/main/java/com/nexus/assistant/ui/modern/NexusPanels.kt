package com.nexus.assistant.ui.modern

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.assistant.ai.AiEngineRegistry
import com.nexus.assistant.ai.ProbeState
import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.core.local.MemoryFact
import com.nexus.assistant.core.local.NoteItem
import com.nexus.assistant.core.local.Personality
import com.nexus.assistant.core.local.ReminderItem
import com.nexus.assistant.core.local.VoiceMode
import com.nexus.assistant.core.local.VoiceSessionMode
import com.nexus.assistant.ui.vocal.AiIssue
import com.nexus.assistant.ui.vocal.aiIssueOf
import com.nexus.assistant.voice.TtsVoice

/** En-tête commun des panneaux (zip : header + bouton fermer). */
@Composable
private fun PanelHeader(title: String, onClose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = NexusDesign.TitleStyle)
        Box(
            modifier = Modifier
                .size(44.dp)
                .clickable { onClose() },
            contentAlignment = Alignment.Center,
        ) {
            Text("✕", color = NexusDesign.Fog, fontSize = 16.sp)
        }
    }
}

/** Segment control du zip (Segment<T>) : options dans une boîte ink. */
@Composable
private fun <T> Segment(
    value: T,
    options: List<Pair<T, String>>,
    onChange: (T) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexusDesign.Ink, NexusDesign.ShapeSmall)
            .border(1.dp, NexusDesign.HairlineStrong, NexusDesign.ShapeSmall)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (opt, label) ->
            val selected = opt == value
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .background(
                        if (selected) NexusDesign.Raised else androidx.compose.ui.graphics.Color.Transparent,
                        RoundedCornerShape(6.dp),
                    )
                    .clickable { onChange(opt) }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (selected) NexusDesign.Fg else NexusDesign.Fog,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, style = NexusDesign.SectionStyle)
}

/* -------------------------------------------------------------------------- */
/* Réglages (zip : settings-panel.tsx)                                         */
/* -------------------------------------------------------------------------- */

@Composable
fun SettingsPanel(
    strings: NexusCopy,
    locale: Locale,
    userName: String,
    voiceMode: VoiceMode,
    personality: Personality,
    assistantActive: Boolean,
    onAssistantActive: (Boolean) -> Unit,
    onName: (String) -> Unit,
    onLocale: (Locale) -> Unit,
    onVoiceMode: (VoiceMode) -> Unit,
    onPersonality: (Personality) -> Unit,
    onClearChat: () -> Unit,
    onClearMemory: () -> Unit,
    onSaveChat: () -> Unit,
    wakeWord: Boolean,
    onWakeWord: (Boolean) -> Unit,
    smartOffline: Boolean,
    onSmartOffline: (Boolean) -> Unit,
    voiceSession: VoiceSessionMode,
    onVoiceSession: (VoiceSessionMode) -> Unit,
    voices: List<TtsVoice>,
    selectedVoice: String,
    onVoice: (String) -> Unit,
    voiceRate: Float,
    onVoiceRate: (Float) -> Unit,
    onPreviewVoice: () -> Unit,
    orbStyle: Int,
    onOpenOrbStyle: () -> Unit,
    orbTheme: Int,
    onOrbTheme: (Int) -> Unit,
    orbDynamic: Boolean,
    onOrbDynamic: (Boolean) -> Unit,
    aiEngines: List<AiEngineRegistry.Status>,
    aiEngineId: String,
    /** Résultat du dernier test de clé par moteur (bouton « Tester »). */
    aiTests: Map<String, ProbeState>,
    onTestAiEngine: (String) -> Unit,
    onSelectAiEngine: (String) -> Unit,
    onSaveAiKey: (String, String) -> Unit,
    onClearAiKey: (String) -> Unit,
    onSaveAiModel: (String, String) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NexusDesign.Panel),
    ) {
        PanelHeader(strings.settings, onClose)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(strings.settingsName)
                androidx.compose.material3.TextField(
                    value = userName,
                    onValueChange = onName,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = NexusDesign.ShapeInput,
                    colors = fieldColors(),
                )
            }

            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(strings.settingsLang)
                Segment(
                    value = locale,
                    options = listOf(Locale.FR to "Français", Locale.EN to "English"),
                    onChange = onLocale,
                )
            }

            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(strings.settingsVoice)
                Segment(
                    value = voiceMode,
                    options = listOf(
                        VoiceMode.NEVER to strings.voiceNever,
                        VoiceMode.VOICE to strings.voiceOnMic,
                        VoiceMode.ALWAYS to strings.voiceAlways,
                    ),
                    onChange = onVoiceMode,
                )
            }

            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(strings.settingsPersona)
                Segment(
                    value = personality,
                    options = listOf(
                        Personality.PRECISE to personalityLabel(locale, Personality.PRECISE),
                        Personality.FRIENDLY to personalityLabel(locale, Personality.FRIENDLY),
                        Personality.CONCISE to personalityLabel(locale, Personality.CONCISE),
                    ),
                    onChange = onPersonality,
                )
            }

            // --- Moteurs IA (Phase 10) : plusieurs cerveaux, pas un seul --------
            AiEnginesPanel(
                french = locale == Locale.FR,
                engines = aiEngines,
                selectedId = aiEngineId,
                tests = aiTests,
                onSelect = onSelectAiEngine,
                onTest = onTestAiEngine,
                onSaveKey = onSaveAiKey,
                onClearKey = onClearAiKey,
                onSaveModel = onSaveAiModel,
            )

            // --- Système & permissions (phases étendues) ------------------------
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(if (locale == Locale.FR) "Système & permissions" else "System & permissions")

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (locale == Locale.FR) "Assistant actif en arrière-plan" else "Background assistant",
                            fontSize = 13.sp,
                            color = NexusDesign.Fg,
                        )
                        Text(
                            if (locale == Locale.FR) "Rappels, minuteurs et agent restent actifs"
                            else "Reminders, timers and agent stay active",
                            fontSize = 11.sp,
                            color = NexusDesign.Dim,
                        )
                    }
                    Switch(checked = assistantActive, onCheckedChange = onAssistantActive)
                }

                // Activation vocale (wake word).
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (locale == Locale.FR) "Activation vocale (« Nexus »)" else "Voice wake word (“Nexus”)",
                            fontSize = 13.sp,
                            color = NexusDesign.Fg,
                        )
                        Text(
                            if (locale == Locale.FR) "Dis « Nexus » depuis n'importe quelle application"
                            else "Say “Nexus” from any app",
                            fontSize = 11.sp,
                            color = NexusDesign.Dim,
                        )
                    }
                    Switch(checked = wakeWord, onCheckedChange = onWakeWord)
                }

                // Deux modes vocaux : silence intelligent ou appel continu.
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FieldLabel(if (locale == Locale.FR) "Mode vocal" else "Voice mode")
                    Segment(
                        value = voiceSession,
                        options = listOf(
                            VoiceSessionMode.SMART_SILENCE to
                                (if (locale == Locale.FR) "Silence intelligent" else "Smart silence"),
                            VoiceSessionMode.CONTINUOUS_CALL to
                                (if (locale == Locale.FR) "Appel continu" else "Continuous call"),
                        ),
                        onChange = onVoiceSession,
                    )
                    Text(
                        text = when (voiceSession) {
                            VoiceSessionMode.SMART_SILENCE ->
                                if (locale == Locale.FR) {
                                    "Une question, une réponse : Nexus conclut tout seul dès que tu te tais, puis se tait."
                                } else {
                                    "One question, one answer: Nexus wraps up as soon as you stop talking."
                                }
                            VoiceSessionMode.CONTINUOUS_CALL ->
                                if (locale == Locale.FR) {
                                    "Le micro reste ouvert comme au téléphone : parle quand tu veux, Nexus se tait et écoute."
                                } else {
                                    "Mic stays open like a phone call: speak anytime, Nexus stops and listens."
                                }
                        },
                        fontSize = 11.sp,
                        color = NexusDesign.Dim,
                    )
                }

                // Basculement intelligent en ligne/hors ligne.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (locale == Locale.FR) "Basculement intelligent hors ligne" else "Smart offline fallback",
                            fontSize = 13.sp,
                            color = NexusDesign.Fg,
                        )
                        Text(
                            if (locale == Locale.FR) "Réponses locales quand Internet est coupé"
                            else "Local answers when the network is down",
                            fontSize = 11.sp,
                            color = NexusDesign.Dim,
                        )
                    }
                    Switch(checked = smartOffline, onCheckedChange = onSmartOffline)
                }

                PanelAction(if (locale == Locale.FR) "Accessibilité (lecture d'écran)" else "Accessibility (screen reading)") {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } catch (_: Exception) {
                    }
                }

                PanelAction(if (locale == Locale.FR) "Notifications système" else "System notifications") {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } catch (_: Exception) {
                        try {
                            context.startActivity(
                                Intent(Settings.ACTION_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            VoicePanel(
                french = locale == Locale.FR,
                voices = voices,
                selectedVoice = selectedVoice,
                onVoice = onVoice,
                rate = voiceRate,
                onRate = onVoiceRate,
                onPreview = onPreviewVoice,
            )

            OrbStylePanel(
                style = orbStyle,
                theme = orbTheme,
                dynamic = orbDynamic,
                french = locale == Locale.FR,
                onOpenStyle = onOpenOrbStyle,
                onTheme = onOrbTheme,
                onDynamic = onOrbDynamic,
            )

            PanelAction(if (locale == Locale.FR) "💾 Sauvegarder la conversation (txt)" else "💾 Save conversation (txt)") { onSaveChat() }
            PanelAction(strings.clearChat) { onClearChat() }
            PanelAction(strings.clearMemory) { onClearMemory() }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Voix de synthèse : plusieurs voix + débit                                    */
/* -------------------------------------------------------------------------- */

@Composable
private fun VoicePanel(
    french: Boolean,
    voices: List<TtsVoice>,
    selectedVoice: String,
    onVoice: (String) -> Unit,
    rate: Float,
    onRate: (Float) -> Unit,
    onPreview: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (french) "VOIX DE NEXUS" else "NEXUS VOICE",
            style = NexusDesign.SectionStyle,
        )
        Text(
            if (french) "Choisis une voix, écoute un aperçu, règle le débit."
            else "Pick a voice, listen to a preview, set the pace.",
            fontSize = 12.sp,
            color = NexusDesign.Dim,
        )

        // Voix par défaut du système.
        VoiceRow(
            label = if (french) "Voix par défaut du téléphone" else "Phone default voice",
            selected = selectedVoice.isBlank(),
            onClick = { onVoice("") },
        )

        // Voix réellement installées (français d'abord).
        voices.take(8).forEach { voice ->
            VoiceRow(
                label = voice.label + if (voice.networkRequired) (if (french) " · réseau" else " · network") else "",
                selected = selectedVoice == voice.id,
                onClick = { onVoice(voice.id) },
            )
        }

        if (voices.isEmpty()) {
            Text(
                if (french) "Aucune voix supplémentaire installée : installe-les dans les réglages de synthèse vocale d'Android."
                else "No extra voice installed: install them in Android text-to-speech settings.",
                fontSize = 11.sp,
                color = NexusDesign.Dim,
            )
        }

        // Débit de lecture : lent / naturel / rapide.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                0.85f to (if (french) "Posée" else "Calm"),
                0.98f to (if (french) "Naturelle" else "Natural"),
                1.15f to (if (french) "Rapide" else "Fast"),
            ).forEach { (value, label) ->
                val active = kotlin.math.abs(rate - value) < 0.02f
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(
                            if (active) NexusDesign.Nexus.copy(alpha = 0.20f) else NexusDesign.Raised,
                            RoundedCornerShape(10.dp),
                        )
                        .border(
                            1.dp,
                            if (active) NexusDesign.NexusFocus else NexusDesign.Hairline,
                            RoundedCornerShape(10.dp),
                        )
                        .clickable { onRate(value) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        fontSize = 12.sp,
                        color = if (active) NexusDesign.NexusBright else NexusDesign.Fg,
                    )
                }
            }
        }

        PanelAction(if (french) "🔊 Écouter un aperçu" else "🔊 Hear a preview") { onPreview() }
    }
}

/**
 * Moteurs IA : le moteur choisi passe en premier, les autres moteurs
 * configurés servent de secours. Chaque moteur affiche son état réel (clé
 * enregistrée ou non) et accepte une clé + un modèle personnalisé.
 */
@Composable
private fun AiEnginesPanel(
    french: Boolean,
    engines: List<AiEngineRegistry.Status>,
    selectedId: String,
    tests: Map<String, ProbeState>,
    onSelect: (String) -> Unit,
    onTest: (String) -> Unit,
    onSaveKey: (String, String) -> Unit,
    onClearKey: (String) -> Unit,
    onSaveModel: (String, String) -> Unit,
) {
    val keyDrafts = remember { mutableStateMapOf<String, String>() }
    val modelDrafts = remember { mutableStateMapOf<String, String>() }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (french) "MOTEURS IA" else "AI ENGINES", style = NexusDesign.SectionStyle)
        Text(
            if (french) {
                "Nexus utilise le moteur choisi en premier, puis les autres moteurs configurés en secours. " +
                    "Les photos passent par un moteur qui sait les lire. « Tester » envoie un vrai appel : " +
                    "tu vois si la clé est valide et quel modèle répond."
            } else {
                "Nexus uses the selected engine first, then the other configured engines as backup. " +
                    "Photos go to an engine that can read them. “Test” sends a real call: you see whether " +
                    "the key is valid and which model answers."
            },
            fontSize = 11.sp,
            color = NexusDesign.Dim,
        )

        if (engines.isEmpty()) {
            Text(
                if (french) "Catalogue indisponible." else "Catalogue unavailable.",
                fontSize = 12.sp,
                color = NexusDesign.Dim,
            )
        }

        engines.forEach { engine ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
                    .border(1.dp, NexusDesign.Hairline, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            engine.label + if (engine.supportsVision) (if (french) " · photos" else " · photos") else "",
                            fontSize = 13.sp,
                            color = NexusDesign.Fg,
                        )
                        Text(
                            if (engine.configured) {
                                if (french) "Clé enregistrée" else "Key saved"
                            } else {
                                if (french) "Aucune clé" else "No key"
                            },
                            fontSize = 11.sp,
                            color = if (engine.configured) NexusDesign.Accent else NexusDesign.Dim,
                        )
                    }
                    SmallAction(
                        label = if (selectedId == engine.id) {
                            if (french) "Principal ✓" else "Primary ✓"
                        } else {
                            if (french) "Choisir" else "Use"
                        },
                        active = selectedId == engine.id,
                        onClick = { onSelect(engine.id) },
                    )
                }

                androidx.compose.material3.TextField(
                    value = keyDrafts[engine.id].orEmpty(),
                    onValueChange = { keyDrafts[engine.id] = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            if (french) "Colle ta clé API ici" else "Paste your API key here",
                            fontSize = 12.sp,
                            color = NexusDesign.Dim,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = NexusDesign.ShapeInput,
                    colors = fieldColors(),
                )

                // Modèle utilisé pour ce moteur (modifiable si le service en
                // renomme un : le nom saisi passe en premier).
                androidx.compose.material3.TextField(
                    value = modelDrafts[engine.id] ?: engine.model,
                    onValueChange = { modelDrafts[engine.id] = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = NexusDesign.ShapeInput,
                    colors = fieldColors(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallAction(
                        label = if (french) "Enregistrer" else "Save",
                        active = true,
                        onClick = {
                            val key = keyDrafts[engine.id]?.trim().orEmpty()
                            if (key.isNotEmpty()) {
                                onSaveKey(engine.id, key)
                                keyDrafts[engine.id] = ""
                            }
                            val model = modelDrafts[engine.id]?.trim().orEmpty()
                            if (model.isNotEmpty()) onSaveModel(engine.id, model)
                        },
                    )
                    if (engine.configured) {
                        SmallAction(
                            label = if (french) "Effacer la clé" else "Clear key",
                            active = false,
                            onClick = { onClearKey(engine.id) },
                        )
                    }
                    SmallAction(
                        label = if (tests[engine.id] is ProbeState.Running) {
                            if (french) "Test…" else "Testing…"
                        } else {
                            if (french) "Tester" else "Test"
                        },
                        active = false,
                        onClick = { onTest(engine.id) },
                    )
                }

                // Verdict honnête du test : clé valide + modèle réellement
                // servi, ou cause exacte du refus. Rien n'est inventé.
                tests[engine.id]?.let { state ->
                    val ok = state is ProbeState.Done && state.ok
                    Text(
                        probeLabel(state, french),
                        fontSize = 11.sp,
                        color = when {
                            state is ProbeState.Running -> NexusDesign.Dim
                            ok -> NexusDesign.Accent
                            else -> NexusDesign.Danger
                        },
                    )
                }
            }
        }
    }
}

/**
 * Verdict lisible d'un test de clé/modèle. S'appuie sur la même traduction
 * d'erreur que la pastille de l'écran vocal : une seule vérité pour un même
 * échec, où qu'il soit affiché.
 */
private fun probeLabel(state: ProbeState, french: Boolean): String = when (state) {
    is ProbeState.Running -> if (french) "Test en cours…" else "Testing…"
    is ProbeState.Done -> if (state.ok) {
        val model = state.model ?: "?"
        if (french) "Clé valide ✓ · modèle « $model »" else "Valid key ✓ · model “$model”"
    } else {
        when (aiIssueOf(state.error)) {
            AiIssue.NO_KEY -> if (french) "Aucune clé enregistrée" else "No key saved"
            AiIssue.INVALID_KEY -> if (french) "Clé refusée par le service" else "Key refused by the service"
            AiIssue.QUOTA -> if (french) "Quota atteint sur ce service" else "Quota reached on this service"
            AiIssue.MODEL ->
                if (french) "Modèle inconnu ou retiré — choisis-en un autre"
                else "Unknown or retired model — pick another"
            AiIssue.NETWORK ->
                if (french) "Service injoignable (réseau ou DNS)" else "Service unreachable (network or DNS)"
            AiIssue.TIMEOUT -> if (french) "Pas de réponse dans le délai" else "No answer within the timeout"
            AiIssue.SERVER -> if (french) "Le service a répondu par une erreur" else "The service returned an error"
            // Une réponse 200 sans texte exploitable prouve que la requête a
            // été acceptée : le dire évite de faire cherche une clé cassée là
            // où il n'y a qu'un modèle bavard ou un filtre de sécurité.
            AiIssue.EMPTY ->
                if (french) "Le service répond mais sans texte — clé acceptée"
                else "The service answers but with no text — key accepted"
            AiIssue.OTHER, AiIssue.NONE -> if (french) "Test impossible" else "Test failed"
        }
    }
}

/** Petit bouton de panneau (40 dp de haut, aligné à droite dans une ligne). */
@Composable
private fun SmallAction(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(40.dp)
            .background(
                if (active) NexusDesign.Nexus.copy(alpha = 0.12f) else NexusDesign.Ink,
                RoundedCornerShape(10.dp),
            )
            .border(
                1.dp,
                if (active) NexusDesign.NexusFocus else NexusDesign.HairlineStrong,
                RoundedCornerShape(10.dp),
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 12.sp, color = NexusDesign.Fg, maxLines = 1)
    }
}

@Composable
private fun VoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) NexusDesign.Nexus.copy(alpha = 0.12f) else NexusDesign.Raised,
                RoundedCornerShape(10.dp),
            )
            .border(
                1.dp,
                if (selected) NexusDesign.NexusFocus else NexusDesign.Hairline,
                RoundedCornerShape(10.dp),
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = 13.sp,
            color = NexusDesign.Fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (selected) "✓" else "",
            fontSize = 14.sp,
            color = NexusDesign.NexusBright,
        )
    }
}

@Composable
private fun PanelAction(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
            .border(1.dp, NexusDesign.HairlineStrong, RoundedCornerShape(12.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = NexusDesign.Fg, fontSize = 14.sp)
    }
}

/* -------------------------------------------------------------------------- */
/* Mémoire (zip : memory-panel.tsx)                                            */
/* -------------------------------------------------------------------------- */

@Composable
private fun Section(
    title: String,
    empty: String,
    count: Int,
    rows: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = NexusDesign.SectionStyle)
            Spacer(Modifier.width(8.dp))
            Text("$count", style = NexusDesign.MonoChip.copy(color = NexusDesign.Dim))
        }
        if (count == 0) {
            Text(empty, fontSize = 13.sp, color = NexusDesign.Dim)
        } else {
            rows()
        }
    }
}

@Composable
private fun RowItem(title: String, meta: String?, onDelete: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, color = NexusDesign.Fg)
            if (meta != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    meta,
                    fontSize = 11.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    color = NexusDesign.Dim,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .clickable { onDelete() },
            contentAlignment = Alignment.Center,
        ) {
            Text("🗑", fontSize = 13.sp, color = NexusDesign.Dim)
        }
    }
}

@Composable
fun MemoryPanel(
    strings: NexusCopy,
    memories: List<MemoryFact>,
    notes: List<NoteItem>,
    reminders: List<ReminderItem>,
    onDeleteMemory: (String) -> Unit,
    onDeleteNote: (String) -> Unit,
    onDeleteReminder: (String) -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NexusDesign.Panel),
    ) {
        PanelHeader(strings.memory, onClose)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            Section(strings.facts, strings.noFacts, memories.size) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    memories.forEach { m ->
                        RowItem(m.fact, null) { onDeleteMemory(m.id) }
                    }
                }
            }
            Section(strings.notes, strings.noNotes, notes.size) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    notes.forEach { n ->
                        RowItem(n.title, n.body) { onDeleteNote(n.id) }
                    }
                }
            }
            Section(strings.reminders, strings.noReminders, reminders.size) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    reminders.forEach { r ->
                        val at = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.FRANCE)
                            .format(java.util.Date(r.whenMillis))
                        RowItem(r.text, at) { onDeleteReminder(r.id) }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Commandes (zip : commands-panel.tsx)                                        */
/* -------------------------------------------------------------------------- */

@Composable
fun CommandsPanel(
    strings: NexusCopy,
    onUse: (String) -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NexusDesign.Panel),
    ) {
        PanelHeader(strings.commands, onClose)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Text(strings.commandsHint, fontSize = 13.sp, color = NexusDesign.Dim)
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            strings.commandItems.forEach { item ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
                        .clickable(enabled = item.instant && item.example.isNotBlank()) { onUse(item.example) }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = NexusDesign.Fg)
                        if (item.instant && item.example.isNotBlank()) {
                            Text("essayer →", fontSize = 10.sp, color = NexusDesign.Nexus)
                        }
                    }
                    Text(item.hint, fontSize = 12.sp, color = NexusDesign.Fog)
                    if (item.example.isNotBlank()) {
                        Text(
                            "« ${item.example} »",
                            fontSize = 11.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            color = NexusDesign.Dim,
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
