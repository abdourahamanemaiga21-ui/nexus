package com.nexus.assistant.ui.vocal

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.nexus.assistant.core.local.CoreState
import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.ui.modern.NexusViewModel
import com.nexus.assistant.ui.modern.PhotoCapture
import com.nexus.assistant.ui.orb.OrbPalettes
import com.nexus.assistant.ui.orb.OrbStage
import com.nexus.assistant.voice.VoiceState

/**
 * Écran vocal principal (Phase 1) : en-tête avec état de connexion, orbe au
 * centre, libellé d'état, trois contrôles et caméra. Aucune logique
 * (IA, voix, actions, mémoire, services) n'est modifiée : tout passe par le
 * [NexusViewModel] existant.
 */
@Composable
fun VocalScreen(
    viewModel: NexusViewModel,
    onOpenOrbPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ui by viewModel.ui.collectAsState()
    val voiceState by viewModel.voiceState.collectAsState()
    val network by viewModel.connection.collectAsState()
    val aiHealth by viewModel.aiHealth.collectAsState()
    // Cause précise du dernier échec IA : permet de ne plus annoncer « hors
    // ligne » quand c'est en réalité la clé, le quota ou le modèle.
    val aiIssue by viewModel.aiIssue.collectAsState()
    // Indicateur discret du fournisseur IA réellement utilisé (« Groq (repli) »).
    val aiEngineUsed by viewModel.aiEngineUsed.collectAsState()
    // État RÉEL de la conversation continue (pas seulement le réglage mémorisé).
    val conversationActive by (viewModel.voice?.conversation ?: kotlinx.coroutines.flow.MutableStateFlow(false))
        .collectAsState()
    val french = ui.settings.locale == Locale.FR
    val context = LocalContext.current

    val listening = voiceState == VoiceState.LISTENING
    val core = if (listening) CoreState.LISTENING else ui.core
    val level = connectionLevel(network, viewModel.isAiConfigured(), aiHealth)

    // Le niveau micro (RMS normalisé 0..1) est lu DANS la zone de l'orbe
    // (voir plus bas), pas ici : collecté à la racine de l'écran, il changeait
    // 30 à 60 fois par seconde et recomposait tout l'écran vocal — en-tête,
    // libellé et contrôles compris. Confiné à l'orbe, le reste ne bouge plus.

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (!granted) viewModel.voice?.onMicrophoneDenied() }

    // Caméra : photo PLEIN FORMAT (fichier cache + FileProvider) → base64 →
    // même chemin vision que le reste de l'app. La miniature de
    // TakePicturePreview ne permettait pas de lire un document.
    var pendingPhoto by remember { mutableStateOf<java.io.File?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { saved ->
        val file = pendingPhoto
        pendingPhoto = null
        val encoded = if (saved) {
            PhotoCapture.encodeAndDelete(file)
        } else {
            // Annulée ou échouée : le temporaire est supprimé, rien n'est envoyé.
            PhotoCapture.delete(file)
            null
        }
        if (encoded != null) viewModel.onPhotoCaptured(encoded) else viewModel.onCaptureCancelled()
    }

    fun takePhoto() {
        val file = PhotoCapture.newFile(context)
        if (file == null) {
            viewModel.onCaptureCancelled()
            return
        }
        pendingPhoto = file
        cameraLauncher.launch(PhotoCapture.uriFor(context, file))
    }

    // « scanne ce document » / « reconnais ce QR code » : caméra ouverte ici.
    LaunchedEffect(ui.captureRequest) {
        if (ui.captureRequest != null) {
            viewModel.consumeCaptureRequest()
            takePhoto()
        }
    }

    fun startMic() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        // Conversation continue réglée : le micro reste ouvert après la réponse.
        if (granted) viewModel.startVoiceInput() else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        VocalTopBar(
            connectionLevel = level,
            connectionText = connectionLabel(network, level, french, aiHealth, aiIssue) +
                (aiEngineUsed?.takeIf { level == ConnectionLevel.READY }?.let { " · $it" } ?: ""),
            onRefreshConnection = { viewModel.refreshConnection() },
            onCamera = { takePhoto() },
        )

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val micLevel by viewModel.voiceLevel.collectAsState()
            val orbLevel = if (listening) micLevel else 0f
            // Orbe centré, avec une vraie marge : il ne colle plus aux bords
            // et laisse respirer le libellé d'état et les trois contrôles.
            // Plafonné pour rester équilibré sur les grands écrans.
            val side = minOf(maxWidth * 0.86f, maxHeight * 0.82f, 380.dp)
            // Décor holographique (Partie 8) : cadres hexagonaux + socle,
            // derrière l'orbe, dans le même carré.
            com.nexus.assistant.ui.orb.OrbDecor(
                state = core,
                accent = androidx.compose.ui.graphics.Color(OrbPalettes.effective(OrbPalettes.at(ui.settings.orbTheme), core, ui.settings.orbDynamic).accent),
                // Plus large que la sphère : les cadres hexagonaux doivent
                // être visibles AUTOUR d'elle, jamais coupés par le Canvas.
                modifier = Modifier.size(side * 1.18f),
                active = true,
            )
            OrbStage(
                state = core,
                audioLevel = orbLevel,
                style = ui.settings.orbStyle,
                onTap = { startMic() },
                onLongPress = onOpenOrbPicker,
                modifier = Modifier.size(side),
                // Couleur choisie par l'utilisateur, teintée par l'état réel
                // (écoute / réflexion / parole / action / panne) si activé.
                palette = OrbPalettes.at(ui.settings.orbTheme),
                dynamic = ui.settings.orbDynamic,
                showLogo = ui.settings.orbLogo,
            )
        }

        VocalStateLabel(core, french)

        VocalControls(
            continuousActive = conversationActive,
            listening = listening,
            onStop = { viewModel.stopAll() },
            // Bascule entre les deux modes vocaux : appel continu (micro ouvert)
            // ou silence intelligent (une question, une réponse).
            onToggleContinuous = { viewModel.toggleVoiceSession() },
            onPushToTalk = { startMic() },
        )

        // La racine (NexusRoot) réserve déjà l'espace de la barre flottante.
        Spacer(Modifier.height(8.dp))
    }
}
