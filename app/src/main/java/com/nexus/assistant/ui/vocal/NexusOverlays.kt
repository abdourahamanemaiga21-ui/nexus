package com.nexus.assistant.ui.vocal

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.nexus.assistant.ui.modern.NexusDesign
import com.nexus.assistant.core.local.MemoryFact
import com.nexus.assistant.core.tools.PermissionMessages
import com.nexus.assistant.ui.modern.CommandsPanel
import com.nexus.assistant.ui.modern.MemoryPanel
import com.nexus.assistant.ui.modern.NexusViewModel
import com.nexus.assistant.ui.modern.Panel
import com.nexus.assistant.ui.modern.SettingsPanel
import com.nexus.assistant.ui.modern.copy
import com.nexus.assistant.ui.modern.exportChat

/**
 * Demande de confirmation d'une action sensible (appel, SMS, action d'écran).
 *
 * Affichée par-dessus TOUS les onglets : la bannière du Chat ne suffisait pas,
 * un utilisateur sur l'écran Voix ne voyait jamais la demande. La même
 * demande existe en notification (Confirmer / Annuler) pour le hors-app, et
 * reste unique : une seule à la fois, retirée dès la réponse.
 */
@Composable
fun ConfirmationOverlay(
    text: String,
    french: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    /** Notifications refusées : le hors-app est impossible, on le dit. */
    notificationsBlocked: Boolean = false,
    onAllowNotifications: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .background(NexusDesign.Panel, NexusDesign.ShapePanel)
                .border(1.dp, NexusDesign.NexusRing, NexusDesign.ShapePanel)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (french) "CONFIRMATION" else "CONFIRMATION",
                style = NexusDesign.SectionStyle,
                color = NexusDesign.NexusBright,
            )
            Text(text, fontSize = 14.sp, color = NexusDesign.Fg)
            Text(
                when {
                    notificationsBlocked && french ->
                        "Notifications désactivées : cette fenêtre est le seul endroit où répondre. Autorise-les pour me répondre aussi hors de l'application."
                    notificationsBlocked ->
                        "Notifications are off: this window is the only place to answer. Allow them so you can also answer outside the app."
                    french ->
                        "Réponds ici, à la voix (« oui » / « non ») ou depuis la notification. Sans réponse, l'action est annulée."
                    else ->
                        "Answer here, by voice (“yes” / “no”) or from the notification. Without an answer, the action is cancelled."
                },
                fontSize = 11.sp,
                color = NexusDesign.Dim,
            )
            if (notificationsBlocked && onAllowNotifications != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NexusDesign.Raised, NexusDesign.ShapeSmall)
                        .border(1.dp, NexusDesign.NexusRing, NexusDesign.ShapeSmall)
                        .clickable(onClick = onAllowNotifications)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (french) "Autoriser les notifications" else "Allow notifications",
                        fontSize = 13.sp,
                        color = NexusDesign.NexusBright,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(NexusDesign.Nexus.copy(alpha = 0.22f), NexusDesign.ShapeSmall)
                        .border(1.dp, NexusDesign.NexusRing, NexusDesign.ShapeSmall)
                        .clickable(onClick = onConfirm)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (french) "Confirmer" else "Confirm",
                        fontSize = 14.sp,
                        color = NexusDesign.NexusBright,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(NexusDesign.Raised, NexusDesign.ShapeSmall)
                        .border(1.dp, NexusDesign.HairlineStrong, NexusDesign.ShapeSmall)
                        .clickable(onClick = onCancel)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (french) "Annuler" else "Cancel",
                        fontSize = 14.sp,
                        color = NexusDesign.Fog,
                    )
                }
            }
        }
    }
}

/**
 * Bannière d'autorisation Android manquante (par exemple les contacts pour
 * « appelle Maman »). Affichée par-dessus tous les onglets : elle explique
 * pourquoi, déclenche le vrai dialogue système, et laisse toujours une porte
 * de sortie (« Plus tard »). Un refus n'est pas une impasse silencieuse.
 */
@Composable
fun PermissionOverlay(
    permission: String,
    french: Boolean,
    onAllow: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 24.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(NexusDesign.Panel, NexusDesign.ShapePanel)
                .border(1.dp, NexusDesign.NexusRing, NexusDesign.ShapePanel)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                if (french) "AUTORISATION" else "PERMISSION",
                style = NexusDesign.SectionStyle,
                color = NexusDesign.NexusBright,
            )
            Text(
                PermissionMessages.explain(permission, french),
                fontSize = 13.sp,
                color = NexusDesign.Fg,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(NexusDesign.Nexus.copy(alpha = 0.22f), NexusDesign.ShapeSmall)
                        .border(1.dp, NexusDesign.NexusRing, NexusDesign.ShapeSmall)
                        .clickable(onClick = onAllow)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        PermissionMessages.allowLabel(permission, french),
                        fontSize = 13.sp,
                        color = NexusDesign.NexusBright,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(NexusDesign.Raised, NexusDesign.ShapeSmall)
                        .border(1.dp, NexusDesign.HairlineStrong, NexusDesign.ShapeSmall)
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (french) "Plus tard" else "Later",
                        fontSize = 13.sp,
                        color = NexusDesign.Fog,
                    )
                }
            }
        }
    }
}

/**
 * Rend les panneaux (réglages / mémoire / commandes) au niveau de la racine,
 * par-dessus n'importe quel onglet. Réutilise les panneaux existants du module
 * `ui.modern` : aucune logique dupliquée, seul le point d'affichage change.
 */
@Composable
fun NexusOverlayHost(
    viewModel: NexusViewModel,
    ui: NexusViewModel.UiState,
) {
    if (ui.panel == Panel.NONE) return

    val strings = copy(ui.settings.locale)
    val context = LocalContext.current
    // Verdict des tests de clé lancés depuis les réglages (un par moteur).
    val aiTests by viewModel.aiTests.collectAsState()

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            exportChat(context, ui)
        } else {
            Toast.makeText(context, "Stockage refusé", Toast.LENGTH_SHORT).show()
        }
    }

    fun saveChat() {
        if (Build.VERSION.SDK_INT >= 29) {
            exportChat(context, ui)
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) exportChat(context, ui)
            else saveLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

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
            voiceSession = ui.settings.voiceSession,
            onVoiceSession = { viewModel.setVoiceSession(it) },
            voices = androidx.compose.runtime.remember(ui.settings.ttsVoice) { viewModel.availableVoices() },
            selectedVoice = ui.settings.ttsVoice,
            onVoice = { viewModel.setVoice(it) },
            voiceRate = ui.settings.ttsRate,
            onVoiceRate = { viewModel.setVoiceRate(it) },
            onPreviewVoice = { viewModel.previewVoice() },
            orbStyle = ui.settings.orbStyle,
            onOpenOrbStyle = { viewModel.setOrbPicker(true) },
            orbTheme = ui.settings.orbTheme,
            onOrbTheme = { viewModel.setOrbTheme(it) },
            orbDynamic = ui.settings.orbDynamic,
            onOrbDynamic = { viewModel.setOrbDynamic(it) },
            aiEngines = viewModel.aiEngines(),
            aiEngineId = ui.settings.aiProviderId,
            aiTests = aiTests,
            onTestAiEngine = { viewModel.testAiEngine(it) },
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
}
