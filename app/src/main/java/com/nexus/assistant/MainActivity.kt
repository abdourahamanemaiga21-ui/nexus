package com.nexus.assistant

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.core.content.ContextCompat
import com.nexus.assistant.ai.AIManager
import com.nexus.assistant.ai.GeminiProvider
import com.nexus.assistant.ai.GroqProvider
import com.nexus.assistant.ai.SecureApiKeyStore
import com.nexus.assistant.ai.XAIProvider
import com.nexus.assistant.android.AndroidActionExecutor
import com.nexus.assistant.android.AndroidGateways
import com.nexus.assistant.android.AndroidScreenGateway
import com.nexus.assistant.android.ConnectionMonitor
import com.nexus.assistant.android.NotificationHelper
import com.nexus.assistant.android.NexusAssistantService
import com.nexus.assistant.android.PrefsKeyValueStore
import com.nexus.assistant.core.local.NexusStore
import com.nexus.assistant.ui.modern.NexusDesign
import com.nexus.assistant.ui.modern.NexusViewModel
import com.nexus.assistant.ui.vocal.NexusRoot
import com.nexus.assistant.voice.AndroidSpeechEngine
import com.nexus.assistant.voice.AndroidTTSManager

/**
 * Activity du nouveau Nexus (design + fonctionnalités du zip) posée sur le
 * projet Nexus AI : cerveau cloud (AIManager Gemini/Groq/xAI), gateways
 * Phase H étendues (apps, réglages, calendrier, média, e-mail, navigateur,
 * composeur appel/SMS, AlarmManager), gateway vision écran (accessibilité),
 * service premier plan « assistant actif », notifications centralisées et
 * session vocale.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: NexusViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val appContext = applicationContext
                val keyStore = SecureApiKeyStore.create(appContext)

                // Cerveau cloud : Gemini flash-lite primaire, repli 3.8-flash,
                // Groq, xAI. Délais courts (12 s par fournisseur) : si le
                // primaire traîne plus de 4 s, le repli démarre en parallèle ;
                // un tour ne peut jamais dépasser 25 s au total.
                val ai = AIManager(
                    primary = GeminiProvider(keyProvider = keyStore, timeoutMillis = 12_000),
                    fallbacks = listOf(
                        GeminiProvider(keyProvider = keyStore, model = "gemini-3.8-flash", timeoutMillis = 12_000),
                        GroqProvider(),
                        XAIProvider(),
                    ),
                    timeoutMillis = 12_000,
                    hedgeDelayMillis = 4_000,
                    totalBudgetMillis = 25_000,
                )

                // Persistance locale du nouveau Nexus (réglages/mémoire/chat).
                val store = NexusStore(PrefsKeyValueStore(appContext))

                // Actions : gateways Phase H + extensions (apps, réglages,
                // calendrier, média, e-mail).
                val executor = AndroidActionExecutor(
                    context = appContext,
                    browser = AndroidGateways.AndroidBrowserLauncher(appContext),
                    dialer = AndroidGateways.AndroidDialerLauncher(appContext),
                    sms = AndroidGateways.AndroidSmsLauncher(appContext),
                    scheduler = AndroidGateways.AndroidReminderScheduler(appContext),
                    appLauncher = AndroidGateways.AndroidAppLauncher(appContext),
                    settingsLauncher = AndroidGateways.AndroidSettingsLauncher(appContext),
                    calendarLauncher = AndroidGateways.AndroidCalendarLauncher(appContext),
                    mediaGateway = AndroidGateways.AndroidMediaControllerGateway(appContext),
                    emailLauncher = AndroidGateways.AndroidEmailLauncher(appContext),
                )

                // Vision écran : accessibilité (lecture/tap/défilement/global).
                val screen = AndroidScreenGateway(appContext)

                // Session vocale : STT Android + TTS Android (libérés par le VM).
                val speechEngine = AndroidSpeechEngine(appContext) { permission ->
                    ContextCompat.checkSelfPermission(appContext, permission)
                }
                val tts = AndroidTTSManager(appContext)

                // Interruption vocale : le micro surveille pendant que Nexus parle.
                val bargeIn = com.nexus.assistant.voice.AndroidBargeInMonitor(appContext)

                return NexusViewModel(
                    ai = ai,
                    store = store,
                    executor = executor,
                    screen = screen,
                    tts = tts,
                    speechEngine = speechEngine,
                    bargeIn = bargeIn,
                    // Pastille de connexion de l'écran vocal : réseau réel + clé IA.
                    networkSource = ConnectionMonitor(appContext),
                    aiConfigured = { keyStore.hasApiKey("gemini") },
                ) as T
            }
        }
    }

    private val askNotif =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /**
     * Nexus au premier plan : le service de mot-clé libère le micro pour que
     * la session vocale de l'application puisse écouter sans compétition.
     * En arrière-plan, le mot-clé reprend la main.
     */
    override fun onStart() {
        super.onStart()
        com.nexus.assistant.voice.WakeWordService.pause()
    }

    override fun onStop() {
        com.nexus.assistant.voice.WakeWordService.resume()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Notifications : canaux + rappels/minuteurs/agent (API 33+).
        NotificationHelper.ensureChannels(this)
        if (Build.VERSION.SDK_INT >= 33) {
            askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        // Minuteur terminé → notification.
        viewModel.onTimerExpired = { label ->
            NotificationHelper.notifyTimerDone(this, label)
        }

        // Agent autonome → notification de progression.
        viewModel.onAgentProgress = { progress ->
            NotificationHelper.notifyAgentProgress(this, progress)
        }

        // Assistant actif → service premier plan.
        viewModel.onAssistantService = { active ->
            if (active) NexusAssistantService.start(this) else NexusAssistantService.stop(this)
        }

        // Activation vocale → service d'écoute du mot-clé « Nexus ».
        viewModel.onWakeWordService = { active ->
            if (active) {
                com.nexus.assistant.voice.WakeWordService.start(this)
            } else {
                com.nexus.assistant.voice.WakeWordService.stop(this)
            }
        }

        // Réglage persisté : relance du wake word si actif au démarrage.
        if (viewModel.ui.value.settings.wakeWord && !com.nexus.assistant.voice.WakeWordService.running) {
            com.nexus.assistant.voice.WakeWordService.start(this)
        }

        // Réglage persisté actif mais service absent (redémarrage app) : relance.
        if (viewModel.ui.value.settings.assistantActive && !NexusAssistantService.running) {
            NexusAssistantService.start(this)
        }

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = NexusDesign.Ink,
                    surface = NexusDesign.Panel,
                    primary = NexusDesign.Nexus,
                    onBackground = NexusDesign.Fg,
                    onSurface = NexusDesign.Fg,
                ),
            ) {
                NexusRoot(viewModel)
            }
        }
    }
}
