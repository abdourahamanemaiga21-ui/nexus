package com.nexus.assistant.ui.modern

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
import com.nexus.assistant.ui.vocal.DiagnosticInfo
import com.nexus.assistant.ui.vocal.aiIssueOf
import com.nexus.assistant.voice.TtsVoice

/** En-tête commun des panneaux (zip : header + bouton fermer). */
@Composable
private fun PanelHeader(title: String, onClose: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = NexusDesign.TitleStyle)
        if (onClose != null) {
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
private fun Block(
    title: String,
    subtitle: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexusDesign.Raised, RoundedCornerShape(16.dp))
            .border(
                1.dp,
                if (expanded) NexusDesign.NexusFocus else NexusDesign.Hairline,
                RoundedCornerShape(16.dp),
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (expanded) NexusDesign.NexusBright else NexusDesign.Fg,
                    letterSpacing = 1.5.sp,
                )
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = 11.sp, color = NexusDesign.Dim)
            }
            Text(
                if (expanded) "▾" else "▸",
                fontSize = 16.sp,
                color = NexusDesign.Nexus,
            )
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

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
    /** true si la clé a réellement été écrite dans le stockage chiffré. */
    onSaveAiKey: (String, String) -> Boolean,
    onClearAiKey: (String) -> Unit,
    onSaveAiModel: (String, String) -> Unit,
    /** Compte Gmail (Partie 4) : accès OAuth déjà enregistré ou non. */
    gmailConfigured: Boolean,
    onSaveGmailAccount: (String, String) -> Unit,
    onClearGmailAccount: () -> Unit,
    // --- Partie 7 : fonctions Jarvis ---------------------------------------
    tone: com.nexus.assistant.core.local.ResponseTone = com.nexus.assistant.core.local.ResponseTone.AUTO,
    onTone: (com.nexus.assistant.core.local.ResponseTone) -> Unit = {},
    voiceGate: Boolean = false,
    onVoiceGate: (Boolean) -> Unit = {},
    voiceEnrolled: Boolean = false,
    voiceEnrollPossible: Boolean = true,
    onEnrollVoice: () -> Unit = {},
    onClearVoice: () -> Unit = {},
    emergencyKeyword: String = "",
    emergencyContact: String = "",
    emergencyAction: String = "call",
    onEmergencyKeyword: (String) -> Unit = {},
    onEmergencyContact: (String) -> Unit = {},
    onEmergencyAction: (String) -> Unit = {},
    batteryGuard: Int? = null,
    onBatteryGuard: (Int?) -> Unit = {},
    /** null = affiché comme onglet (pas de bouton fermer). */
    onClose: (() -> Unit)? = null,
    /** État réel affiché dans À propos (null = panneau secondaire sans diagnostic). */
    diagnostic: DiagnosticInfo? = null,
    onShareDiagnostics: (() -> Unit)? = null,
    // --- Agents spécialisés (rôles et missions) ------------------------------
    specialistsEnabled: Boolean = true,
    onSpecialistsEnabled: (Boolean) -> Unit = {},
    specialistPipeline: Boolean = false,
    onSpecialistPipeline: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val french = locale == Locale.FR
    // Blocs repliables : tous fermés au départ pour que l'écran reste court,
    // l'utilisateur ouvre uniquement ce qu'il cherche.
    val openBlocks = remember { mutableStateMapOf<String, Boolean>() }
    fun isOpen(key: String): Boolean = openBlocks[key] ?: false
    fun toggle(key: String) { openBlocks[key] = !isOpen(key) }

    val version = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { "?" }
    }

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // --- Profil -----------------------------------------------------
            Block(
                title = if (french) "PROFIL" else "PROFILE",
                subtitle = if (french) "Nom, langue et personnalité" else "Name, language and personality",
                expanded = isOpen("profile"),
                onToggle = { toggle("profile") },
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
            }

            // --- Intelligence artificielle ----------------------------------
            Block(
                title = if (french) "INTELLIGENCE ARTIFICIELLE" else "ARTIFICIAL INTELLIGENCE",
                subtitle = if (french) "Fournisseur actif, clés API, modèle" else "Active provider, API keys, model",
                expanded = isOpen("ai"),
                onToggle = { toggle("ai") },
            ) {
                AiEnginesPanel(
                    french = french,
                    engines = aiEngines,
                    selectedId = aiEngineId,
                    tests = aiTests,
                    onSelect = onSelectAiEngine,
                    onTest = onTestAiEngine,
                    onSaveKey = onSaveAiKey,
                    onClearKey = onClearAiKey,
                    onSaveModel = onSaveAiModel,
                )
                SettingsToggle(
                    title = if (french) "Basculement intelligent hors ligne" else "Smart offline fallback",
                    subtitle = if (french) "Réponses locales quand Internet est coupé"
                    else "Local answers when the network is down",
                    checked = smartOffline,
                    onChange = onSmartOffline,
                )
                ToneSection(french = french, tone = tone, onTone = onTone)
            }

            // --- Agents spécialisés -----------------------------------------
            Block(
                title = if (french) "AGENTS SPÉCIALISÉS" else "SPECIALIST AGENTS",
                subtitle = if (french) "Code, débogage, tests, plan, revue, recherche"
                else "Code, debugging, tests, planning, review, research",
                expanded = isOpen("agents"),
                onToggle = { toggle("agents") },
            ) {
                SettingsToggle(
                    title = if (french) "Rôles spécialisés" else "Specialist roles",
                    subtitle = if (french) "Le code, les erreurs, la revue et la doc passent par un rôle dédié"
                    else "Code, errors, review and docs go through a dedicated role",
                    checked = specialistsEnabled,
                    onChange = onSpecialistsEnabled,
                )
                SettingsToggle(
                    title = if (french) "Missions multi-agents" else "Multi-agent missions",
                    subtitle = if (french) "« mission : … » → plan, réponse, vérification (3 appels IA)"
                    else "“mission: …” → plan, answer, review (3 AI calls)",
                    checked = specialistPipeline,
                    onChange = onSpecialistPipeline,
                )
                Text(
                    if (french) {
                        "Un agent n'agit jamais seul : il lit au plus l'écran, ne déclenche aucune action, " +
                            "et termine par ses limites. Les appels, SMS et réglages restent confirmés par toi."
                    } else {
                        "An agent never acts alone: at most it reads the screen, triggers no action, and ends " +
                            "with its limits. Calls, texts and settings stay confirmed by you."
                    },
                    fontSize = 11.sp,
                    color = NexusDesign.Dim,
                )
            }

            // --- Voix -------------------------------------------------------
            Block(
                title = if (french) "VOIX" else "VOICE",
                subtitle = if (french) "Reconnaissance, synthèse, mode conversation" else "Recognition, speech, conversation mode",
                expanded = isOpen("voice"),
                onToggle = { toggle("voice") },
            ) {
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

                SettingsToggle(
                    title = if (french) "Activation vocale (« Nexus »)" else "Voice wake word (“Nexus”)",
                    subtitle = if (french) "Dis « Nexus » depuis n'importe quelle application"
                    else "Say “Nexus” from any app",
                    checked = wakeWord,
                    onChange = onWakeWord,
                )

                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FieldLabel(if (french) "Mode vocal" else "Voice mode")
                    Segment(
                        value = voiceSession,
                        options = listOf(
                            VoiceSessionMode.SMART_SILENCE to
                                (if (french) "Silence intelligent" else "Smart silence"),
                            VoiceSessionMode.CONTINUOUS_CALL to
                                (if (french) "Appel continu" else "Continuous call"),
                        ),
                        onChange = onVoiceSession,
                    )
                    Text(
                        text = when (voiceSession) {
                            VoiceSessionMode.SMART_SILENCE ->
                                if (french) {
                                    "Une question, une réponse : Nexus conclut tout seul dès que tu te tais, puis se tait."
                                } else {
                                    "One question, one answer: Nexus wraps up as soon as you stop talking."
                                }
                            VoiceSessionMode.CONTINUOUS_CALL ->
                                if (french) {
                                    "Le micro reste ouvert comme au téléphone : parle quand tu veux, Nexus se tait et écoute."
                                } else {
                                    "Mic stays open like a phone call: speak anytime, Nexus stops and listens."
                                }
                        },
                        fontSize = 11.sp,
                        color = NexusDesign.Dim,
                    )
                }

                VoicePanel(
                    french = french,
                    voices = voices,
                    selectedVoice = selectedVoice,
                    onVoice = onVoice,
                    rate = voiceRate,
                    onRate = onVoiceRate,
                    onPreview = onPreviewVoice,
                )

                VoiceGateSection(
                    french = french,
                    voiceGate = voiceGate,
                    onVoiceGate = onVoiceGate,
                    voiceEnrolled = voiceEnrolled,
                    voiceEnrollPossible = voiceEnrollPossible,
                    onEnrollVoice = onEnrollVoice,
                    onClearVoice = onClearVoice,
                )
            }

            // --- Apparence --------------------------------------------------
            Block(
                title = if (french) "APPARENCE" else "APPEARANCE",
                subtitle = if (french) "Orbe, couleurs, animations" else "Orb, colours, animations",
                expanded = isOpen("look"),
                onToggle = { toggle("look") },
            ) {
                OrbStylePanel(
                    style = orbStyle,
                    theme = orbTheme,
                    dynamic = orbDynamic,
                    french = french,
                    onOpenStyle = onOpenOrbStyle,
                    onTheme = onOrbTheme,
                    onDynamic = onOrbDynamic,
                )
            }

            // --- Permissions et accès --------------------------------------
            Block(
                title = if (french) "PERMISSIONS ET ACCÈS" else "PERMISSIONS & ACCESS",
                subtitle = if (french) "Accessibilité, notifications, urgence, batterie"
                else "Accessibility, notifications, emergency, battery",
                expanded = isOpen("access"),
                onToggle = { toggle("access") },
            ) {
                SettingsToggle(
                    title = if (french) "Assistant actif en arrière-plan" else "Background assistant",
                    subtitle = if (french) "Rappels, minuteurs et agent restent actifs"
                    else "Reminders, timers and agent stay active",
                    checked = assistantActive,
                    onChange = onAssistantActive,
                )

                PanelAction(if (french) "Accessibilité (lecture d'écran)" else "Accessibility (screen reading)") {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } catch (_: Exception) {
                    }
                }

                PanelAction(if (french) "Notifications système" else "System notifications") {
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

                // Contacts, agenda et SMS ne sont pas des interrupteurs Nexus :
                // Android les accorde au moment de l'action, puis ne redemande
                // plus après un refus définitif. Ce raccourci mène donc aux
                // autorisations réelles de l'application, sans les dupliquer.
                PanelAction(
                    if (french) "Autorisations Android (contacts, agenda, SMS)"
                    else "Android permissions (contacts, calendar, SMS)",
                ) {
                    try {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}"),
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } catch (_: Exception) {
                    }
                }

                EmergencySection(
                    french = french,
                    emergencyKeyword = emergencyKeyword,
                    emergencyContact = emergencyContact,
                    emergencyAction = emergencyAction,
                    onEmergencyKeyword = onEmergencyKeyword,
                    onEmergencyContact = onEmergencyContact,
                    onEmergencyAction = onEmergencyAction,
                )

                BatterySection(
                    french = french,
                    batteryGuard = batteryGuard,
                    onBatteryGuard = onBatteryGuard,
                )
            }

            // --- Messages et applications connectées ------------------------
            Block(
                title = if (french) "MESSAGES ET APPLICATIONS CONNECTÉES" else "MESSAGES & CONNECTED APPS",
                subtitle = if (french) "Gmail, WhatsApp, SMS" else "Gmail, WhatsApp, SMS",
                expanded = isOpen("apps"),
                onToggle = { toggle("apps") },
            ) {
                Text(
                    if (french) {
                        "SMS : lu via l'autorisation Android, sans ouvrir l'application. " +
                            "WhatsApp : lu via le service d'accessibilité Nexus (aucune API officielle). " +
                            "Gmail : API officielle avec le compte ci-dessous."
                    } else {
                        "SMS: read through the Android permission, without opening the app. " +
                            "WhatsApp: read through the Nexus accessibility service (no official API). " +
                            "Gmail: official API with the account below."
                    },
                    fontSize = 11.sp,
                    color = NexusDesign.Dim,
                )
                GmailAccountPanel(
                    french = french,
                    configured = gmailConfigured,
                    onSave = onSaveGmailAccount,
                    onClear = onClearGmailAccount,
                )
            }

            // --- À propos et diagnostic ------------------------------------
            Block(
                title = if (french) "À PROPOS ET DIAGNOSTIC" else "ABOUT & DIAGNOSTICS",
                subtitle = if (french) "Version, moteurs, sauvegarde" else "Version, engines, backup",
                expanded = isOpen("about"),
                onToggle = { toggle("about") },
            ) {
                Text(
                    if (french) "Nexus $version" else "Nexus $version",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = NexusDesign.Fg,
                )
                val active = aiEngines.firstOrNull { it.id == aiEngineId }
                Text(
                    if (french) {
                        "${aiEngines.count { it.configured }}/${aiEngines.size} moteur(s) configuré(s) · " +
                            "principal : ${active?.label ?: aiEngineId} (${active?.model ?: "?"})"
                    } else {
                        "${aiEngines.count { it.configured }}/${aiEngines.size} engine(s) configured · " +
                            "primary: ${active?.label ?: aiEngineId} (${active?.model ?: "?"})"
                    },
                    fontSize = 11.sp,
                    color = NexusDesign.Dim,
                )

                // Diagnostic réel : la dernière intention comprise, le moteur
                // qui a répondu, les autorisations Android et le journal.
                diagnostic?.let { info ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        info.lines(french).forEach { (label, value) ->
                            Row(verticalAlignment = Alignment.Top) {
                                Text(
                                    label,
                                    fontSize = 11.sp,
                                    color = NexusDesign.Dim,
                                    modifier = Modifier.width(132.dp),
                                )
                                Text(
                                    value,
                                    fontSize = 11.sp,
                                    color = NexusDesign.Fg,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    if (onShareDiagnostics != null) {
                        PanelAction(
                            if (french) "Partager le diagnostic et le journal"
                            else "Share diagnostics and log",
                        ) { onShareDiagnostics() }
                    }
                }

                PanelAction(if (french) "💾 Sauvegarder la conversation (txt)" else "💾 Save conversation (txt)") { onSaveChat() }
                PanelAction(strings.clearChat) { onClearChat() }
                PanelAction(strings.clearMemory) { onClearMemory() }
            }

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
 * Compte Gmail (Partie 4) : identifiant client OAuth Google + jeton de
 * rafraîchissement. Ces deux valeurs sont chiffrées avant stockage ; elles
 * permettent à Nexus de lire les e-mails par l'API officielle, en arrière-plan,
 * sans jamais ouvrir l'application Gmail. Sans elles, la lecture des e-mails
 * dit exactement quoi renseigner — elle ne prétend jamais avoir lu la boîte.
 */
@Composable
private fun GmailAccountPanel(
    french: Boolean,
    configured: Boolean,
    onSave: (String, String) -> Unit,
    onClear: () -> Unit,
) {
    val clientDraft = remember { mutableStateOf("") }
    val tokenDraft = remember { mutableStateOf("") }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (french) "COMPTE GMAIL" else "GMAIL ACCOUNT", style = NexusDesign.SectionStyle)
        Text(
            if (french) {
                "Pour lire et résumer tes e-mails, Nexus utilise l'API Gmail officielle en arrière-plan " +
                    "(OAuth) : il ne passe jamais par l'écran de l'application Gmail. Colle l'identifiant " +
                    "client Google et le jeton de rafraîchissement obtenus pour cette application. " +
                    "Les deux valeurs sont chiffrées sur le téléphone ; rien n'est envoyé ailleurs."
            } else {
                "To read and summarise your emails, Nexus uses the official Gmail API in the background " +
                    "(OAuth): it never goes through the Gmail app screen. Paste the Google client ID and " +
                    "the refresh token issued for this app. Both are encrypted on the phone; nothing is " +
                    "sent anywhere else."
            },
            fontSize = 11.sp,
            color = NexusDesign.Dim,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
                .border(1.dp, NexusDesign.Hairline, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                if (configured) {
                    if (french) "Accès Gmail enregistré" else "Gmail access saved"
                } else {
                    if (french) "Aucun accès Gmail" else "No Gmail access"
                },
                fontSize = 11.sp,
                color = if (configured) NexusDesign.Accent else NexusDesign.Dim,
            )
            androidx.compose.material3.TextField(
                value = clientDraft.value,
                onValueChange = { clientDraft.value = it },
                singleLine = true,
                placeholder = {
                    Text(
                        if (french) "Identifiant client Google (…apps.googleusercontent.com)"
                        else "Google client ID (…apps.googleusercontent.com)",
                        fontSize = 12.sp,
                        color = NexusDesign.Dim,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                shape = NexusDesign.ShapeInput,
                colors = fieldColors(),
            )
            androidx.compose.material3.TextField(
                value = tokenDraft.value,
                onValueChange = { tokenDraft.value = it },
                singleLine = true,
                placeholder = {
                    Text(
                        if (french) "Jeton de rafraîchissement" else "Refresh token",
                        fontSize = 12.sp,
                        color = NexusDesign.Dim,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                shape = NexusDesign.ShapeInput,
                colors = fieldColors(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallAction(
                    label = if (french) "Enregistrer" else "Save",
                    active = true,
                    onClick = {
                        val client = clientDraft.value.trim()
                        val token = tokenDraft.value.trim()
                        if (client.isNotEmpty() && token.isNotEmpty()) {
                            onSave(client, token)
                            clientDraft.value = ""
                            tokenDraft.value = ""
                        }
                    },
                )
                if (configured) {
                    SmallAction(
                        label = if (french) "Oublier" else "Forget",
                        active = false,
                        onClick = onClear,
                    )
                }
            }
        }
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
    /** true = clé réellement écrite dans le stockage chiffré. */
    onSaveKey: (String, String) -> Boolean,
    onClearKey: (String) -> Unit,
    onSaveModel: (String, String) -> Unit,
) {
    val keyDrafts = remember { mutableStateMapOf<String, String>() }
    val modelDrafts = remember { mutableStateMapOf<String, String>() }
    // Clé masquée par défaut : œil pour la révéler seulement si nécessaire.
    val revealed = remember { mutableStateMapOf<String, Boolean>() }
    // Verdict d'enregistrement par moteur (id du moteur → écriture réussie).
    var saved by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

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
                    onValueChange = {
                        keyDrafts[engine.id] = it
                        // Une nouvelle saisie invalide le verdict précédent.
                        if (saved?.first == engine.id) saved = null
                    },
                    singleLine = true,
                    visualTransformation = if (revealed[engine.id] == true) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clickable { revealed[engine.id] = revealed[engine.id] != true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (revealed[engine.id] == true) Icons.Filled.VisibilityOff
                                else Icons.Filled.Visibility,
                                contentDescription = if (revealed[engine.id] == true) {
                                    if (french) "Masquer la clé" else "Hide key"
                                } else {
                                    if (french) "Révéler la clé" else "Reveal key"
                                },
                                tint = NexusDesign.Fog,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                    placeholder = {
                        Text(
                            if (engine.configured) {
                                if (french) "Clé enregistrée — colle une nouvelle clé pour la remplacer"
                                else "Key saved — paste a new key to replace it"
                            } else if (french) {
                                "Colle ta clé API ici"
                            } else {
                                "Paste your API key here"
                            },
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
                                // Écriture chiffrée immédiate : le verdict dit
                                // la vérité, jamais « enregistré » à l'aveugle.
                                val written = onSaveKey(engine.id, key)
                                saved = engine.id to written
                                if (written) {
                                    keyDrafts[engine.id] = ""
                                    revealed[engine.id] = false
                                }
                            }
                            val model = modelDrafts[engine.id]?.trim().orEmpty()
                            if (model.isNotEmpty()) onSaveModel(engine.id, model)
                        },
                    )
                    if (engine.configured) {
                        SmallAction(
                            label = if (french) "Effacer la clé" else "Clear key",
                            active = false,
                            onClick = {
                                saved = null
                                onClearKey(engine.id)
                            },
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

                // Confirmation d'enregistrement : vert seulement si l'écriture
                // chiffrée a réellement réussi. Le bouton « Tester » juste
                // au-dessus vérifie ensuite que le service accepte la clé.
                saved?.takeIf { it.first == engine.id }?.let { (_, written) ->
                    Text(
                        if (written) {
                            if (french) "Clé enregistrée ✓ — appuie sur « Tester » pour vérifier qu'elle est acceptée."
                            else "Key saved ✓ — tap “Test” to check that the service accepts it."
                        } else {
                            if (french) "Échec de l'enregistrement : le stockage sécurisé a refusé la clé."
                            else "Saving failed: the secure store refused the key."
                        },
                        fontSize = 11.sp,
                        color = if (written) NexusDesign.Accent else NexusDesign.Danger,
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

/* -------------------------------------------------------------------------- */
/* Partie 7 — fonctions Jarvis (ton, voix, urgence, contexte, batterie)        */
/* -------------------------------------------------------------------------- */

@Composable
private fun SettingsToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, color = NexusDesign.Fg)
            Text(subtitle, fontSize = 11.sp, color = NexusDesign.Dim)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ToneSection(
    french: Boolean,
    tone: com.nexus.assistant.core.local.ResponseTone,
    onTone: (com.nexus.assistant.core.local.ResponseTone) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel(if (french) "Ton des réponses" else "Reply tone")
        Segment(
            value = tone,
            options = listOf(
                com.nexus.assistant.core.local.ResponseTone.AUTO to (if (french) "Auto" else "Auto"),
                com.nexus.assistant.core.local.ResponseTone.FORMAL to (if (french) "Formel" else "Formal"),
                com.nexus.assistant.core.local.ResponseTone.CASUAL to (if (french) "Détente" else "Casual"),
            ),
            onChange = onTone,
        )
        Text(
            if (french) "Automatique suit la personnalité choisie. Formel = travail, détente = conversation."
            else "Auto follows the chosen personality. Formal = work, casual = everyday chat.",
            fontSize = 11.sp,
            color = NexusDesign.Dim,
        )
    }
}

@Composable
private fun VoiceGateSection(
    french: Boolean,
    voiceGate: Boolean,
    onVoiceGate: (Boolean) -> Unit,
    voiceEnrolled: Boolean,
    voiceEnrollPossible: Boolean,
    onEnrollVoice: () -> Unit,
    onClearVoice: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel(if (french) "Reconnaissance de ma voix" else "My voice recognition")
        SettingsToggle(
            title = if (french) "Filtrer par ma voix" else "Filter by my voice",
            subtitle = if (french) {
                if (!voiceEnrolled) "Enregistre d'abord ta voix ci-dessous"
                else "Une autre voix n'interrompt plus Nexus pendant qu'il parle"
            } else {
                if (!voiceEnrolled) "Enrol your voice below first"
                else "Another voice no longer interrupts Nexus while it speaks"
            },
            checked = voiceGate,
            onChange = onVoiceGate,
        )
        if (voiceEnrolled) {
            PanelAction(if (french) "Effacer le profil vocal" else "Clear voice profile", onClearVoice)
        } else {
            PanelAction(
                if (!voiceEnrollPossible) {
                    if (french) "Micro indisponible pour l'enrôlement" else "Microphone unavailable for enrolment"
                } else if (french) {
                    "Enrôler ma voix (3 × 2,5 s)"
                } else {
                    "Enrol my voice (3 × 2.5 s)"
                },
                onEnrollVoice,
            )
        }
        Text(
            if (french) {
                "Limite honnête : la reconnaissance vocale Android ne livre que du texte, donc Nexus " +
                    "vérifie la voix là où il possède l'audio (pendant qu'il parle, quand quelqu'un l'interrompt). " +
                    "Ce n'est pas une biométrie de sécurité."
            } else {
                "Honest limit: Android speech recognition only gives text, so Nexus checks the voice where it " +
                    "owns the audio (while speaking, when someone interrupts). This is not security biometrics."
            },
            fontSize = 10.sp,
            color = NexusDesign.Dim,
        )
    }
}

@Composable
private fun EmergencySection(
    french: Boolean,
    emergencyKeyword: String,
    emergencyContact: String,
    emergencyAction: String,
    onEmergencyKeyword: (String) -> Unit,
    onEmergencyContact: (String) -> Unit,
    onEmergencyAction: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel(if (french) "Mot-clé d'urgence" else "Emergency keyword")
        androidx.compose.material3.TextField(
            value = emergencyKeyword,
            onValueChange = onEmergencyKeyword,
            singleLine = true,
            placeholder = { Text(if (french) "ex. au secours" else "e.g. help me now") },
            modifier = Modifier.fillMaxWidth(),
            shape = NexusDesign.ShapeInput,
            colors = fieldColors(),
        )
        androidx.compose.material3.TextField(
            value = emergencyContact,
            onValueChange = onEmergencyContact,
            singleLine = true,
            placeholder = { Text(if (french) "Contact (nom ou numéro)" else "Contact (name or number)") },
            modifier = Modifier.fillMaxWidth(),
            shape = NexusDesign.ShapeInput,
            colors = fieldColors(),
        )
        Segment(
            value = emergencyAction,
            options = listOf(
                "call" to (if (french) "Appel" else "Call"),
                "sms" to "SMS",
            ),
            onChange = onEmergencyAction,
        )
        Text(
            if (french) {
                "Quand ce mot est prononcé, Nexus appelle ou envoie le SMS IMMÉDIATEMENT, sans confirmation. " +
                    "Il faut un mot-clé (3 lettres minimum) ET un contact : sinon rien n'est armé."
            } else {
                "When this word is said, Nexus calls or texts IMMEDIATELY, without confirmation. " +
                    "A keyword (3+ letters) AND a contact are required: otherwise nothing is armed."
            },
            fontSize = 10.sp,
            color = NexusDesign.Salmon,
        )
    }
}

@Composable
private fun BatterySection(
    french: Boolean,
    batteryGuard: Int?,
    onBatteryGuard: (Int?) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel(if (french) "Alerte batterie" else "Battery alert")
        Segment(
            value = batteryGuard,
            options = listOf(
                null to (if (french) "Off" else "Off"),
                10 to "10 %",
                20 to "20 %",
                30 to "30 %",
            ),
            onChange = onBatteryGuard,
        )
        Text(
            if (french) "Nexus te prévient quand la batterie descend sous ce seuil."
            else "Nexus warns you when the battery drops below this level.",
            fontSize = 11.sp,
            color = NexusDesign.Dim,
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

/**
 * Heure locale d'un rappel, formatée une seule fois par ligne (un
 * SimpleDateFormat par appel était à la fois inutile et coûteux pendant le
 * défilement d'une longue liste).
 */
private object ReminderClock {
    private val fmt = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.FRANCE)
    fun format(millis: Long): String = synchronized(fmt) { fmt.format(java.util.Date(millis)) }
}

/** Titre de section + compteur (ligne d'en-tête d'une liste paresseuse). */
@Composable
private fun SectionTitle(title: String, count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = NexusDesign.SectionStyle)
        Spacer(Modifier.width(8.dp))
        Text("$count", style = NexusDesign.MonoChip.copy(color = NexusDesign.Dim))
    }
}

@Composable
private fun EmptySection(empty: String) {
    Text(empty, fontSize = 13.sp, color = NexusDesign.Dim)
}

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
        // Liste paresseuse : la mémoire peut contenir des centaines de faits
        // et de notes ; seules les lignes visibles sont composées.
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
        ) {
            item(key = "facts-title") { SectionTitle(strings.facts, memories.size) }
            if (memories.isEmpty()) {
                item(key = "facts-empty") { EmptySection(strings.noFacts) }
            } else {
                items(memories, key = { "fact-${it.id}" }) { m ->
                    RowItem(m.fact, null) { onDeleteMemory(m.id) }
                }
            }

            item(key = "notes-title") {
                Spacer(Modifier.height(20.dp))
                SectionTitle(strings.notes, notes.size)
            }
            if (notes.isEmpty()) {
                item(key = "notes-empty") { EmptySection(strings.noNotes) }
            } else {
                items(notes, key = { "note-${it.id}" }) { n ->
                    RowItem(n.title, n.body) { onDeleteNote(n.id) }
                }
            }

            item(key = "reminders-title") {
                Spacer(Modifier.height(20.dp))
                SectionTitle(strings.reminders, reminders.size)
            }
            if (reminders.isEmpty()) {
                item(key = "reminders-empty") { EmptySection(strings.noReminders) }
            } else {
                items(reminders, key = { "reminder-${it.id}" }) { r ->
                    RowItem(r.text, ReminderClock.format(r.whenMillis)) {
                        onDeleteReminder(r.id)
                    }
                }
            }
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
        // Liste paresseuse : le panneau contient une centaine de commandes.
        // Les composer toutes à l'ouverture (Column + verticalScroll) coûtait
        // un gel visible à l'ouverture ; seules les cartes visibles existent
        // maintenant. Les clés sont les titres : aucune carte n'est recréée
        // quand on remonte la liste.
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                top = 12.dp,
                bottom = 24.dp,
            ),
        ) {
            items(strings.commandItems, key = { it.title }) { item ->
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
        }
    }
}
