package com.nexus.assistant.ui.vocal

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.nexus.assistant.core.local.MemoryFact
import com.nexus.assistant.ui.modern.CommandsPanel
import com.nexus.assistant.ui.modern.MemoryPanel
import com.nexus.assistant.ui.modern.NexusViewModel
import com.nexus.assistant.ui.modern.Panel
import com.nexus.assistant.ui.modern.SettingsPanel
import com.nexus.assistant.ui.modern.copy
import com.nexus.assistant.ui.modern.exportChat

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
            voiceConversation = ui.settings.voiceConversation,
            onVoiceConversation = { viewModel.setVoiceConversation(it) },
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
}
