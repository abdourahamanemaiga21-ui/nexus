package com.nexus.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.content.ContextCompat
import com.nexus.assistant.ai.AIManager
import com.nexus.assistant.ai.GeminiProvider
import com.nexus.assistant.ai.GroqProvider
import com.nexus.assistant.ai.SecureApiKeyStore
import com.nexus.assistant.ai.XAIProvider
import com.nexus.assistant.core.NexusBrain
import com.nexus.assistant.core.NexusMessage
import com.nexus.assistant.core.NexusState
import com.nexus.assistant.ui.ChatViewModel
import com.nexus.assistant.voice.AndroidSpeechEngine
import com.nexus.assistant.voice.AndroidTTSManager
import com.nexus.assistant.voice.VoiceState

// Palette : noir profond + violet néon
val NexusBackground = Color(0xFF0A0A0F)
val NexusSurface = Color(0xFF15121F)
val NexusPurple = Color(0xFF9D4EFF)
val NexusPurpleDim = Color(0xFF6B2FB3)
val NexusText = Color(0xFFEDEBF5)

class MainActivity : ComponentActivity() {

    /**
     * Câblage Phase E : NexusBrain délègue les demandes conversationnelles à
     * AIManager (Gemini primaire ; Groq/xAI déclarés mais indisponibles). La
     * clé vient du stockage chiffré (Keystore) ou du fichier local non
     * versionné — jamais du code, de Git ou des logs.
     */
    private val viewModel: ChatViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val keyStore = SecureApiKeyStore.create(applicationContext)
                val ai = AIManager(
                    // Rapide en primaire, robuste en repli : si le modele lite
                    // est surcharge (503), AIManager reessaie avec 3.8-flash
                    // avant de declencher les fournisseurs non implementes.
                    primary = GeminiProvider(keyProvider = keyStore),
                    fallbacks = listOf(
                        GeminiProvider(keyProvider = keyStore, model = "gemini-3.8-flash"),
                        GroqProvider(),
                        XAIProvider(),
                    ),
                )
                // Phase G : moteurs vocaux réels (contexte application uniquement,
                // libérés dans onCleared du ViewModel — aucune fuite d'Activity).
                val appContext = applicationContext
                val speechEngine = AndroidSpeechEngine(appContext) { permission ->
                    ContextCompat.checkSelfPermission(appContext, permission)
                }
                val tts = AndroidTTSManager(appContext)
                return ChatViewModel(NexusBrain(ai = ai), speechEngine, tts) as T
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = NexusBackground,
                    surface = NexusSurface,
                    primary = NexusPurple,
                )
            ) {
                NexusScreen(viewModel)
            }
        }
    }
}

@Composable
fun NexusScreen(viewModel: ChatViewModel) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val voicePartial by viewModel.voicePartial.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceError.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val context = LocalContext.current

    // Permission microphone demandée uniquement au premier appui sur le micro
    // (jamais en boucle : refus → explication + usage texte intact).
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) viewModel.voice?.startListening()
        else viewModel.voice?.onMicrophoneDenied()
    }
    val onMicClick: () -> Unit = {
        val session = viewModel.voice
        if (session != null) {
            when (voiceState) {
                VoiceState.LISTENING -> session.stopListening()
                VoiceState.SPEAKING -> session.startListening() // interruption : TTS coupé puis écoute
                else -> {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) session.startListening()
                    else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }

    // Auto-scroll vers le dernier message.
    LaunchedEffect(ui.messages.size) {
        if (ui.messages.isNotEmpty()) listState.animateScrollToItem(ui.messages.lastIndex)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NexusBackground)
            .padding(16.dp)
    ) {
        NexusCore(state = ui.nexusState)

        Spacer(modifier = Modifier.height(16.dp))

        // Phase F : pendant une requête, indication de réflexion + annulation.
        if (ui.busy) {
            ThinkingBar(onCancel = viewModel::cancel)
            Spacer(modifier = Modifier.height(8.dp))
        }

        // Phase G : barres vocales (design ThinkingBar conservé).
        when (voiceState) {
            VoiceState.LISTENING -> {
                VoiceBar("Nexus écoute…", voicePartial, onStop = { viewModel.voice?.stopListening() })
                Spacer(modifier = Modifier.height(8.dp))
            }
            VoiceState.SPEAKING -> {
                VoiceBar("Nexus parle…", null, onStop = { viewModel.voice?.stopSpeaking() })
                Spacer(modifier = Modifier.height(8.dp))
            }
            else -> {}
        }

        // Phase G : erreur vocale lisible (permission refusée, moteur indisponible…)
        // avec accès aux réglages si le micro manque — jamais de boucle de demande.
        voiceError?.let { message ->
            val micGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            VoiceErrorBar(
                message = message,
                showSettings = !micGranted,
                onOpenSettings = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        ),
                    )
                },
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            items(ui.messages) { msg -> ChatBubble(msg) }
        }

        ui.pendingConfirmation?.let { pending ->
            Spacer(modifier = Modifier.height(8.dp))
            ConfirmationBar(
                text = pending.text,
                onConfirm = viewModel::confirmPendingAction,
                onCancel = viewModel::cancelPendingAction,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Phase G : bouton microphone (état visuel LISTENING en violet).
            IconButton(
                onClick = onMicClick,
                enabled = ui.inputEnabled,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = if (voiceState == VoiceState.LISTENING) NexusPurple else NexusSurface,
                ),
            ) {
                Text("🎙", fontSize = 18.sp)
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                enabled = ui.inputEnabled,
                placeholder = { Text("Écris à Nexus...", color = NexusText.copy(alpha = 0.4f)) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NexusPurple,
                    unfocusedBorderColor = NexusPurpleDim,
                    focusedTextColor = NexusText,
                    unfocusedTextColor = NexusText,
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = {
                    viewModel.send(input)
                    input = ""
                },
                enabled = ui.inputEnabled && input.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = NexusPurple)
            ) {
                Text("Envoyer")
            }
        }
    }
}

@Composable
fun NexusCore(state: NexusState) {
    val label = when (state) {
        NexusState.IDLE -> "IDLE"
        NexusState.LISTENING -> "LISTENING"
        NexusState.THINKING -> "THINKING"
        NexusState.SPEAKING -> "SPEAKING"
        NexusState.EXECUTING -> "EXECUTING"
        NexusState.ERROR -> "ERROR"
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .background(NexusPurpleDim, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(NexusPurple, CircleShape)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = NexusPurple,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Indicateur de réflexion + annulation de la requête en cours.
 * Style existant conservé (surface sombre, violet, texte Nexus).
 */
@Composable
fun ThinkingBar(onCancel: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexusSurface, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Nexus réfléchit…",
            color = NexusText.copy(alpha = 0.8f),
            fontSize = 13.sp,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = onCancel) {
            Text("Annuler", color = NexusText)
        }
    }
}

/**
 * Barre vocale (écoute ou lecture) : même style que ThinkingBar, design conservé.
 * [partial] : texte reconnu en direct pendant l'écoute (facultatif).
 */
@Composable
fun VoiceBar(label: String, partial: String?, onStop: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexusSurface, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, color = NexusPurple, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (!partial.isNullOrBlank()) {
                Text(
                    text = partial,
                    color = NexusText.copy(alpha = 0.6f),
                    fontSize = 12.sp,
                    fontStyle = FontStyle.Italic,
                )
            }
        }
        OutlinedButton(onClick = onStop) {
            Text("Arrêter", color = NexusText)
        }
    }
}

/**
 * Barre d'erreur vocale : même style que VoiceBar/ThinkingBar, design conservé.
 * [showSettings] propose d'ouvrir les réglages système quand le micro manque.
 */
@Composable
fun VoiceErrorBar(message: String, showSettings: Boolean, onOpenSettings: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexusSurface, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            color = NexusText.copy(alpha = 0.8f),
            fontSize = 13.sp,
            modifier = Modifier.weight(1f),
        )
        if (showSettings) {
            OutlinedButton(onClick = onOpenSettings) {
                Text("Réglages", color = NexusText)
            }
        }
    }
}

@Composable
fun ChatBubble(msg: NexusMessage) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = if (msg.fromUser) Arrangement.End else Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .background(
                    if (msg.fromUser) NexusPurple else NexusSurface,
                    RoundedCornerShape(12.dp)
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .widthIn(max = 280.dp)
        ) {
            Text(
                text = msg.text,
                color = if (msg.fromUser) Color.White else NexusText
            )
        }
    }
}

@Composable
fun ConfirmationBar(
    text: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexusSurface, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Text(text = text, color = NexusText, fontSize = 13.sp)
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = NexusPurple)) {
                Text("Confirmer")
            }
            OutlinedButton(onClick = onCancel) {
                Text("Annuler", color = NexusText)
            }
        }
    }
}
