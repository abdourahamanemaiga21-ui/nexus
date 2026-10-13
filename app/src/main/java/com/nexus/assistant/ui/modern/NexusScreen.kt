package com.nexus.assistant.ui.modern

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.nexus.assistant.core.local.ChatLine
import com.nexus.assistant.core.local.CoreState
import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.core.local.MemoryFact
import com.nexus.assistant.ui.orb.OrbStage
import com.nexus.assistant.ui.orb.OrbStylePicker
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

@Composable
fun NexusScreen(
    viewModel: NexusViewModel,
    /**
     * false quand l'écran est hébergé par [com.nexus.assistant.ui.vocal.NexusRoot],
     * qui rend lui-même les panneaux (réglages/mémoire/commandes) par-dessus
     * tous les onglets. Évite un double rendu.
     */
    hostPanels: Boolean = true,
) {
    val ui by viewModel.ui.collectAsState()
    val voiceState by viewModel.voiceState.collectAsState()
    val voicePartial by viewModel.voicePartial.collectAsState()
    val micLevel by viewModel.voiceLevel.collectAsState()
    val strings = copy(ui.settings.locale)
    val context = LocalContext.current
    val listening = voiceState == com.nexus.assistant.voice.VoiceState.LISTENING

    viewModel.onShareChat = {
        val text = ui.messages.takeLast(20).joinToString("\n") { msg ->
            if (msg.fromUser) "[${ui.settings.userName.ifBlank { "toi" }}] ${msg.text}"
            else "[Nexus] ${msg.text}"
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_TITLE, "Nexus")
        }
        context.startActivity(Intent.createChooser(intent, "Partager avec…"))
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (!granted) viewModel.voice?.onMicrophoneDenied() }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) exportChat(context, ui) else Toast.makeText(context, "Stockage refusé", Toast.LENGTH_SHORT).show() }

    // Photo depuis le chat : capture appareil ou galerie → base64 JPEG → même
    // chemin vision que l'écran vocal (aucune logique IA dupliquée).
    var photoSheet by remember { mutableStateOf(false) }
    val chatCameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicturePreview(),
    ) { bitmap ->
        bitmap?.let { viewModel.send("", imageBase64 = PhotoAttach.encode(it)) }
    }
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        uri?.let { picked ->
            val encoded = PhotoAttach.encode(context, picked)
            if (encoded != null) {
                viewModel.send("", imageBase64 = encoded)
            } else {
                Toast.makeText(context, strings.photoDenied, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun startMic() {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) viewModel.voice?.startListening() else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun saveChat() {
        if (Build.VERSION.SDK_INT >= 29) {
            exportChat(context, ui)
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) exportChat(context, ui)
            else saveLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    // Les encarts système (barre d'état, barre de navigation) sont déjà
    // réservés par NexusRoot : ici on ne gère que le clavier, pour ne pas
    // décaler deux fois le contenu et laisser la barre de saisie visible.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexusDesign.Ink)
            .imePadding(),
    ) {
        if (!ui.settings.onboarded) {
            Onboarding(strings = strings, onEnter = { viewModel.completeOnboarding(it) })
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                TopBar(
                    strings = strings,
                    core = ui.core,
                    onMemory = { viewModel.setPanel(Panel.MEMORY) },
                    onSettings = { viewModel.setPanel(Panel.SETTINGS) },
                    onShare = { viewModel.shareChat() },
                )

                if (ui.error != null) ErrorBanner(ui.error!!)

                ui.pendingConfirmation?.let { pending ->
                    ConfirmBanner(
                        text = pending,
                        onConfirm = { viewModel.confirmPending(true) },
                        onCancel = { viewModel.confirmPending(false) },
                    )
                }

                // Orbe Nexus : même moteur et même niveau d'animation que
                // l'écran vocal (niveau micro réel + styles vivants).
                OrbHero(
                    strings = strings,
                    core = if (listening) CoreState.LISTENING else ui.core,
                    partial = voicePartial,
                    listening = listening,
                    onPress = ::startMic,
                    onLongPress = { viewModel.setOrbPicker(true) },
                    style = ui.settings.orbStyle,
                    audioLevel = if (listening) micLevel else 0f,
                    expand = ui.messages.isEmpty(),
                )

                ChatThread(
                    strings = strings,
                    messages = ui.messages,
                    onSuggestion = { viewModel.send(it) },
                    modifier = Modifier.weight(1f),
                )

                // Messages gardés (Nexus occupé ou IA injoignable) : dit
                // franchement, avec le nombre exact en attente.
                if (ui.pending > 0) {
                    PendingBanner(
                        count = ui.pending,
                        french = ui.settings.locale == Locale.FR,
                        retry = { viewModel.refreshConnection() },
                    )
                }

                // Barre de saisie : toujours utilisable, même pendant que
                // Nexus réfléchit ou parle (le message est mis en file).
                Composer(
                    strings = strings,
                    busy = ui.busy,
                    onSend = { viewModel.send(it) },
                    onMic = ::startMic,
                    onCommands = { viewModel.setPanel(Panel.COMMANDS) },
                    onPhoto = { photoSheet = true },
                )
            }
        }

        // Choix de la source : appareil photo ou galerie. Affiché au-dessus du
        // fil, refermé par sélection ou en touchant l'arrière-plan.
        if (photoSheet) {
            PhotoSheet(
                strings = strings,
                onCamera = {
                    photoSheet = false
                    chatCameraLauncher.launch(null)
                },
                onGallery = {
                    photoSheet = false
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onClose = { photoSheet = false },
            )
        }

        if (!hostPanels) return@Box

        when (ui.panel) {
            Panel.SETTINGS -> SettingsPanel(
                strings = strings,
                locale = ui.settings.locale,
                userName = ui.settings.userName,
                voiceMode = ui.settings.voiceMode,
                personality = ui.settings.personality,
                assistantActive = ui.settings.assistantActive,
                onAssistantActive = { viewModel.setAssistantActive(it) },
                onName = { viewModel.setUserName(it) },
                onLocale = { viewModel.setLocale(it) },
                onVoiceMode = { viewModel.setVoiceMode(it) },
                onPersonality = { viewModel.setPersonality(it) },
                onClearChat = { viewModel.clearChat() },
                onClearMemory = { viewModel.clearMemories() },
                onSaveChat = ::saveChat,
                wakeWord = ui.settings.wakeWord,
                onWakeWord = { viewModel.setWakeWord(it) },
                smartOffline = ui.settings.smartOffline,
                onSmartOffline = { viewModel.setSmartOffline(it) },
                voiceConversation = ui.settings.voiceConversation,
                onVoiceConversation = { viewModel.setVoiceConversation(it) },
                voices = rememberVoices(viewModel, ui.settings.ttsVoice),
                selectedVoice = ui.settings.ttsVoice,
                onVoice = { viewModel.setVoice(it) },
                voiceRate = ui.settings.ttsRate,
                onVoiceRate = { viewModel.setVoiceRate(it) },
                onPreviewVoice = { viewModel.previewVoice() },
                orbStyle = ui.settings.orbStyle,
                onOpenOrbStyle = { viewModel.setOrbPicker(true) },
                orbTheme = ui.settings.orbTheme,
                onOrbTheme = { viewModel.setOrbTheme(it) },
                aiEngines = viewModel.aiEngines(),
                aiEngineId = ui.settings.aiProviderId,
                onSelectAiEngine = { viewModel.setAiEngine(it) },
                onSaveAiKey = { id, key -> viewModel.saveAiKey(id, key) },
                onClearAiKey = { viewModel.clearAiKey(it) },
                onSaveAiModel = { id, model -> viewModel.setAiModel(id, model) },
                onClose = { viewModel.setPanel(Panel.NONE) },
            )

            Panel.MEMORY -> MemoryPanel(
                strings = strings,
                memories = ui.memories.mapIndexed { i, f -> MemoryFact(id = i.toString(), fact = f) },
                notes = ui.notes,
                reminders = ui.reminders,
                onDeleteMemory = { viewModel.deleteMemory(it) },
                onDeleteNote = { viewModel.deleteNote(it) },
                onDeleteReminder = { viewModel.deleteReminder(it) },
                onClose = { viewModel.setPanel(Panel.NONE) },
            )

            Panel.COMMANDS -> CommandsPanel(
                strings = strings,
                onUse = { viewModel.send(it) },
                onClose = { viewModel.setPanel(Panel.NONE) },
            )

            Panel.NONE -> Unit
        }

        // Sélecteur « STYLE DE L'ORBE » superposé (appui long / réglages).
        if (ui.orbPicker) {
            OrbStylePicker(
                selected = ui.settings.orbStyle,
                french = ui.settings.locale == Locale.FR,
                onSelect = {
                    viewModel.setOrbStyle(it)
                    viewModel.setOrbPicker(false)
                },
                onClose = { viewModel.setOrbPicker(false) },
            )
        }
    }
}

/** Export de la conversation en fichier txt : Download/Nexus (MediaStore API 29+). */
internal fun exportChat(context: android.content.Context, ui: NexusViewModel.UiState) {
    if (ui.messages.isEmpty()) {
        Toast.makeText(context, "Aucune conversation à sauvegarder", Toast.LENGTH_SHORT).show()
        return
    }
    val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", java.util.Locale.US).format(Date())
    val title = "Nexus_Conversation_$stamp.txt"
    val body = buildString {
        appendLine("Nexus — conversation du ${SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.FRANCE).format(Date())}")
        appendLine("Utilisateur : ${ui.settings.userName.ifBlank { "—" }}")
        appendLine("----------------------------------------")
        ui.messages.forEach { msg ->
            appendLine("[${SimpleDateFormat("HH:mm", java.util.Locale.FRANCE).format(Date(msg.createdAt))}] ${if (msg.fromUser) ui.settings.userName.ifBlank { "Toi" } else "Nexus"} : ${msg.text}")
            if (msg.actionLabels.isNotEmpty()) appendLine("    ⚙ ${msg.actionLabels.joinToString(" · ")}")
        }
        appendLine("----------------------------------------")
        appendLine("Faits retenus : ${ui.memories.joinToString(" ; ").ifBlank { "—" }}")
    }
    try {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, title)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Nexus")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("insert null")
            context.contentResolver.openOutputStream(uri)?.use { it.write(body.toByteArray()) }
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!dir.exists()) dir.mkdirs()
            File(dir, title).writeText(body)
        }
        Toast.makeText(context, "Sauvegardé : Download/Nexus/$title", Toast.LENGTH_LONG).show()
    } catch (e: Exception) {
        Toast.makeText(context, "Échec de sauvegarde : ${e.message}", Toast.LENGTH_LONG).show()
    }
}

/* ---------------------------------- Onboarding --------------------------- */

/**
 * Catalogue des voix installées, lu une fois par moteur TTS puis mémorisé :
 * l'interrogation du moteur est coûteuse et n'a pas à se répéter à chaque
 * recomposition des réglages.
 */
@Composable
private fun rememberVoices(
    viewModel: NexusViewModel,
    selectedVoice: String,
): List<com.nexus.assistant.voice.TtsVoice> =
    remember(selectedVoice) { viewModel.availableVoices() }

@Composable
internal fun Onboarding(strings: NexusCopy, onEnter: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CoreOrb(state = CoreState.IDLE, size = 110.dp, onPress = { })
        Spacer(Modifier.height(24.dp))
        Text(strings.appName, style = NexusDesign.TitleStyle, color = NexusDesign.Fg, fontSize = 30.sp)
        Spacer(Modifier.height(6.dp))
        Text(strings.tagline, fontSize = 13.sp, color = NexusDesign.Fog, textAlign = TextAlign.Center)
        Spacer(Modifier.height(32.dp))
        Text(strings.onboardingBody, fontSize = 14.sp, color = NexusDesign.Fg, textAlign = TextAlign.Center, lineHeight = 20.sp)
        Spacer(Modifier.height(28.dp))
        NexusField(
            value = name,
            onValueChange = { name = it },
            placeholder = strings.namePlaceholder,
        )
        Spacer(Modifier.height(14.dp))
        NexusButton(label = strings.enter, filled = true, onClick = { onEnter(name) })
    }
}

/* ------------------------------ Composants communs ----------------------- */

@Composable
private fun NexusField(value: String, onValueChange: (String) -> Unit, placeholder: String) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(fontSize = 15.sp, color = NexusDesign.Fg),
        cursorBrush = SolidColor(NexusDesign.Nexus),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .background(NexusDesign.Panel, NexusDesign.ShapeInput)
                    .border(1.dp, NexusDesign.HairlineStrong, NexusDesign.ShapeInput)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                if (value.isEmpty()) Text(placeholder, fontSize = 15.sp, color = NexusDesign.Dim)
                inner()
            }
        },
    )
}

@Composable
private fun NexusButton(label: String, filled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (filled) NexusDesign.Nexus.copy(alpha = 0.20f) else NexusDesign.Raised,
                NexusDesign.ShapeInput,
            )
            .border(
                1.dp,
                if (filled) NexusDesign.NexusFocus else NexusDesign.Hairline,
                NexusDesign.ShapeInput,
            )
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (filled) NexusDesign.NexusBright else NexusDesign.Fg,
        )
    }
}

/* --------------------------------- Barre du haut ------------------------- */

@Composable
private fun TopBar(
    strings: NexusCopy,
    core: CoreState,
    onMemory: () -> Unit,
    onSettings: () -> Unit,
    onShare: () -> Unit,
) {
    val status = when (core) {
        CoreState.IDLE -> strings.stateIdle
        CoreState.LISTENING -> strings.stateListening
        CoreState.THINKING -> strings.stateThinking
        CoreState.SPEAKING -> strings.stateSpeaking
        CoreState.EXECUTING -> strings.stateExecuting
        CoreState.ERROR -> strings.stateIdle
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(strings.appName, style = NexusDesign.TitleStyle, color = NexusDesign.Fg)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(
                            if (core == CoreState.IDLE || core == CoreState.ERROR) NexusDesign.Dim else NexusDesign.Nexus,
                            CircleShape,
                        ),
                )
                Spacer(Modifier.width(6.dp))
                Text(status, fontSize = 11.sp, color = NexusDesign.Fog)
            }
        }
        IconButton(onClick = onShare) {
            Icon(Icons.Default.Share, contentDescription = "Partager", tint = NexusDesign.Fog)
        }
        PanelButton(strings.memory, onMemory)
        Spacer(Modifier.width(8.dp))
        PanelButton(strings.settings, onSettings)
    }
}

@Composable
private fun PanelButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(NexusDesign.Raised, NexusDesign.ShapeChip)
            .border(1.dp, NexusDesign.Hairline, NexusDesign.ShapeChip)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(label, fontSize = 12.sp, color = NexusDesign.Fg)
    }
}

/* --------------------------- Orbe héros (états animés) -------------------- */

@Composable
private fun OrbHero(
    strings: NexusCopy,
    core: CoreState,
    partial: String,
    listening: Boolean,
    onPress: () -> Unit,
    onLongPress: () -> Unit,
    style: Int,
    audioLevel: Float,
    /** true tant que la conversation est vide : l'orbe occupe alors la vedette. */
    expand: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Même moteur (OrbStage + registre de styles) que l'écran vocal :
        // taille proche de celui-ci quand le fil est vide, puis orbe d'en-tête
        // généreux dès qu'on discute.
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            // La borne en hauteur garantit qu'il reste toujours de la place
            // au fil de discussion et à la barre de saisie.
            val side = if (expand) {
                minOf(maxWidth * 0.90f, 340.dp, maxHeight * 0.55f)
            } else {
                minOf(maxWidth * 0.55f, 200.dp, maxHeight * 0.45f)
            }
            OrbStage(
                state = core,
                audioLevel = audioLevel,
                style = style,
                onTap = onPress,
                onLongPress = onLongPress,
                modifier = Modifier.size(side),
            )
        }
        Spacer(Modifier.height(8.dp))
        val label = when (core) {
            CoreState.IDLE -> strings.stateIdle
            CoreState.LISTENING -> strings.stateListening
            CoreState.THINKING -> strings.stateThinking
            CoreState.SPEAKING -> strings.stateSpeaking
            CoreState.EXECUTING -> strings.stateExecuting
            CoreState.ERROR -> strings.stateIdle
        }
        Text(label, fontSize = 11.sp, color = NexusDesign.Dim)
        if (listening && partial.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "« $partial »",
                fontSize = 12.sp,
                color = NexusDesign.NexusBright,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
        }
    }
}

/* ---------------------------------- Bannières ---------------------------- */

@Composable
private fun ErrorBanner(error: String) {
    Text(
        error,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .background(NexusDesign.Danger.copy(alpha = 0.12f), NexusDesign.ShapeSmall)
            .border(1.dp, NexusDesign.Danger.copy(alpha = 0.3f), NexusDesign.ShapeSmall)
            .padding(12.dp),
        fontSize = 12.sp,
        color = NexusDesign.Danger,
    )
}

@Composable
private fun ConfirmBanner(text: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .background(NexusDesign.Nexus.copy(alpha = 0.10f), NexusDesign.ShapeSmall)
            .border(1.dp, NexusDesign.NexusRing, NexusDesign.ShapeSmall)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, fontSize = 12.sp, color = NexusDesign.Fg)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .background(NexusDesign.Nexus.copy(alpha = 0.2f), NexusDesign.ShapeSmall)
                    .clickable(onClick = onConfirm)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text("Confirmer", fontSize = 12.sp, color = NexusDesign.NexusBright)
            }
            Box(
                modifier = Modifier
                    .background(NexusDesign.Raised, NexusDesign.ShapeSmall)
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text("Annuler", fontSize = 12.sp, color = NexusDesign.Fog)
            }
        }
    }
}

/* --------------------------------- Fil de chat ---------------------------- */

@Composable
private fun ChatThread(
    strings: NexusCopy,
    messages: List<ChatLine>,
    onSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }
    if (messages.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(strings.emptyHint, fontSize = 13.sp, color = NexusDesign.Fog, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(strings.suggestions.take(4)) { s ->
                    Box(
                        modifier = Modifier
                            .background(NexusDesign.Raised, NexusDesign.ShapeChip)
                            .border(1.dp, NexusDesign.Hairline, NexusDesign.ShapeChip)
                            .clickable { onSuggestion(s) }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    ) {
                        Text(s, fontSize = 12.sp, color = NexusDesign.Fg)
                    }
                }
            }
        }
    } else {
        LazyColumn(
            state = listState,
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(messages, key = { it.id }) { line -> Bubble(line) }
        }
    }
}

@Composable
private fun Bubble(line: ChatLine) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (line.fromUser) Alignment.End else Alignment.Start,
    ) {
        val bubble = Modifier
            .widthIn(max = 300.dp)
            .background(
                if (line.fromUser) NexusDesign.Nexus.copy(alpha = 0.18f) else NexusDesign.Raised,
                NexusDesign.ShapeBubble,
            )
            .border(
                1.dp,
                if (line.fromUser) NexusDesign.NexusRing else NexusDesign.HairlineStrong,
                NexusDesign.ShapeBubble,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp)
        // Photo jointe : affichée dans la bulle au-dessus du texte, pour que
        // l'utilisateur voie exactement l'image qu'il a envoyée.
        val photo = line.imageDataBase64?.let { encoded ->
            remember(line.id) { PhotoAttach.decode(encoded) }
        }
        if (photo != null) {
            Column(
                modifier = bubble,
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Image(
                    bitmap = photo.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .widthIn(max = 240.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
                if (line.text.isNotBlank()) {
                    Text(
                        line.text,
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        color = NexusDesign.Fg,
                    )
                }
            }
        } else if (com.nexus.assistant.ui.math.MathParser.looksMathematical(line.text)) {
            com.nexus.assistant.ui.math.MathRichText(
                text = line.text,
                style = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
                color = NexusDesign.Fg,
                modifier = bubble,
            )
        } else {
            Text(
                line.text,
                modifier = bubble,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                color = NexusDesign.Fg,
            )
        }
        if (line.actionLabels.isNotEmpty()) {
            Text(
                "⚙ " + line.actionLabels.joinToString(" · "),
                fontSize = 10.sp,
                color = NexusDesign.Dim,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
private fun PendingBanner(count: Int, french: Boolean, retry: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (french) "⏳ $count message${if (count > 1) "s" else ""} en attente — envoi dès le retour de la connexion"
            else "⏳ $count message${if (count > 1) "s" else ""} waiting — sending when the connection returns",
            fontSize = 11.sp,
            color = NexusDesign.Salmon,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (french) "Réessayer" else "Retry",
            fontSize = 11.sp,
            color = NexusDesign.NexusBright,
            modifier = Modifier
                .background(NexusDesign.Raised, NexusDesign.ShapeChip)
                .border(1.dp, NexusDesign.Hairline, NexusDesign.ShapeChip)
                .clickable(onClick = retry)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

/* ---------------------------------- Composer ------------------------------ */

@Composable
private fun Composer(
    strings: NexusCopy,
    /** Nexus travaille : on peut écrire, l'envoi part dès qu'il a terminé. */
    busy: Boolean,
    onSend: (String) -> Unit,
    onMic: () -> Unit,
    onCommands: () -> Unit,
    /** Ouvre le choix « prendre une photo / galerie » (Phase 8). */
    onPhoto: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    fun submit() {
        val message = text.trim()
        if (message.isEmpty()) return
        onSend(message)
        text = ""
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(NexusDesign.Raised, CircleShape)
                .border(1.dp, NexusDesign.Hairline, CircleShape)
                .clickable(onClick = onCommands),
            contentAlignment = Alignment.Center,
        ) {
            Text("≡", fontSize = 20.sp, color = NexusDesign.Nexus)
        }
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            textStyle = TextStyle(fontSize = 14.sp, color = NexusDesign.Fg),
            cursorBrush = SolidColor(NexusDesign.Nexus),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, keyboardType = KeyboardType.Text),
            keyboardActions = KeyboardActions(onSend = { submit() }),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .background(NexusDesign.Panel, NexusDesign.ShapeComposer)
                        .border(1.dp, NexusDesign.HairlineStrong, NexusDesign.ShapeComposer)
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                ) {
                    if (text.isEmpty()) Text(strings.placeholder, fontSize = 14.sp, color = NexusDesign.Dim)
                    inner()
                }
            },
        )
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(NexusDesign.Raised, CircleShape)
                .border(1.dp, NexusDesign.Hairline, CircleShape)
                .clickable(onClick = onPhoto),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.PhotoCamera,
                contentDescription = strings.photoTitle,
                tint = NexusDesign.Nexus,
                modifier = Modifier.size(22.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(NexusDesign.Nexus.copy(alpha = if (busy) 0.10f else 0.20f), CircleShape)
                .border(1.dp, if (busy) NexusDesign.Hairline else NexusDesign.NexusFocus, CircleShape)
                .clickable {
                    if (text.isNotBlank()) submit() else onMic()
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                when {
                    text.isNotBlank() -> "↑"
                    busy -> "⋯"
                    else -> "◎"
                },
                fontSize = 20.sp,
                color = NexusDesign.NexusBright,
            )
        }
    }
}

/* ----------------------------------- Photo -------------------------------- */

/**
 * Choix de la source d'une photo envoyée au chat : appareil photo ou galerie.
 * Deux entrées, un seul résultat — une image envoyée à Nexus pour analyse.
 */
@Composable
private fun PhotoSheet(
    strings: NexusCopy,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onClose: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexusDesign.Ink.copy(alpha = 0.78f))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .background(NexusDesign.CardDeep, NexusDesign.ShapePanel)
                .border(1.dp, NexusDesign.HairlineStrong, NexusDesign.ShapePanel)
                .padding(horizontal = 16.dp, vertical = 18.dp)
                .clickable(enabled = false) {}, // le panneau avale les clics
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                strings.photoTitle,
                color = NexusDesign.Fg,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
            )
            PhotoChoice(strings.photoCamera, "◎", onCamera)
            PhotoChoice(strings.photoGallery, "▤", onGallery)
            Text(strings.photoHint, color = NexusDesign.Dim, fontSize = 11.sp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClose)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(strings.close, color = NexusDesign.Fog, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun PhotoChoice(label: String, glyph: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexusDesign.Raised, RoundedCornerShape(12.dp))
            .border(1.dp, NexusDesign.Hairline, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(glyph, fontSize = 18.sp, color = NexusDesign.NexusBright)
        Text(label, fontSize = 14.sp, color = NexusDesign.Fg)
    }
}
