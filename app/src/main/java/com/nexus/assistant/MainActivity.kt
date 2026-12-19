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
import com.nexus.assistant.ai.AiEngineRegistry
import com.nexus.assistant.ai.SecureApiKeyStore
import com.nexus.assistant.android.AndroidActionExecutor
import com.nexus.assistant.android.AndroidGateways
import com.nexus.assistant.android.AndroidMessages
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
 * projet Nexus AI : cerveau cloud (AIManager : Gemini, OpenAI, Groq, xAI,
 * OpenRouter, Mistral, DeepSeek, Cerebras, Anthropic), gateways
 * Phase H étendues (apps, réglages, calendrier, média, e-mail, navigateur,
 * composeur appel/SMS, AlarmManager), gateway vision écran (accessibilité),
 * service premier plan « assistant actif », notifications centralisées et
 * session vocale.
 */
class MainActivity : ComponentActivity() {

    companion object {
        const val PREFS_PERMS = "nexus_perms"
        const val KEY_NOTIF_ASKED = "notif_asked"
        /** Commande différée livrée par l'alarme (NexusDeferredReceiver). */
        const val EXTRA_DEFERRED_COMMAND = "deferred_command"
    }

    private val viewModel: NexusViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val appContext = applicationContext
                val keyStore = SecureApiKeyStore.create(appContext)

                // Moteurs IA réels : Gemini (protocole dédié) puis huit
                // services compatibles OpenAI (OpenAI, Groq, xAI, OpenRouter,
                // Mistral, DeepSeek, Cerebras, Anthropic). Le moteur principal
                // est choisi dans les réglages, les autres moteurs configurés
                // servent de secours. 20 s par moteur (une vraie génération
                // dépasse souvent 12 s), bascule dès 4 s de lenteur, plafond de
                // 35 s pour un tour. Les photos sont routées vers un moteur qui
                // sait les lire.
                val engines = AiEngineRegistry(keys = keyStore)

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
                    // Multi-fenêtrage : écran partagé et fenêtres flottantes,
                    // avec vérification réelle des capacités de l'appareil.
                    multiWindow = AndroidGateways.AndroidMultiWindowGateway(appContext),
                    emailLauncher = AndroidGateways.AndroidEmailLauncher(appContext),
                    // Carnet d'adresses : « appelle Maman » / « envoie un SMS à
                    // Maman » résolus par le nom, pas seulement par numéro ;
                    // les libellés (Orange, Malitel…) sont gérés aussi.
                    contacts = AndroidGateways.AndroidContactResolver(appContext),
                    // Horloge native : alarmes et minuteurs réellement posés
                    // dans l'application Horloge (vraies sonneries).
                    nativeClock = AndroidGateways.AndroidNativeClockGateway(appContext),
                    // Calendrier CalendarContract : lecture d'agenda et création
                    // directe d'événements (avec rappel Android).
                    calendar = AndroidGateways.AndroidCalendarStore(appContext),
                )

                // Vision écran : accessibilité (lecture/tap/défilement/global).
                val screen = AndroidScreenGateway(appContext)

                // Partie 4 : lecture et réponse aux messages, canal par canal.
                //  - SMS  : ContentResolver natif (READ_SMS), sans ouvrir l'app ;
                //  - Gmail : API officielle + OAuth, en arrière-plan ;
                //  - WhatsApp : service d'accessibilité uniquement.
                val gmailAccount = AndroidMessages.GoogleAccountStore(appContext)
                val gmailReader = AndroidMessages.AndroidGmailReader(appContext, gmailAccount)
                val whatsApp = AndroidMessages.AndroidWhatsAppGateway(
                    appContext,
                    AndroidGateways.AndroidAppLauncher(appContext),
                )
                val messageReader = AndroidMessages.AndroidMessageRouter(
                    sms = AndroidMessages.AndroidSmsReader(appContext),
                    gmail = gmailReader,
                    whatsApp = whatsApp,
                )
                val replySender = AndroidMessages.AndroidReplySender(
                    sms = AndroidGateways.AndroidSmsLauncher(appContext),
                    gmail = gmailReader,
                    whatsApp = whatsApp,
                )

                // Session vocale : STT Android + TTS Android (libérés par le VM).
                val speechEngine = AndroidSpeechEngine(appContext) { permission ->
                    ContextCompat.checkSelfPermission(appContext, permission)
                }
                val tts = AndroidTTSManager(appContext)

                // Interruption vocale : le micro surveille pendant que Nexus parle.
                val bargeIn = com.nexus.assistant.voice.AndroidBargeInMonitor(appContext)

                com.nexus.assistant.CrashLog.mark("factory : moteurs + store + gateways ok")
                val settings = store.snapshot.settings
                return NexusViewModel(
                    ai = engines.orchestrator(
                        primaryId = settings.aiProviderId,
                        overrides = settings.aiModels,
                    ),
                    store = store,
                    engines = engines,
                    executor = executor,
                    screen = screen,
                    // Partie 4 : lecture des messages puis envoi après validation.
                    messageReader = messageReader,
                    replySender = replySender,
                    // Compte Gmail (OAuth) : réglable dans les réglages de Nexus.
                    gmailAccount = gmailAccount,
                    tts = tts,
                    speechEngine = speechEngine,
                    bargeIn = bargeIn,
                    // Pastille de connexion de l'écran vocal : réseau réel + clé IA.
                    networkSource = ConnectionMonitor(appContext),
                    aiConfigured = { engines.hasAnyConfigured() },
                    // Partie 6 : exécution des nouvelles commandes Android.
                    quick = com.nexus.assistant.android.NexusQuickAndroid(appContext),
                    // Partie 7 : enrôlement de la voix pour le filtre vocal.
                    voiceSampler = com.nexus.assistant.voice.AndroidVoiceSampler(appContext) { permission ->
                        ContextCompat.checkSelfPermission(appContext, permission)
                    },
                ) as T
            }
        }
    }

    private val askNotif =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** Autorisation Android manquante (contacts par nom…) : vrai dialogue système. */
    private val askPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.onPermissionResult(granted)
        }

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

    override fun onDestroy() {
        // Le callback de notification ne doit pas survivre à l'écran : sinon
        // « Terminer » piloterait un ViewModel mort.
        com.nexus.assistant.voice.VoiceCallService.onStopRequested = null
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Jalons de démarrage : si l'application s'arrête sans exception Java,
        // le dernier jalon inscrit dit où (voir CrashLog → Download).
        com.nexus.assistant.CrashLog.mark("MainActivity.onCreate : début")

        // Notifications : canaux + rappels/minuteurs/agent (API 33+).
        NotificationHelper.ensureChannels(this)
        if (Build.VERSION.SDK_INT >= 33) {
            if (!NotificationHelper.notificationsAllowed(this)) {
                getSharedPreferences(PREFS_PERMS, MODE_PRIVATE)
                    .edit().putBoolean(KEY_NOTIF_ASKED, true).apply()
                askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        // Erreur interne pendant un tour (voix ou texte) : la cause exacte est
        // écrite dans Download/nexus-crash.txt, et l'application reste ouverte.
        // C'est le filet qui remplace le plantage brutal à la première phrase.
        viewModel.onInternalError = { error ->
            runCatching { CrashLog.write(this, error) }
        }

        // Minuteur terminé → notification.
        viewModel.onTimerExpired = { label ->
            NotificationHelper.notifyTimerDone(this, label)
        }

        // Agent autonome → notification de progression.
        viewModel.onAgentProgress = { progress ->
            NotificationHelper.notifyAgentProgress(this, progress)
        }

        // Confirmation d'action sensible → UNE notification avec Confirmer /
        // Annuler (la même demande est visible dans l'app, sur tous les
        // onglets). Elle est retirée dès que la réponse est donnée.
        viewModel.onConfirmationRequested = { description ->
            NotificationHelper.notifyConfirmation(this, description)
        }
        viewModel.onConfirmationDismissed = {
            NotificationHelper.cancelConfirmation(this)
        }

        // Notifications refusées : la demande ne peut arriver que dans
        // l'écran. On le dit dans la bannière et on propose l'autorisation
        // directement (dialogue, puis réglage système si Android refuse de
        // le réafficher).
        viewModel.notificationsBlocked = { !NotificationHelper.notificationsAllowed(this) }
        viewModel.onRequestNotificationPermission = {
            val asked = getSharedPreferences(PREFS_PERMS, MODE_PRIVATE)
            if (!asked.getBoolean(KEY_NOTIF_ASKED, false)) {
                asked.edit().putBoolean(KEY_NOTIF_ASKED, true).apply()
                askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                // Refus définitif : Android ne redemande plus. On ouvre
                // directement les réglages de notifications de l'application.
                startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName),
                )
            }
        }

        // Autorisation Android manquante signalée par un outil (contacts par
        // nom…) : la bannière déclenche le vrai dialogue système. Android ne
        // réaffiche plus la demande après un refus définitif → réglages de
        // l'application, pour ne jamais laisser l'utilisateur sans issue.
        viewModel.onRequestPermission = { permission ->
            val prefs = getSharedPreferences(PREFS_PERMS, MODE_PRIVATE)
            val askedKey = "asked_$permission"
            when {
                !prefs.getBoolean(askedKey, false) -> {
                    prefs.edit().putBoolean(askedKey, true).apply()
                    askPermission.launch(permission)
                }
                shouldShowRequestPermissionRationale(permission) -> askPermission.launch(permission)
                else -> startActivity(
                    android.content.Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:$packageName"),
                    ),
                )
            }
        }

        // Assistant actif → service premier plan.
        viewModel.onAssistantService = { active ->
            if (active) NexusAssistantService.start(this) else NexusAssistantService.stop(this)
        }

        // Mode appel continu → premier plan « microphone » + notification
        // « Nexus écoute en continu » (avec l'action Terminer). Le service suit
        // exactement la conversation : ouvert avec elle, fermé avec elle.
        viewModel.onCallService = { active ->
            if (active) {
                com.nexus.assistant.voice.VoiceCallService.start(this)
            } else {
                com.nexus.assistant.voice.VoiceCallService.stop(this)
            }
        }
        // « Terminer » depuis la notification arrête vraiment la conversation
        // (et donc libère le micro), au lieu de laisser un premier plan orphelin.
        com.nexus.assistant.voice.VoiceCallService.onStopRequested = {
            viewModel.stopAll()
        }

        // Activation vocale → service d'écoute du mot-clé « Nexus ».
        viewModel.onWakeWordService = { active ->
            if (active) {
                com.nexus.assistant.voice.WakeWordService.start(this)
            } else {
                com.nexus.assistant.voice.WakeWordService.stop(this)
            }
        }

        com.nexus.assistant.CrashLog.mark("onCreate : avant setContent")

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
        com.nexus.assistant.CrashLog.mark("onCreate : setContent posé")

        // Réglages persistés : relance du wake word / de l'assistant d'arrière-plan.
        // APRÈS setContent, volontairement : l'écran s'affiche d'abord, ces
        // services (micro, reconnaissance vocale) s'initialisent ensuite. Les
        // démarrer avant faisait patienter l'utilisateur sur un écran vide.
        if (viewModel.ui.value.settings.wakeWord && !com.nexus.assistant.voice.WakeWordService.running) {
            com.nexus.assistant.voice.WakeWordService.start(this)
        }
        if (viewModel.ui.value.settings.assistantActive && !NexusAssistantService.running) {
            NexusAssistantService.start(this)
        }

        // Commande différée : l'alarme a rouvert l'application avec la phrase.
        // Elle repasse par le chemin normal, donc avec les mêmes garanties.
        intent?.getStringExtra(EXTRA_DEFERRED_COMMAND)?.let { command ->
            viewModel.send(command)
            intent.removeExtra(EXTRA_DEFERRED_COMMAND)
        }

        // Démarrage réussi : le journal part en arrière-plan, sans retarder
        // l'affichage. En cas de plantage, il serait écrit autrement ([CrashLog.write]).
        com.nexus.assistant.CrashLog.flush(this)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_DEFERRED_COMMAND)?.let { command ->
            viewModel.send(command)
            intent.removeExtra(EXTRA_DEFERRED_COMMAND)
        }
    }
}
