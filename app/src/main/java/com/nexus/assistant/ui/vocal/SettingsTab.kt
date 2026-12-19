package com.nexus.assistant.ui.vocal

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.nexus.assistant.CrashLog
import com.nexus.assistant.android.NexusAccessibilityService
import com.nexus.assistant.android.NotificationHelper
import com.nexus.assistant.ui.modern.NexusViewModel
import com.nexus.assistant.ui.modern.SettingsPanel
import com.nexus.assistant.ui.modern.copy
import com.nexus.assistant.ui.modern.exportChat

/**
 * Onglet « Paramètres » (troisième entrée de la barre du bas).
 *
 * C'est le même panneau que l'ancien écran superposé, rendu ici en plein
 * écran : aucun réglage n'est dupliqué ni perdu. [onClose] reste facultatif
 * pour l'affichage en panneau depuis le Chat.
 */
@Composable
fun SettingsScreen(
    viewModel: NexusViewModel,
    onClose: (() -> Unit)? = null,
) {
    val ui by viewModel.ui.collectAsState()
    val strings = copy(ui.settings.locale)
    val context = LocalContext.current
    // Verdict des tests de clé lancés depuis les réglages (un par moteur).
    val aiTests by viewModel.aiTests.collectAsState()
    // Liste des voix lue une seule fois par voix sélectionnée (pas à chaque
    // recomposition du panneau).
    val voices = remember(ui.settings.ttsVoice) { viewModel.availableVoices() }

    // --- Diagnostic réel (dernière intention, moteur, permissions, journal) --
    // Relecture de l'état des moteurs à chaque clé enregistrée ou effacée :
    // la mention « Clé enregistrée » / « Aucune clé » dit toujours la vérité.
    val keyRevision by viewModel.keyRevision.collectAsState()
    val aiEngines = remember(keyRevision) { viewModel.aiEngines() }
    val aiEngineUsed by viewModel.aiEngineUsed.collectAsState()
    val lastIntent by viewModel.lastIntent.collectAsState()
    fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    val diagnostics = DiagnosticInfo(
        lastIntent = lastIntent,
        // Le moteur affiché est celui qui a RÉPONDU, sinon le principal choisi.
        aiEngine = aiEngineUsed
            ?: aiEngines.firstOrNull { it.id == ui.settings.aiProviderId }?.label,
        configuredEngines = aiEngines.count { it.configured },
        totalEngines = aiEngines.size,
        contacts = granted(Manifest.permission.READ_CONTACTS),
        calendar = granted(Manifest.permission.READ_CALENDAR),
        sms = granted(Manifest.permission.READ_SMS),
        notifications = NotificationHelper.notificationsAllowed(context),
        accessibility = NexusAccessibilityService.Bridge.ready,
        crashLog = remember(context) { CrashLog.read(context) },
    )

    val shareDiagnostics = {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(
                Intent.EXTRA_SUBJECT,
                if (ui.settings.locale == com.nexus.assistant.core.local.Locale.FR) {
                    "Nexus — diagnostic"
                } else {
                    "Nexus — diagnostics"
                },
            )
            putExtra(
                Intent.EXTRA_TEXT,
                diagnostics.shareText(ui.settings.locale == com.nexus.assistant.core.local.Locale.FR),
            )
        }
        context.startActivity(
            Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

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

    SettingsPanel(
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
        // Agents spécialisés : rôles sur les commandes de code/revue/doc, et
        // missions multi-agents sur « mission : … » (désactivées par défaut).
        specialistsEnabled = ui.settings.specialistsEnabled,
        onSpecialistsEnabled = { viewModel.setSpecialistsEnabled(it) },
        specialistPipeline = ui.settings.specialistPipeline,
        onSpecialistPipeline = { viewModel.setSpecialistPipeline(it) },
        voiceSession = ui.settings.voiceSession,
        onVoiceSession = { viewModel.setVoiceSession(it) },
        voices = voices,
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
        aiEngines = aiEngines,
        aiEngineId = ui.settings.aiProviderId,
        aiTests = aiTests,
        onTestAiEngine = { viewModel.testAiEngine(it) },
        onSelectAiEngine = { viewModel.setAiEngine(it) },
        onSaveAiKey = { id, key -> viewModel.saveAiKey(id, key) },
        gmailConfigured = viewModel.isGmailConfigured(),
        onSaveGmailAccount = { client, token -> viewModel.saveGmailAccount(client, token) },
        onClearGmailAccount = { viewModel.clearGmailAccount() },
        onClearAiKey = { viewModel.clearAiKey(it) },
        onSaveAiModel = { id, model -> viewModel.setAiModel(id, model) },
        onClose = onClose,
        // Partie 7 : fonctions Jarvis.
        tone = ui.settings.tone,
        onTone = { viewModel.setTone(it) },
        voiceGate = ui.settings.voiceGate,
        onVoiceGate = { viewModel.setVoiceGate(it) },
        voiceEnrolled = viewModel.isVoiceEnrolled(),
        voiceEnrollPossible = viewModel.canEnrollVoice(),
        onEnrollVoice = { viewModel.enrollVoice() },
        onClearVoice = { viewModel.clearVoiceProfile() },
        emergencyKeyword = ui.settings.emergencyKeyword,
        emergencyContact = ui.settings.emergencyContact,
        emergencyAction = ui.settings.emergencyAction,
        onEmergencyKeyword = { viewModel.setEmergencyKeyword(it) },
        onEmergencyContact = { viewModel.setEmergencyContact(it) },
        onEmergencyAction = { viewModel.setEmergencyAction(it) },
        batteryGuard = ui.settings.batteryGuard,
        onBatteryGuard = { viewModel.setBatteryGuard(it) },
        diagnostic = diagnostics,
        onShareDiagnostics = shareDiagnostics,
    )
}
