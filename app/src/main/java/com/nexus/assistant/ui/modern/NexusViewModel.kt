package com.nexus.assistant.ui.modern

import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexus.assistant.ai.AIError
import com.nexus.assistant.ai.AIOrchestrator
import com.nexus.assistant.ai.AIRequest
import com.nexus.assistant.ai.AiResult
import com.nexus.assistant.ai.AiEngineRegistry
import com.nexus.assistant.ai.ProbeState
import com.nexus.assistant.ai.prompts.NexusPrompts
import com.nexus.assistant.android.AndroidActionExecutor
import com.nexus.assistant.android.ConnectionStatus
import com.nexus.assistant.android.NexusQuickAndroid
import com.nexus.assistant.android.NetworkStatusSource
import com.nexus.assistant.core.ToolResult
import com.nexus.assistant.core.agent.ActionCategory
import com.nexus.assistant.core.agent.ActionDirectives
import com.nexus.assistant.core.agent.AgentPlanParser
import com.nexus.assistant.core.agent.AgentRunner
import com.nexus.assistant.core.agent.AiDirective
import com.nexus.assistant.core.agent.ConfirmationGate
import com.nexus.assistant.core.agent.Specialist
import com.nexus.assistant.core.agent.SpecialistPipeline
import com.nexus.assistant.core.agent.SpecialistRegistry
import com.nexus.assistant.core.agent.SpecialistRouter
import com.nexus.assistant.core.agent.SpecialistRunner
import com.nexus.assistant.core.tools.ActionParsers
import com.nexus.assistant.core.tools.AiTaskKind
import com.nexus.assistant.core.tools.HistoryReport
import com.nexus.assistant.core.tools.PermissionMessages
import com.nexus.assistant.core.tools.QuickCommand
import com.nexus.assistant.core.tools.ScamDetector
import com.nexus.assistant.core.local.ChatLine
import com.nexus.assistant.core.local.ClientAction
import com.nexus.assistant.core.local.CoreState
import com.nexus.assistant.core.local.HousekeepingNotice
import com.nexus.assistant.core.local.Locale
import com.nexus.assistant.core.local.LocalIntent
import com.nexus.assistant.core.local.LocalIntentEngine
import com.nexus.assistant.core.local.MediaCommand
import com.nexus.assistant.core.local.NexusSettings
import com.nexus.assistant.core.local.NexusStore
import com.nexus.assistant.core.local.Personality
import com.nexus.assistant.core.local.VoiceMode
import com.nexus.assistant.core.local.VoiceSessionMode
import com.nexus.assistant.core.local.WeatherClient
import com.nexus.assistant.core.local.chipLabel
import com.nexus.assistant.core.vision.CaptureKind
import com.nexus.assistant.core.vision.CodeScanner
import com.nexus.assistant.core.vision.ScreenGateway
import com.nexus.assistant.core.web.WebText
import com.nexus.assistant.ui.orb.OrbPalettes
import com.nexus.assistant.ui.orb.OrbStyles
import com.nexus.assistant.ui.vocal.AiHealth
import com.nexus.assistant.ui.vocal.AiIssue
import com.nexus.assistant.ui.vocal.aiIssueOf
import com.nexus.assistant.voice.SpeechEngine
import com.nexus.assistant.voice.TTSManager
import com.nexus.assistant.voice.VoiceChatBridge
import com.nexus.assistant.voice.VoiceSession
import com.nexus.assistant.voice.VoiceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Panel { NONE, SETTINGS, MEMORY, COMMANDS }

class NexusViewModel(
    /**
     * Chaîne IA courante : reconstruite dès que le moteur principal, une clé
     * ou un modèle change (voir [rebuildAi]).
     */
    private var ai: AIOrchestrator,
    private val store: NexusStore,
    /** Catalogue des moteurs IA (clés, modèles, chaîne) — null en tests. */
    private val engines: AiEngineRegistry? = null,
    private val executor: AndroidActionExecutor? = null,
    private val screen: ScreenGateway? = null,
    /**
     * Lecture des messages (SMS natif, Gmail OAuth, WhatsApp accessibilité).
     * Null en tests : l'action est dite indisponible, jamais simulée.
     */
    private val messageReader: com.nexus.assistant.core.messages.MessageReader? = null,
    /** Envoi des réponses proposées, APRÈS validation explicite. */
    private val replySender: com.nexus.assistant.core.messages.ReplySender? = null,
    /**
     * Compte Gmail (OAuth) : identifiant client + jeton de rafraîchissement,
     * stockés chiffrés. C'est ce qui permet à Nexus de lire les e-mails en
     * arrière-plan par l'API officielle, sans ouvrir l'application Gmail.
     */
    private val gmailAccount: com.nexus.assistant.android.AndroidMessages.GoogleAccountStore? = null,
    tts: TTSManager? = null,
    speechEngine: SpeechEngine? = null,
    /** Source d'état réseau (écran vocal). Null → considéré en ligne (tests). */
    private val networkSource: NetworkStatusSource? = null,
    /** Surveillance du micro pendant la synthèse (interruption vocale). */
    bargeIn: com.nexus.assistant.voice.BargeInMonitor = com.nexus.assistant.voice.NoBargeInMonitor,
    /** Une clé du fournisseur IA est-elle configurée ? (pastille verte). */
    private val aiConfigured: () -> Boolean = { false },
    /**
     * Partie 6 : exécution Android des nouvelles commandes (radio, silence,
     * caméra, notifications, fichiers, verrouillage, SMS différé, devises).
     * Null en tests : chaque commande qui en dépend est dite indisponible.
     */
    private val quick: NexusQuickAndroid? = null,
    /**
     * Partie 7 : enrôlement de la voix. Null en tests JVM : les réglages
     * restent modifiables, les fonctions dépendantes sont dites indisponibles.
     */
    private val voiceSampler: com.nexus.assistant.voice.VoiceSampler? = null,
) : ViewModel(), VoiceChatBridge {

    // --- Agents spécialisés -----------------------------------------------------

    /** Registre des rôles (mission, compétences, droits d'outils). */
    private val specialists = SpecialistRegistry()

    /**
     * Exécution d'un tour spécialiste. La lambda lit [ai] à chaque appel : la
     * chaîne IA est reconstruite quand le moteur principal, une clé ou un
     * modèle change, le runner ne garde donc aucune référence périmée.
     */
    private val specialistRunner = SpecialistRunner(orchestrator = { ai }, registry = specialists)

    /** Coordination plan → réponse → vérification (missions explicites). */
    private val specialistPipeline = SpecialistPipeline(runner = specialistRunner)


    data class UiState(
        val settings: NexusSettings = NexusSettings(),
        val core: CoreState = CoreState.IDLE,
        val panel: Panel = Panel.NONE,
        val messages: List<ChatLine> = emptyList(),
        val memories: List<String> = emptyList(),
        val notes: List<com.nexus.assistant.core.local.NoteItem> = emptyList(),
        val reminders: List<com.nexus.assistant.core.local.ReminderItem> = emptyList(),
        val busy: Boolean = false,
        val error: String? = null,
        val now: Long = System.currentTimeMillis(),
        val pendingConfirmation: String? = null,
        /**
         * Les notifications sont refusées : la demande de confirmation
         * n'arrive donc que dans l'application. Affiché pour le dire
         * franchement et proposer de les autoriser.
         */
        val notificationsBlocked: Boolean = false,
        /**
         * Autorisation Android manquante signalée par un outil (par exemple
         * READ_CONTACTS pour « appelle Maman »). La bannière propose de la
         * demander pour de vrai, au lieu de renvoyer l'utilisateur aux réglages.
         */
        val pendingPermission: String? = null,
        /** Sélecteur « STYLE DE L'ORBE » superposé (appui long + réglages). */
        val orbPicker: Boolean = false,
        /** Messages écrits mais pas encore traités (Nexus occupé ou IA en panne). */
        val pending: Int = 0,
        /**
         * Photo demandée par une commande (« scanne ce document ») : l'écran
         * ouvre la caméra dès qu'il voit cette valeur, puis la demande est
         * remise à null.
         */
        val captureRequest: CaptureKind? = null,
    ) {
        val lastMessage: ChatLine? get() = messages.lastOrNull()
    }

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val _timers = MutableStateFlow<List<com.nexus.assistant.core.local.TimerItem>>(emptyList())
    val timers: StateFlow<List<com.nexus.assistant.core.local.TimerItem>> = _timers.asStateFlow()

    /**
     * Mode appel continu : branché par l'application sur [VoiceCallService],
     * pour que le micro soit déclaré ouvert (premier plan « microphone ») tant
     * que la conversation dure — et seulement là.
     */
    var onCallService: ((Boolean) -> Unit)? = null

    val voice: VoiceSession? = speechEngine?.let { engine ->
        tts?.let { manager ->
            VoiceSession(
                speechEngine = engine,
                tts = VoiceGateTts(manager) { shouldSpeakVoiceTurn() },
                bridge = this,
                bargeIn = bargeIn,
                onCallActive = { active -> onCallService?.invoke(active) },
                // Une erreur interne de la voix ne doit jamais fermer
                // l'application : elle est journalisée et annoncée.
                onInternalError = { error -> recoverFromInternalError(error) },
                // Partie 7 : filtrage par la voix (reglable, désactivé par défaut).
                voiceGateEnabled = { store.snapshot.settings.voiceGate },
                voiceProfile = { store.snapshot.voiceProfile },
            )
        }
    }

    val voiceState: StateFlow<VoiceState> = voice?.state ?: MutableStateFlow(VoiceState.IDLE)
    val voicePartial: StateFlow<String> = voice?.partial ?: MutableStateFlow("")
    val voiceError: StateFlow<String?> = voice?.error ?: MutableStateFlow(null)

    /** Niveau micro 0..1 (RMS STT) : fait respirer l'orbe de l'écran vocal. */
    val voiceLevel: StateFlow<Float> = voice?.level ?: MutableStateFlow(0f)

    /** Une empreinte vocale est-elle enregistrée ? (réglages) */
    fun isVoiceEnrolled(): Boolean = store.snapshot.voiceProfile != null

    /** L'enrôlement vocal est-il possible sur cet appareil ? */
    fun canEnrollVoice(): Boolean = voiceSampler?.isAvailable == true

    /** État réseau réel, branché sur la pastille de connexion de l'écran vocal. */
    val connection: StateFlow<ConnectionStatus> =
        networkSource?.status ?: MutableStateFlow(ConnectionStatus.ONLINE)

    /**
     * Santé réelle des appels IA, telle que constatée : la pastille de l'écran
     * vocal ne prétend plus « Connecté » quand l'IA n'a pas répondu.
     */
    private val _aiHealth = MutableStateFlow(AiHealth.UNKNOWN)
    val aiHealth: StateFlow<AiHealth> = _aiHealth.asStateFlow()

    /**
     * Cause précise du dernier échec IA (clé absente/invalide, quota, modèle
     * retiré, service en erreur, délai). Elle permet à la pastille de dire
     * POURQUOI l'IA ne répond pas au lieu d'annoncer un « hors ligne » faux
     * alors que la connexion Internet fonctionne.
     */
    /**
     * Moteur IA qui a RÉELLEMENT servi la dernière réponse (« Google Gemini »,
     * « Groq (Llama) (repli) »…). Affiché discrètement : l'utilisateur voit
     * lequel de ses fournisseurs travaille, et quand la cascade a basculé.
     */
    private val _aiEngineUsed = MutableStateFlow<String?>(null)
    val aiEngineUsed: StateFlow<String?> = _aiEngineUsed.asStateFlow()

    /**
     * Dernière intention réellement reconnue depuis le démarrage (« Agenda »,
     * « OpenApp », « IA (cloud) »…). Sert à l'écran de diagnostic : on voit
     * pourquoi Nexus a répondu, au lieu de deviner.
     */
    private val _lastIntent = MutableStateFlow<String?>(null)
    val lastIntent: StateFlow<String?> = _lastIntent.asStateFlow()

    private val _aiIssue = MutableStateFlow(AiIssue.NONE)
    val aiIssue: StateFlow<AiIssue> = _aiIssue.asStateFlow()

    /**
     * Résultat du dernier test de clé/modèle lancé depuis les réglages, par
     * moteur. Un test est un VRAI appel au fournisseur : il dit si la clé est
     * valide, quel modèle a réellement répondu, ou pourquoi ça échoue.
     */
    private val _aiTests = MutableStateFlow<Map<String, ProbeState>>(emptyMap())
    val aiTests: StateFlow<Map<String, ProbeState>> = _aiTests.asStateFlow()

    /** Incrémenté à chaque écriture de clé réussie : força la relecture. */
    private val _keyRevision = MutableStateFlow(0)
    val keyRevision: StateFlow<Int> = _keyRevision.asStateFlow()

    var onFeedback: ((String) -> Unit)? = null
    var onTimerExpired: ((String) -> Unit)? = null
    var onAgentProgress: ((String) -> Unit)? = null
    /**
     * Demande de confirmation à faire arriver à l'utilisateur : une seule
     * notification (mise à jour, jamais empilée), même hors de l'application.
     */
    var onConfirmationRequested: ((String) -> Unit)? = null
    /** La demande n'est plus d'actualité : la notification est retirée. */
    var onConfirmationDismissed: (() -> Unit)? = null

    /**
     * Les notifications sont-elles autorisées sur l'appareil ? Une demande de
     * confirmation ne peut pas promettre d'arriver « par notification » si
     * l'utilisateur les a refusées : Nexus le dit et propose de les activer.
     */
    var notificationsBlocked: () -> Boolean = { false }

    /** L'utilisateur demande à autoriser les notifications (bannière de confirmation). */
    var onRequestNotificationPermission: (() -> Unit)? = null

    /** Déclenche le dialogue système pour une autorisation manquante. */
    var onRequestPermission: ((String) -> Unit)? = null
    var onAssistantService: ((Boolean) -> Unit)? = null
    var onWakeWordService: ((Boolean) -> Unit)? = null
    var onShareChat: (() -> Unit)? = null

    /**
     * Erreur interne inattendue (au lieu de laisser mourir le processus) :
     * l'application branche ici l'écriture du journal de plantage, pour que
     * la cause exacte soit lisible dans `Download/nexus-crash.txt`.
     */
    var onInternalError: ((Throwable) -> Unit)? = null

    private val confirmGate = ConfirmationGate()

    init {
        hydrate()
        startTicker()
    }

    private fun hydrate() {
        val snap = store.snapshot
        _ui.update { it.copy(
            settings = snap.settings,
            messages = snap.messages,
            memories = snap.memories.map { m -> m.fact },
            notes = snap.notes,
            reminders = snap.reminders,
        ) }
    }

    private fun startTicker() {
        viewModelScope.launch {
            var routineCheck = 0
            while (true) {
                delay(250)
                if (_timers.value.isNotEmpty()) {
                    _ui.update { it.copy(now = System.currentTimeMillis()) }
                }
                expireTimers()
                // Routines récurrentes : re-programmation après déclenchement
                // (quotidien/hebdo), vérifiée toutes les ~30 secondes.
                if (++routineCheck >= 120) {
                    routineCheck = 0
                    rescheduleRoutines()
                }
            }
        }
    }

    /** Reprogramme les routines dont l'heure est passée : next occurrence. */
    private fun rescheduleRoutines() {
        val now = System.currentTimeMillis()
        val due = store.snapshot.reminders.filter { it.routine != null && it.whenMillis <= now }
        if (due.isEmpty()) return
        val day = 24 * 3600 * 1000L
        due.forEach { r ->
            val step = when (r.routine) {
                "daily" -> day
                "weekly" -> 7 * day
                else -> day
            }
            var next = r.whenMillis + step
            while (next <= now) next += step
            executor?.scheduleReminder(next, "Nexus", "Routine : ${r.text}")
            store.updateReminder(r.copy(whenMillis = next, notified = false))
        }
        _ui.update { it.copy(reminders = store.snapshot.reminders) }
    }

    override fun onCleared() {
        voice?.release()
        super.onCleared()
    }

    fun setPanel(p: Panel) = _ui.update { it.copy(panel = p) }

    /** Ouvre/ferme le sélecteur de style d'orbe (sauvegarde via setOrbStyle). */
    fun setOrbPicker(open: Boolean) = _ui.update { it.copy(orbPicker = open) }
    fun completeOnboarding(name: String) {
        val u = store.snapshot.settings.copy(userName = name.trim(), onboarded = true)
        store.updateSettings(u)
        _ui.update { it.copy(settings = u) }
    }
    fun patchSettings(f: (NexusSettings) -> NexusSettings) {
        val u = f(store.snapshot.settings)
        store.updateSettings(u)
        _ui.update { it.copy(settings = u) }
        applyVoiceProfile(u)
    }

    // --- Voix de synthèse ------------------------------------------------------

    /** Voix installées sur l'appareil (français d'abord). */
    fun availableVoices(): List<com.nexus.assistant.voice.TtsVoice> =
        runCatching { directTts?.availableVoices().orEmpty() }.getOrDefault(emptyList())

    /** Voix réellement appliquée par le moteur (vide = défaut du système). */
    fun currentVoiceId(): String = store.snapshot.settings.ttsVoice

    /**
     * Applique la voix choisie et le débit au moteur TTS. Appelé à chaque
     * changement de réglage : le choix prend effet immédiatement.
     */
    private fun applyVoiceProfile(settings: NexusSettings) {
        val engine = directTts ?: return
        runCatching {
            engine.setSpeechRate(settings.ttsRate)
            engine.setSpeechPitch(1f)
            if (settings.ttsVoice.isNotBlank()) engine.selectVoice(settings.ttsVoice)
        }
    }

    /** Choisit une voix de synthèse (identifiant du catalogue). */
    fun setVoice(voiceId: String) = patchSettings { it.copy(ttsVoice = voiceId) }

    /** Débit de lecture (0.5 lent → 1.6 rapide). */
    fun setVoiceRate(rate: Float) = patchSettings { it.copy(ttsRate = rate.coerceIn(0.6f, 1.4f)) }

    /**
     * Fait écouter un court aperçu avec la voix et le débit courants : c'est le
     * seul moyen honnête de choisir une voix sans quitter les réglages.
     */
    fun previewVoice(sample: String? = null) {
        val fr = store.snapshot.settings.locale == Locale.FR
        val text = sample ?: if (fr) {
            "Salut, c'est Nexus. Voilà comment je parle quand je te réponds."
        } else {
            "Hi, this is Nexus. This is how I sound when I answer you."
        }
        runCatching {
            voice?.stopSpeaking()
            directTts?.speak(text)
        }
    }
    fun setLocale(l: Locale) = patchSettings { it.copy(locale = l) }
    fun setPersonality(p: Personality) = patchSettings { it.copy(personality = p) }
    fun setVoiceMode(v: VoiceMode) = patchSettings { it.copy(voiceMode = v) }
    fun setUserName(name: String) = patchSettings { it.copy(userName = name) }
    fun setAssistantActive(on: Boolean) {
        patchSettings { it.copy(assistantActive = on) }
        onAssistantService?.invoke(on)
    }

    /** Activation vocale (wake word) : démarre/arrête le service d'écoute. */
    fun setWakeWord(on: Boolean) {
        patchSettings { it.copy(wakeWord = on) }
        onWakeWordService?.invoke(on)
    }

    /**
     * Mode d'écoute vocale : silence intelligent (une question, une réponse) ou
     * appel continu (le micro reste ouvert). Le réglage est mémorisé, et si la
     * voix est disponible on démarre immédiatement l'écoute dans ce mode.
     */
    fun setVoiceSession(mode: VoiceSessionMode) {
        patchSettings { it.copy(voiceSession = mode) }
        when (mode) {
            VoiceSessionMode.CONTINUOUS_CALL -> runCatching { voice?.startConversation() }
            VoiceSessionMode.SMART_SILENCE -> runCatching { voice?.stopConversation() }
        }
    }

    /** Bascule entre les deux modes vocaux depuis l'écran vocal. */
    fun toggleVoiceSession(): VoiceSessionMode {
        val next = if (store.snapshot.settings.voiceSession == VoiceSessionMode.CONTINUOUS_CALL) {
            VoiceSessionMode.SMART_SILENCE
        } else {
            VoiceSessionMode.CONTINUOUS_CALL
        }
        setVoiceSession(next)
        return next
    }

    /** Basculement intelligent en ligne/hors ligne. */
    fun setSmartOffline(on: Boolean) = patchSettings { it.copy(smartOffline = on) }

    /**
     * Agents spécialisés : code, débogage, revue, tests, plan et recherche
     * passent par un rôle dédié. Désactivé, le prompt de tâche précédent est
     * repris tel quel (aucune régression).
     */
    fun setSpecialistsEnabled(on: Boolean) = patchSettings { it.copy(specialistsEnabled = on) }

    /**
     * Missions multi-agents (« mission : … ») : plan, réponse, vérification.
     * Trois appels IA, donc désactivé par défaut.
     */
    fun setSpecialistPipeline(on: Boolean) = patchSettings { it.copy(specialistPipeline = on) }

    // --- Partie 7 : fonctions Jarvis -----------------------------------------

    /** Filtrage par la voix de l'utilisateur (nécessite un enrôlement). */
    fun setVoiceGate(on: Boolean) = patchSettings { it.copy(voiceGate = on) }

    /** Contour d'urgence : « au secours » déclenche appel ou SMS sans confirmation. */
    fun setEmergencyKeyword(keyword: String) = patchSettings { it.copy(emergencyKeyword = keyword.trim()) }
    fun setEmergencyContact(contact: String) = patchSettings { it.copy(emergencyContact = contact.trim()) }
    fun setEmergencyAction(action: String) = patchSettings { it.copy(emergencyAction = action) }

    /** Ton des réponses : automatique, formel (travail) ou décontracté. */
    fun setTone(tone: com.nexus.assistant.core.local.ResponseTone) = patchSettings { it.copy(tone = tone) }

    /** Surveillance batterie au seuil donné (null = désactivée). */
    fun setBatteryGuard(threshold: Int?) = patchSettings {
        it.copy(batteryGuard = threshold?.coerceIn(1, 100))
    }

    /**
     * Enrôle la voix de l'utilisateur : trois courtes prises de parole, puis
     * une empreinte moyenne. Le micro est pris uniquement pendant cette
     * capture ; l'échec est dit tel quel, jamais contourné par un profil vide.
     */
    fun enrollVoice() {
        val fr = store.snapshot.settings.locale == Locale.FR
        val sampler = voiceSampler
        if (sampler == null || !sampler.isAvailable) {
            feedback(if (fr) "Micro indisponible pour l'enrôlement" else "Microphone unavailable for enrolment")
            return
        }
        launchSafely {
            val samples = withContext(Dispatchers.IO) {
                buildList {
                    repeat(ENROLL_SAMPLES) { add(sampler.capture(ENROLL_SECONDS)) }
                }.filterNotNull()
            }
            val profile = com.nexus.assistant.voice.VoiceGate.enroll(samples, ENROLL_SAMPLE_RATE)
            if (profile == null) {
                addAssistant(
                    if (fr) "Je n'ai pas pu enregistrer ta voix : parle clairement, sans bruit autour, puis réessaie."
                    else "I couldn't record your voice: speak clearly, away from noise, then try again.",
                    fromVoice = false,
                )
            } else {
                store.saveVoiceProfile(profile)
                _ui.update { it.copy(settings = store.snapshot.settings) }
                addAssistant(
                    if (fr) {
                        "Ta voix est enregistrée (${profile.samples} prises). Active le filtre vocal dans Réglages pour " +
                            "que les autres voix ne m'interrompent plus."
                    } else {
                        "Your voice is enrolled (${profile.samples} samples). Turn on the voice filter in Settings so " +
                            "other voices no longer interrupt me."
                    },
                    fromVoice = false,
                )
            }
        }
    }

    /** Efface l'empreinte vocale (et désactive le filtre qui en dépend). */
    fun clearVoiceProfile() {
        store.saveVoiceProfile(null)
        patchSettings { it.copy(voiceGate = false) }
        feedback(if (store.snapshot.settings.locale == Locale.FR) "Profil vocal effacé" else "Voice profile cleared")
    }

    /**
     * Rafraîchit l'état réseau à la demande (icône de l'écran vocal) et
     * réessaie les messages gardés : l'icône devient un vrai bouton « Réessayer ».
     */
    fun refreshConnection() {
        networkSource?.refresh()
        drainOutbox(minIntervalMillis = 0L)
    }

    /** Une clé de moteur IA est-elle configurée ? (pastille verte). */
    fun isAiConfigured(): Boolean = engines?.hasAnyConfigured() ?: aiConfigured()

    // --- Moteurs IA (Phase 10) ----------------------------------------------

    /** Catalogue et état réel des moteurs (clé présente ou non). */
    fun aiEngines(): List<AiEngineRegistry.Status> =
        engines?.status(store.snapshot.settings.aiModels).orEmpty()

    /** Choisit le moteur principal : la chaîne est reconstruite aussitôt. */
    fun setAiEngine(engineId: String) {
        patchSettings { it.copy(aiProviderId = engineId) }
        rebuildAi()
    }

    /**
     * Enregistre la clé d'un moteur (chiffrée). False si le stockage refuse.
     *
     * [keyRevision] change à chaque écriture réussie : l'écran des réglages
     * relit alors l'état réel des moteurs. Sans ce signal, la fiche continuait
     * d'afficher « Aucune clé » après un enregistrement réussi — la clé
     * semblait ne pas être enregistrée alors qu'elle l'était.
     */
    fun saveAiKey(engineId: String, apiKey: String): Boolean {
        val saved = engines?.saveKey(engineId, apiKey) ?: false
        if (saved) {
            // Nouvelle clé : les rappels redeviennent utiles si elle échoue.
            keyHintShown = false
            connectionNoticeShown = false
            rebuildAi()
            _keyRevision.update { it + 1 }
            feedback(if (store.snapshot.settings.locale == Locale.FR) "Clé enregistrée" else "Key saved")
        }
        return saved
    }

    fun clearAiKey(engineId: String) {
        engines?.clearKey(engineId)
        rebuildAi()
        _keyRevision.update { it + 1 }
    }

    // --- Compte Gmail (Partie 4) -------------------------------------------

    /** Un accès Gmail est-il configuré ? (section « Compte Gmail » des réglages). */
    fun isGmailConfigured(): Boolean = gmailAccount?.configured == true

    /**
     * Enregistre l'accès Gmail (identifiant client OAuth + jeton de
     * rafraîchissement fournis par l'utilisateur). Les deux valeurs sont
     * chiffrées avant stockage, comme les clés IA.
     */
    fun saveGmailAccount(clientId: String, refreshToken: String): Boolean {
        val account = gmailAccount ?: return false
        if (clientId.isBlank() || refreshToken.isBlank()) return false
        return try {
            account.saveClientId(clientId.trim())
            account.saveRefreshToken(refreshToken.trim())
            feedback(if (store.snapshot.settings.locale == Locale.FR) "Compte Gmail enregistré" else "Gmail account saved")
            true
        } catch (_: Exception) {
            false
        }
    }

    fun clearGmailAccount() {
        gmailAccount?.clear()
        feedback(if (store.snapshot.settings.locale == Locale.FR) "Compte Gmail oublié" else "Gmail account removed")
    }

    /** Modèle personnalisé d'un moteur (vide = modèle par défaut du catalogue). */
    fun setAiModel(engineId: String, model: String) {
        patchSettings { it.copy(aiModels = it.aiModels + (engineId to model.trim())) }
        rebuildAi()
    }

    /**
     * Reconstruit la chaîne après un changement de moteur, de clé ou de modèle.
     * La santé IA repasse à « inconnue » : elle sera re-mesurée au prochain tour.
     */
    private fun rebuildAi() {
        val registry = engines ?: return
        val s = store.snapshot.settings
        ai = registry.orchestrator(primaryId = s.aiProviderId, overrides = s.aiModels)
        _aiHealth.value = AiHealth.UNKNOWN
        _aiIssue.value = AiIssue.NONE
    }

    /**
     * Libellé affichable du moteur qui a RÉELLEMENT répondu. La mention
     * « repli » n'apparaît que si le moteur choisi a échoué et qu'un autre a
     * pris la main : l'utilisateur voit d'où vient la réponse, sans bruit.
     */
    private fun engineLabel(providerId: String, usedFallback: Boolean): String {
        val label = engines?.engines?.firstOrNull { it.id == providerId }?.label ?: providerId
        return if (usedFallback) "$label (repli)" else label
    }

    /**
     * Enregistre l'issue RÉELLE d'un appel IA : cause précise + santé
     * constatée. Point unique de vérité, pour que l'écran vocal et les
     * réglages ne racontent jamais deux versions différentes du même échec.
     */
    private fun recordAiOutcome(result: AiResult) {
        when (result) {
            is AiResult.Success -> {
                _aiHealth.value = if (result.reply.usedFallback) AiHealth.DEGRADED else AiHealth.OK
                _aiIssue.value = AiIssue.NONE
                // Indicateur discret : OÙ la réponse a réellement été obtenue.
                _aiEngineUsed.value = engineLabel(result.reply.provider, result.reply.usedFallback)
            }
            is AiResult.Failure -> {
                _aiIssue.value = aiIssueOf(result.error)
                // Clé absente ou refusée : rien ne se répare en réessayant,
                // c'est à l'utilisateur d'agir — santé « inconnue » (orange),
                // pas « panne » (rouge).
                _aiHealth.value = if (
                    result.error == AIError.MISSING_KEY || result.error == AIError.AUTH
                ) {
                    AiHealth.UNKNOWN
                } else {
                    AiHealth.FAILING
                }
            }
        }
    }

    // --- Test réel d'une clé / d'un modèle -----------------------------------

    /**
     * Teste un moteur pour de vrai (un appel réseau minimal) et publie son
     * résultat dans [aiTests]. L'utilisateur voit donc l'état réel de sa clé
     * et le modèle qui a effectivement répondu, au lieu de le supposer.
     */
    fun testAiEngine(engineId: String) {
        val registry = engines ?: return
        _aiTests.update { it + (engineId to ProbeState.Running) }
        viewModelScope.launch {
            val state: ProbeState.Done = try {
                val probe = registry.probe(engineId, store.snapshot.settings.aiModels)
                ProbeState.Done(ok = probe.ok, model = probe.model, error = probe.error)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ProbeState.Done(ok = false, model = null, error = AIError.UNKNOWN)
            }
            _aiTests.update { it + (engineId to state) }
            // Un test réussi remet la pastille au vert ; un test raté n'est pas
            // oublié, il devient la cause affichée sur l'écran vocal.
            if (state.ok) {
                if (_aiHealth.value != AiHealth.DEGRADED) _aiHealth.value = AiHealth.OK
                _aiIssue.value = AiIssue.NONE
            } else {
                _aiIssue.value = aiIssueOf(state.error)
            }
        }
    }

    /**
     * Arrête tout ce qui est en cours : écoute du micro, synthèse vocale et
     * indicateur d'occupation. Branché sur le bouton STOP de l'écran vocal.
     */
    /**
     * Démarre l'entrée vocale dans le mode choisi : appel continu (le micro
     * reste ouvert) ou silence intelligent (une question, une réponse).
     */
    fun startVoiceInput(): Boolean =
        try {
            if (store.snapshot.settings.voiceSession == VoiceSessionMode.CONTINUOUS_CALL) {
                voice?.startConversation() ?: false
            } else {
                voice?.startListening() ?: false
            }
        } catch (_: Exception) {
            false
        }

    fun stopAll() {
        runCatching { voice?.stopConversation() }
        runCatching { voice?.cancel() }
        runCatching { directTts?.stop() }
        // STOP = arrêt franc : les messages en file ne partent pas tout seuls.
        queuedTurns.clear()
        outbox.clear()
        outboxRetryJob?.cancel()
        outboxRetryJob = null
        lastOutboxAttempt = 0L
        _ui.update { it.copy(busy = false, core = CoreState.IDLE, pending = 0) }
    }

    /** Personnalisation de l'orbe : style (registre ui/orb) + teinte + mode dynamique. */
    fun setOrbStyle(style: Int) =
        patchSettings { it.copy(orbStyle = style.coerceIn(0, OrbStyles.lastIndex)) }
    fun setOrbTheme(theme: Int) = patchSettings { it.copy(orbTheme = theme.coerceIn(0, OrbPalettes.lastIndex)) }
    fun setOrbDynamic(enabled: Boolean) = patchSettings { it.copy(orbDynamic = enabled) }

    /** Logo « N » au centre de l'orbe (petit et translucide). */
    fun setOrbLogo(enabled: Boolean) = patchSettings { it.copy(orbLogo = enabled) }
    fun clearChat() {
        store.clearMessages()
        _ui.update { it.copy(messages = emptyList()) }
    }
    fun clearMemories() {
        store.clearMemories()
        _ui.update { it.copy(memories = emptyList()) }
    }
    fun deleteMemory(id: String) {
        store.deleteMemory(id)
        _ui.update { it.copy(memories = store.snapshot.memories.map { m -> m.fact }) }
    }
    fun deleteNote(id: String) {
        store.deleteNote(id)
        _ui.update { it.copy(notes = store.snapshot.notes) }
    }
    fun deleteReminder(id: String) {
        store.deleteReminder(id)
        _ui.update { it.copy(reminders = store.snapshot.reminders) }
    }

    /** Un tour utilisateur mis de côté : rien n'est perdu pendant qu'on travaille. */
    private data class PendingTurn(
        val text: String,
        val fromVoice: Boolean,
        val imageBase64: String?,
        /** Nombre d'échecs réseau déjà subis (au-delà de [MAX_OUTBOX_ATTEMPTS] on abandonne). */
        val attempts: Int = 0,
    )

    /** File locale des messages écrits pendant que Nexus est occupé. */
    private val queuedTurns = ArrayDeque<PendingTurn>()
    private var drainingQueue = false

    /**
     * Boîte d'envoi : messages dont l'envoi IA a échoué pour une raison
     * passagère (réseau, quota, erreur HTTP). Ils ne sont ni perdus ni
     * réessayés en boucle : ils repartent au retour du réseau.
     */
    private val outbox = ArrayDeque<PendingTurn>()
    private var lastOutboxAttempt = 0L
    /** Réessai automatique programmé de la boîte d'envoi (une seule tâche). */
    private var outboxRetryJob: Job? = null

    /**
     * Les rappels de configuration ne sont dits qu'UNE fois par session (et
     * de nouveau après l'ajout d'une clé). Sans cela, chaque message répétait
     * « ajoute ta clé » ou « connexion interrompue » — y compris après un
     * simple bonjour mal reconnu.
     */
    private var keyHintShown = false
    private var connectionNoticeShown = false

    private val queuedCountValue: Int get() = queuedTurns.size + outbox.size

    /** Nombre de messages en attente (affiché dans le Chat). */
    val queuedCount: Int get() = queuedCountValue

    private fun refreshPending() = _ui.update { it.copy(pending = queuedCountValue) }

    fun send(raw: String, fromVoice: Boolean = false, imageBase64: String? = null) {
        val text = raw.trim()
        if (text.isEmpty() && imageBase64 == null) return
        val locale = store.snapshot.settings.locale
        val display = text.ifEmpty { if (locale == Locale.FR) "Que vois-tu ?" else "What do you see?" }
        val userLine = ChatLine(
            id = NexusStore.uuid(),
            fromUser = true,
            text = display,
            imageDataBase64 = imageBase64,
        )
        store.addMessage(userLine)
        _ui.update { it.copy(messages = store.snapshot.messages, error = null) }

        // Le traitement est encadré : cette méthode est appelée DEPUIS le
        // rappel du moteur de reconnaissance vocale (thread principal). Une
        // exception interne y tuait auparavant tout le processus —
        // l'application se fermait à l'instant où l'on parlait. Elle est
        // maintenant journalisée et annoncée, et Nexus reste utilisable.
        try {
            // Urgence (Partie 7) : le mot-clé déclenche l'appel ou le SMS
            // IMMÉDIATEMENT — c'est la seule action qui passe avant tout,
            // y compris avant une confirmation en attente. Configuration
            // incomplète (mot-clé ou contact absent) = rien n'est armé.
            com.nexus.assistant.core.local.EmergencyCommand
                .detect(text, store.snapshot.settings)
                ?.let { trigger ->
                    runEmergency(trigger, fromVoice)
                    return
                }

            // Une confirmation est en attente : une réponse courte règle la
            // demande au lieu de démarrer un second tour (qui produirait une
            // deuxième demande que personne ne recevrait).
            val waitingFor = _ui.value.pendingConfirmation
            if (waitingFor != null) {
                answerPendingConfirmation(text, waitingFor, fromVoice)
                return
            }

            val turn = PendingTurn(display, fromVoice, imageBase64)
            // Occupé : le message est affiché tout de suite et traité juste après.
            if (_ui.value.busy) {
                queuedTurns.addLast(turn)
                refreshPending()
                return
            }
            processTurn(turn)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            recoverFromInternalError(t)
        }
    }

    /**
     * Exécution d'urgence : appel ou SMS au contact configuré, sans aucune
     * confirmation. Le résultat réel est annoncé tel quel (un appel refusé par
     * Android reste un appel refusé) et l'action est journalisée dans
     * l'historique des commandes.
     */
    private fun runEmergency(
        trigger: com.nexus.assistant.core.local.EmergencyCommand.Trigger,
        fromVoice: Boolean,
    ) {
        val fr = store.snapshot.settings.locale == Locale.FR
        setCore(CoreState.EXECUTING)
        val result = try {
            when (trigger.action) {
                com.nexus.assistant.core.local.EmergencyCommand.Action.CALL ->
                    executor?.call(trigger.contact) ?: toolUnavailable()
                com.nexus.assistant.core.local.EmergencyCommand.Action.SMS ->
                    executor?.sms(trigger.contact, trigger.message) ?: toolUnavailable()
            }
        } catch (_: Exception) {
            toolUnavailable()
        }
        addAssistant(
            if (fr) "URGENCE — ${toolMessage(result)}" else "EMERGENCY — ${toolMessage(result)}",
            fromVoice,
        )
        store.addHistory(
            if (fr) "urgence : ${trigger.contact}" else "emergency: ${trigger.contact}",
            "urgence",
        )
        setCore(CoreState.IDLE)
    }

    /**
     * Erreur interne : on ne ferme pas l'application et on n'invente rien.
     * L'état revient au repos (la file peut repartir), la cause part au
     * journal, et l'utilisateur lit une phrase honnête.
     */
    private fun recoverFromInternalError(error: Throwable) {
        runCatching {
            com.nexus.assistant.CrashLog.mark(
                "erreur interne : ${error::class.java.simpleName}: ${error.message}",
            )
        }
        runCatching { onInternalError?.invoke(error) }
        runCatching { _ui.update { it.copy(busy = false, core = CoreState.IDLE) } }
        runCatching {
            val fr = store.snapshot.settings.locale == Locale.FR
            addAssistant(
                if (fr) {
                    "Je n'ai pas pu terminer cette demande : une erreur interne est survenue. " +
                        "Rien n'a été inventé. Réessaie, ou reformule autrement."
                } else {
                    "I couldn't finish that request: an internal error occurred. " +
                        "Nothing was made up. Try again, or rephrase it."
                },
                fromVoice = false,
            )
        }
    }

    /**
     * Travail asynchrone protégé : une exception inattendue est journalisée et
     * remet Nexus au repos, au lieu d'être jetée dans le vide (ce qui fermait
     * l'application en plein milieu d'une réponse).
     */
    private fun launchSafely(block: suspend () -> Unit): Job =
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                recoverFromInternalError(t)
            }
        }

    /**
     * Réponse à une confirmation en attente (voix, clavier ou bannière).
     *
     * Un oui/non clair tranche ; une réponse floue fait simplement répéter la
     * demande. Jamais cela ne relance un tour complet : la demande reste la
     * même, unique, et l'action sensible n'est jamais lancée sur du flou.
     */
    private fun answerPendingConfirmation(text: String, pending: String, fromVoice: Boolean) {
        val fr = store.snapshot.settings.locale == Locale.FR
        when (com.nexus.assistant.core.agent.ConfirmationAnswer.parse(text)) {
            true -> {
                confirmPending(true)
                announceConfirmationReply(
                    if (fr) "D'accord, je le fais." else "Okay, doing it.",
                    fromVoice,
                )
            }
            false -> {
                confirmPending(false)
                announceConfirmationReply(
                    if (fr) "D'accord, c'est annulé." else "Okay, cancelled.",
                    fromVoice,
                )
            }
            null -> {
                val question = if (fr) {
                    "Réponds oui ou non pour « $pending »."
                } else {
                    "Answer yes or no for \u201c$pending\u201d."
                }
                addAssistant(question, fromVoice = true)
                announceConfirmationReply(question, fromVoice)
                // Voix : on réécoute, après la lecture de la question, pour ne
                // pas la reconnaître soi-même comme une réponse.
                if (fromVoice) {
                    launchSafely {
                        delay(900)
                        if (_ui.value.pendingConfirmation != null) voice?.listenForConfirmation()
                    }
                }
            }
        }
    }

    /** Une phrase unique, prononcée selon le même réglage que les réponses. */
    private fun announceConfirmationReply(text: String, fromVoice: Boolean) {
        if (fromVoice) {
            if (shouldSpeakVoiceTurn()) directTts?.speak(text)
        } else {
            maybeSpeak(text, fromVoice = false)
        }
    }

    /**
     * Déroule la file locale dès que Nexus redevient libre. Les tours
     * synchrones s'enchaînent ici ; un tour asynchrone (IA, météo) rappellera
     * cette fonction en se terminant.
     */
    private fun drainQueue() {
        if (drainingQueue || _ui.value.busy) return
        drainingQueue = true
        try {
            while (true) {
                val next = queuedTurns.removeFirstOrNull() ?: return
                refreshPending()
                processTurn(next)
                if (_ui.value.busy || _ui.value.core != CoreState.IDLE) return
            }
        } finally {
            drainingQueue = false
        }
    }

    /**
     * Réessaie les messages gardés après une panne passagère. Appelé au retour
     * du réseau, sur demande explicite (icône « rafraîchir ») et après une
     * réponse réussie ; [minIntervalMillis] évite les rafales de tentatives.
     */
    private fun drainOutbox(minIntervalMillis: Long = OUTBOX_RETRY_INTERVAL_MS) {
        if (drainingQueue || _ui.value.busy || outbox.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - lastOutboxAttempt < minIntervalMillis) return
        lastOutboxAttempt = now
        val next = outbox.removeFirst()
        refreshPending()
        processTurn(next)
    }

    /**
     * Programme un réessai automatique de la boîte d'envoi.
     *
     * Cause corrigée ici : un message gardé après une panne passagère ne
     * repartait QUE si l'état réseau changeait (coupure puis retour) ou si
     * l'utilisateur en renvoyait un autre. Sur une connexion stable — le cas
     * normal quand c'est le service IA qui a hoqueté — le message restait
     * bloqué et Nexus semblait « déconnecté » alors que le réseau était bon.
     * Il est désormais retenté tout seul, à intervalle court et borné, sans
     * dépendre d'un changement de réseau.
     */
    private fun scheduleOutboxRetry() {
        if (outbox.isEmpty()) return
        if (outboxRetryJob?.isActive == true) return
        outboxRetryJob = viewModelScope.launch {
            delay(OUTBOX_AUTO_RETRY_MS)
            outboxRetryJob = null
            if (outbox.isEmpty()) return@launch
            // Hors ligne : inutile de marteler le service, c'est le retour du
            // réseau (collecteur ci-dessous) qui relancera l'envoi.
            if (networkSource?.status?.value != ConnectionStatus.OFFLINE) {
                drainOutbox(minIntervalMillis = 0L)
            }
            // Toujours en attente (Nexus occupé ou nouvel échec) : on
            // reprogramme une tentative, jamais en rafale.
            scheduleOutboxRetry()
        }
    }

    private fun processTurn(turn: PendingTurn) {
        val text = turn.text
        val fromVoice = turn.fromVoice
        val imageBase64 = turn.imageBase64
        val locale = store.snapshot.settings.locale

        // Commandes personnalisées (Partie 6) : « quand je dis X, fais Y ».
        // La phrase apprise rejoue l'action par le chemin normal ; une garde de
        // profondeur empêche une commande de s'appeler elle-même.
        if (text.isNotEmpty() && imageBase64 == null) {
            val learned = store.customCommandFor(text)
            if (learned != null && learned.action.trim().isNotEmpty() && learned.action != text) {
                if (customCommandDepth >= MAX_CUSTOM_COMMAND_DEPTH) {
                    addAssistant(
                        if (locale == Locale.FR)
                            "Cette commande personnalisée se renvoie elle-même : je m'arrête pour ne pas boucler."
                        else "This custom command calls itself: I stop here to avoid a loop.",
                        fromVoice,
                    )
                    return
                }
                customCommandDepth++
                try {
                    store.addHistory(text, "commande apprise")
                    processTurn(PendingTurn(learned.action.trim(), fromVoice, imageBase64 = null))
                } finally {
                    customCommandDepth--
                }
                return
            }
        }

        // Agents et missions : déclencheurs explicites seulement, et seulement
        // si l'utilisateur les a activés. « agent revue : … » choisit le rôle
        // à la main ; « mission : … » lance le pipeline. Une phrase ordinaire
        // qui contient ces mots ne part jamais ici.
        if (imageBase64 == null) {
            val agentSettings = store.snapshot.settings
            if (agentSettings.specialistsEnabled) {
                SpecialistRouter.explicitRequest(text)?.let { request ->
                    runSpecialist(request.role, request.text, null, fromVoice)
                    return
                }
                val goal = if (agentSettings.specialistPipeline) {
                    SpecialistRouter.missionGoal(text)
                } else {
                    null
                }
                if (goal != null) {
                    runMission(goal, fromVoice)
                    return
                }
            }
        }

        val local = if (text.isNotEmpty() && imageBase64 == null) LocalIntentEngine.match(text, locale) else null
        // Diagnostic : l'intention est fixée AVANT l'exécution, donc même une
        // action impossible laisse une trace honnête de ce qui a été compris.
        _lastIntent.value = when {
            imageBase64 != null -> "Photo → IA"
            local == null -> "IA (cloud)"
            local is LocalIntent.Quick -> "Commande : ${local.command::class.simpleName}"
            else -> local::class.simpleName ?: "?"
        }
        when (local) {
            is LocalIntent.Stop -> {
                voice?.cancel()
                addAssistant(if (locale == Locale.FR) "J'arrête." else "Stopped.", fromVoice)
                return
            }
            is LocalIntent.Weather -> runWeather(local.location, fromVoice)
            is LocalIntent.Reply -> {
                if (local.actions.isNotEmpty()) setCore(CoreState.EXECUTING)
                // Contact introuvable, permission refusée… : c'est le résultat
                // réel qui parle, jamais la phrase optimiste en premier.
                val applied = applyActions(local.actions, fromVoice)
                if (applied) addAssistant(local.text, fromVoice, local.actions)
                setCore(CoreState.IDLE)
            }
            is LocalIntent.OpenApp -> runTool(fromVoice) { executor?.launchApp(local.name) ?: toolUnavailable() }
            is LocalIntent.MediaControl -> runTool(fromVoice) { executor?.mediaCommand(local.command) ?: toolUnavailable() }
            // Contrôle réel du téléphone : la réponse vient de la valeur RELUE
            // après l'appel système, jamais de celle qui a été demandée.
            is LocalIntent.SetVolume -> runTool(fromVoice) {
                executor?.setVolume(local.stream, local.percent, locale == Locale.FR) ?: toolUnavailable()
            }
            is LocalIntent.AdjustVolume -> runTool(fromVoice) {
                executor?.adjustVolume(local.stream, local.step, local.clicks, locale == Locale.FR) ?: toolUnavailable()
            }
            is LocalIntent.MuteVolume -> runTool(fromVoice) {
                executor?.muteVolume(local.stream, local.muted, locale == Locale.FR) ?: toolUnavailable()
            }
            is LocalIntent.SetBrightness -> runTool(fromVoice) {
                executor?.setBrightness(local.percent, locale == Locale.FR) ?: toolUnavailable()
            }
            is LocalIntent.AdjustBrightness -> runTool(fromVoice) {
                executor?.adjustBrightness(local.step, locale == Locale.FR) ?: toolUnavailable()
            }
            is LocalIntent.BatteryStatus -> runTool(fromVoice) {
                executor?.batteryStatus(locale == Locale.FR) ?: toolUnavailable()
            }
            is LocalIntent.StorageStatus -> runTool(fromVoice) {
                executor?.storageStatus(locale == Locale.FR) ?: toolUnavailable()
            }
            is LocalIntent.Alarm -> runTool(fromVoice) { executor?.alarm(local.hour, local.minute) ?: toolUnavailable() }
            is LocalIntent.Agenda -> runTool(fromVoice) { executor?.agenda(local.question) ?: toolUnavailable() }
            is LocalIntent.Messages -> runMessages(local.channel, local.instruction, fromVoice)
            is LocalIntent.DeviceSettings -> runTool(fromVoice) { executor?.openSettings(local.key) ?: toolUnavailable() }
            is LocalIntent.CalendarEvent -> runCalendar(local, fromVoice)
            is LocalIntent.ReadScreen -> readScreen(fromVoice)
            is LocalIntent.TapOn -> runScreenAction(fromVoice) { screen?.tapOn(local.label) == true }
            is LocalIntent.GlobalAction -> runScreenAction(fromVoice) { screen?.globalAction(local.kind) == true }
            is LocalIntent.SplitScreen -> runTool(fromVoice) {
                executor?.splitScreen(local.first, local.second) ?: toolUnavailable()
            }
            is LocalIntent.FloatingWindow -> runTool(fromVoice) {
                executor?.floatingWindow(local.name) ?: toolUnavailable()
            }
            is LocalIntent.AgentRun -> runAgent(local.goal, fromVoice)
            is LocalIntent.Quick -> runQuick(local.command, fromVoice)
            null -> runCloud(turn)
        }
    }

    private fun toolUnavailable() = ToolResult.Unavailable(
        if (store.snapshot.settings.locale == Locale.FR) "Cette action n'est pas disponible sur cet appareil."
        else "This action isn't available on this device.",
    )

    private fun toolMessage(result: ToolResult) = when (result) {
        is ToolResult.Success -> result.message
        is ToolResult.Unavailable -> result.reason
        is ToolResult.PermissionRequired -> result.message
        is ToolResult.NotFound -> result.message
        is ToolResult.InvalidInput -> result.message
        is ToolResult.Cancelled -> result.message
        is ToolResult.Failure -> result.message
    }

    /**
     * Exécute les actions que l'IA a réellement demandées ([ACTION:…]).
     *
     * Les actions ordinaires partent tout de suite (ouvrir une app, chercher,
     * média, mémoriser, note, rappel) ; les actions sensibles (appel, SMS,
     * e-mail, calendrier) passent par la même confirmation visible que
     * l'agent. Une action inconnue est dite telle quelle : jamais simulée.
     */
    private suspend fun runAiDirectives(directives: List<AiDirective>, fromVoice: Boolean) {
        val fr = store.snapshot.settings.locale == Locale.FR
        fun cancelled(what: String) = addAssistant(
            if (fr) "$what : annulé." else "$what: cancelled.",
            fromVoice,
        )
        fun incomplete(message: String) = addAssistant(message, fromVoice)

        directives.forEach { directive ->
            val arg = directive.first
            when (directive.action) {
                "open_app" -> runTool(fromVoice) { executor?.launchApp(arg) ?: toolUnavailable() }
                "open_url" -> runTool(fromVoice) { executor?.open(arg) ?: toolUnavailable() }
                "search" -> runTool(fromVoice) {
                    executor?.open(LocalIntentEngine.googleSearchUrl(arg)) ?: toolUnavailable()
                }
                "youtube" -> runTool(fromVoice) {
                    executor?.open(LocalIntentEngine.youtubeSearchUrl(arg)) ?: toolUnavailable()
                }
                "maps" -> runTool(fromVoice) {
                    executor?.open(LocalIntentEngine.mapsSearchUrl(arg)) ?: toolUnavailable()
                }
                "settings" -> runTool(fromVoice) {
                    executor?.openSettings(arg.ifBlank { "general" }) ?: toolUnavailable()
                }
                "media_play" -> runTool(fromVoice) { executor?.mediaCommand(MediaCommand.PLAY) ?: toolUnavailable() }
                "media_pause" -> runTool(fromVoice) { executor?.mediaCommand(MediaCommand.PAUSE) ?: toolUnavailable() }
                "media_next" -> runTool(fromVoice) { executor?.mediaCommand(MediaCommand.NEXT) ?: toolUnavailable() }
                "media_previous" -> runTool(fromVoice) { executor?.mediaCommand(MediaCommand.PREVIOUS) ?: toolUnavailable() }

                "memory" -> if (arg.isBlank()) {
                    incomplete(if (fr) "Rien à mémoriser." else "Nothing to remember.")
                } else {
                    store.addMemory(arg)
                    _ui.update { it.copy(memories = store.snapshot.memories.map { m -> m.fact }) }
                    feedback(if (fr) "Mémorisé" else "Remembered")
                }

                "note" -> if (arg.isBlank()) {
                    incomplete(if (fr) "Note vide." else "Empty note.")
                } else {
                    val body = directive.args.drop(1).joinToString(" | ").trim().ifBlank { arg }
                    store.addNote(arg, body)
                    _ui.update { it.copy(notes = store.snapshot.notes) }
                    feedback(if (fr) "Note enregistrée" else "Note saved")
                }

                "reminder" -> {
                    val text = directive.args.getOrNull(0)?.trim().orEmpty()
                    val at = parseWhenText(directive.args.getOrNull(1)?.trim().orEmpty())
                    if (text.isEmpty() || at == null) {
                        incomplete(
                            if (fr) "Rappel incomplet : dis-moi quoi et quand (par exemple « dans 30 minutes »)."
                            else "Incomplete reminder: tell me what and when (for example “in 30 minutes”).",
                        )
                    } else {
                        store.addReminder(text, at)
                        _ui.update { it.copy(reminders = store.snapshot.reminders) }
                        // Rappel réellement programmé : alarme Horloge, sinon
                        // événement de calendrier, sinon notification Nexus.
                        runTool(fromVoice) { executor?.reminder(text, at) ?: toolUnavailable() }
                    }
                }

                "call" -> if (arg.isBlank()) {
                    incomplete(if (fr) "Quel numéro dois-je appeler ?" else "Which number should I call?")
                } else if (ensureAuthorized(ActionCategory.CALLS, if (fr) "Appeler $arg" else "Call $arg", fromVoice)) {
                    runTool(fromVoice) { executor?.call(arg) ?: toolUnavailable() }
                } else {
                    cancelled(if (fr) "Appel" else "Call")
                }

                "sms" -> {
                    val body = directive.args.getOrNull(1)?.trim().orEmpty()
                    when {
                        arg.isBlank() -> incomplete(if (fr) "À quel numéro envoyer le SMS ?" else "Which number should I text?")
                        ensureAuthorized(ActionCategory.MESSAGES, if (fr) "Écrire un SMS à $arg" else "Text $arg", fromVoice) ->
                            runTool(fromVoice) { executor?.sms(arg, body) ?: toolUnavailable() }
                        else -> cancelled(if (fr) "SMS" else "Text")
                    }
                }

                "email" -> {
                    val subject = directive.args.getOrNull(1)?.trim().orEmpty()
                    val body = directive.args.drop(2).joinToString(" | ").trim()
                    when {
                        arg.isBlank() -> incomplete(if (fr) "À quelle adresse envoyer l'e-mail ?" else "Which address should I email?")
                        ensureAuthorized(ActionCategory.EMAIL, if (fr) "Préparer un e-mail à $arg" else "Prepare an email to $arg", fromVoice) ->
                            runTool(fromVoice) { executor?.email(arg, subject, body) ?: toolUnavailable() }
                        else -> cancelled(if (fr) "E-mail" else "Email")
                    }
                }

                "calendar" -> {
                    val start = parseWhenText(directive.args.getOrNull(1)?.trim().orEmpty())
                    when {
                        arg.isBlank() || start == null -> incomplete(
                            if (fr) "Événement incomplet : dis-moi le titre et le moment (par exemple « demain à 15h »)."
                            else "Incomplete event: tell me the title and the time (for example “tomorrow at 3pm”).",
                        )
                        ensureAuthorized(ActionCategory.CALENDAR, if (fr) "Ajouter « $arg » au calendrier" else "Add “$arg” to the calendar", fromVoice) ->
                            runTool(fromVoice) {
                                executor?.calendarEvent(start, start + 3600_000L, arg) ?: toolUnavailable()
                            }
                        else -> cancelled(if (fr) "Événement" else "Event")
                    }
                }

                else -> addAssistant(
                    if (fr) "Je ne sais pas encore faire « ${directive.action} »."
                    else "I can't do “${directive.action}” yet.",
                    fromVoice,
                )
            }
        }
    }

    /**
     * Instant absolu d'une expression de temps venue de l'IA, ou null si
     * l'expression n'est pas exploitable : on préfère demander une précision
     * plutôt que programmer un rappel à une heure inventée.
     */
    private fun parseWhenText(text: String): Long? {
        if (text.isBlank()) return null
        val parsed = try {
            ActionParsers.parseWhen(
                text,
                java.time.LocalDateTime.now(),
                java.time.ZoneId.systemDefault(),
            )
        } catch (_: Exception) {
            null
        }
        return (parsed as? ActionParsers.ParsedWhen.At)?.epochMillis
    }

    private fun runTool(fromVoice: Boolean, block: () -> ToolResult) {
        setCore(CoreState.EXECUTING)
        val result = try { block() } catch (_: Exception) { toolUnavailable() }
        announceResult(result, fromVoice)
        setCore(CoreState.IDLE)
    }

    /**
     * Même chose pour un travail bloquant (réseau, stockage) : il part sur IO
     * et l'annonce revient sur le thread principal. Aucun gel de l'interface.
     */
    private fun runToolAsync(fromVoice: Boolean, block: () -> ToolResult) {
        setCore(CoreState.EXECUTING)
        launchSafely {
            val result = try {
                withContext(Dispatchers.IO) { block() }
            } catch (_: Exception) {
                toolUnavailable()
            }
            announceResult(result, fromVoice)
            setCore(CoreState.IDLE)
        }
    }

    /**
     * Affiche le résultat réel d'un outil. Une autorisation Android manquante
     * est en plus proposée dans une bannière ([pendingPermission]) : un refus
     * du système n'est pas une impasse, il se demande et s'explique.
     */
    private fun announceResult(result: ToolResult, fromVoice: Boolean) {
        addAssistant(toolMessage(result), fromVoice)
        if (result is ToolResult.PermissionRequired) {
            _ui.update { it.copy(pendingPermission = result.permission) }
        }
    }

    // --- Partie 6 : nouvelles commandes ---------------------------------------------

    /**
     * Exécute une commande du catalogue [QuickCommand]. Chaque branche rend
     * un résultat réel : une liste est modifiée, un réglage est ouvert, un
     * texte est calculé, ou l'indisponibilité est dite telle quelle.
     */
    private fun runQuick(command: QuickCommand, fromVoice: Boolean) {
        val fr = store.snapshot.settings.locale == Locale.FR
        fun log(text: String, outcome: String) = store.addHistory(text, outcome)

        when (command) {
            is QuickCommand.LocalAnswer -> {
                addAssistant(if (fr) command.fr else command.en, fromVoice)
                log(if (fr) command.fr else command.en, "calcul")
            }

            is QuickCommand.ToggleRadio -> {
                runTool(fromVoice) { quick?.toggleRadio(command.radio, command.on, fr) ?: toolUnavailable() }
                log(command.radio.name, "réglage ouvert")
            }

            is QuickCommand.Silence -> {
                runTool(fromVoice) { quick?.silence(command.mode, fr) ?: toolUnavailable() }
                log(command.mode.name, "son")
            }

            is QuickCommand.Camera -> {
                runTool(fromVoice) { quick?.camera(command.mode, fr) ?: toolUnavailable() }
                log(command.mode.name, "caméra")
            }

            is QuickCommand.ReadAloud -> {
                setCore(CoreState.EXECUTING)
                // Lecture d'une page = réseau : jamais sur le thread principal
                // (NetworkOnMainThreadException rendait la fonction inutilisable).
                launchSafely {
                    val result = try {
                        withContext(Dispatchers.IO) {
                            quick?.readAloudText(command.url, fr) ?: toolUnavailable()
                        }
                    } catch (_: Exception) {
                        toolUnavailable()
                    }
                    when (result) {
                        is ToolResult.Success -> {
                            val text = result.message
                            // Le moteur TTS existant lit le texte réel ; l'écran
                            // n'en montre qu'un aperçu pour rester lisible.
                            directTts?.speak(text)
                            addAssistant(
                                (if (fr) "Je lis à voix haute : " else "Reading aloud: ") +
                                    text.take(220) + if (text.length > 220) "…" else "",
                                fromVoice,
                            )
                        }
                        else -> announceResult(result, fromVoice)
                    }
                    setCore(CoreState.IDLE)
                    log("lire à voix haute", "lecture")
                }
            }

            is QuickCommand.ListOp -> handleList(command, fromVoice, fr)

            is QuickCommand.Notifications -> {
                runTool(fromVoice) { quick?.notifications(command.app, fr) ?: toolUnavailable() }
                log("notifications", "lecture")
            }

            is QuickCommand.WhatsAppVoice -> {
                runTool(fromVoice) { quick?.whatsAppVoice(command.contact, fr) ?: toolUnavailable() }
                log("whatsapp vocal", "conversation ouverte")
            }

            is QuickCommand.ScheduledMessage -> {
                runTool(fromVoice) {
                    quick?.scheduleSms(command.recipient, command.body, command.atMillis, fr) ?: toolUnavailable()
                }
                log("SMS différé", "programmé")
            }

            is QuickCommand.FindFile -> {
                // Requête MediaStore : sur IO, l'interface ne gèle pas.
                runToolAsync(fromVoice) {
                    quick?.findFiles(command.query, command.imagesOnly, fr) ?: toolUnavailable()
                }
                log("chercher ${command.query}", "fichiers")
            }

            is QuickCommand.FreeSpace -> {
                runToolAsync(fromVoice) { quick?.freeSpace(fr) ?: toolUnavailable() }
                log("libérer de l'espace", "rapport")
            }

            is QuickCommand.LockScreen -> {
                runTool(fromVoice) { quick?.lock(command.secure, fr) ?: toolUnavailable() }
                log("verrouiller", "écran")
            }

            is QuickCommand.DailySummary -> runDailySummary(fromVoice, fr)

            is QuickCommand.AiTask -> runAiTask(command, fromVoice, fr)

            is QuickCommand.ScamCheck -> {
                val verdict = ScamDetector.analyze(command.text, fr)
                val local = ScamDetector.report(verdict, fr)
                if (verdict.risk == ScamDetector.Risk.LOW || ai == null) {
                    addAssistant(local, fromVoice)
                } else {
                    // Un signal existe : l'IA explique sans jamais décider seule.
                    runAiPrompt(
                        fromVoice = fromVoice,
                        userMessage = command.text,
                        systemPrompt = NexusPrompts.taskPrompt(AiTaskKind.SECURITY_REVIEW, fr) +
                            "\n\nVerdict local : " + local,
                    )
                }
                log("vérifier une arnaque", "analyse")
            }

            is QuickCommand.Currency -> {
                // Taux du jour = appel réseau : hors du thread principal.
                runToolAsync(fromVoice) {
                    quick?.convertCurrency(command.amount, command.from, command.to, fr) ?: toolUnavailable()
                }
                log("devise", "conversion")
            }

            is QuickCommand.BatteryGuard -> {
                store.updateSettings(store.snapshot.settings.copy(batteryGuard = command.threshold))
                _ui.update { it.copy(settings = store.snapshot.settings) }
                addAssistant(
                    if (fr) {
                        "Surveillance activée : je te préviendrai quand la batterie descendra à ${command.threshold} %."
                    } else {
                        "Monitoring on: I'll warn you when the battery drops to ${command.threshold}%."
                    },
                    fromVoice,
                )
                log("surveiller la batterie", "activé")
            }

            is QuickCommand.CommandHistory -> {
                addAssistant(HistoryReport.format(store.snapshot.history, fr), fromVoice)
            }

            is QuickCommand.Deferred -> {
                runTool(fromVoice) {
                    quick?.scheduleDeferred(command.text, command.delayMillis, fr) ?: toolUnavailable()
                }
                log(command.text, "différé")
            }

            is QuickCommand.LearnCommand -> {
                store.addCustomCommand(command.phrase, command.action)
                addAssistant(
                    if (fr) {
                        "C'est appris : quand tu dis « ${command.phrase} », je lance « ${command.action} »."
                    } else {
                        "Learned: when you say “${command.phrase}”, I run “${command.action}”."
                    },
                    fromVoice,
                )
                log("apprendre une commande", "mémorisé")
            }

            is QuickCommand.CreateRoutine -> {
                store.saveRoutine(command.name, command.steps)
                addAssistant(
                    if (fr) {
                        "Routine « ${command.name.trim()} » enregistrée (${command.steps.size} étape" +
                            (if (command.steps.size > 1) "s" else "") +
                            "). Dis « lance la routine ${command.name.trim()} » quand tu veux."
                    } else {
                        "Routine “${command.name.trim()}” saved (${command.steps.size} step" +
                            (if (command.steps.size > 1) "s" else "") +
                            "). Say “start the ${command.name.trim()} routine” when you need it."
                    },
                    fromVoice,
                )
                store.addHistory(if (fr) "routine créée : ${command.name}" else "routine created: ${command.name}", "routine")
            }

            is QuickCommand.RunRoutine -> runRoutine(command.name, fromVoice, fr)

            is QuickCommand.Diagnostic -> addAssistant(diagnostics(fr), fromVoice)
        }
    }

    private fun handleList(command: QuickCommand.ListOp, fromVoice: Boolean, fr: Boolean) {
        val key = if (command.list == com.nexus.assistant.core.tools.ListKind.SHOPPING) "shopping" else "tasks"
        val title = if (command.list == com.nexus.assistant.core.tools.ListKind.SHOPPING) {
            if (fr) "Liste de courses" else "Shopping list"
        } else {
            if (fr) "Liste de tâches" else "Task list"
        }
        when (command.op) {
            com.nexus.assistant.core.tools.ListAction.ADD -> {
                val text = command.text?.trim().orEmpty()
                if (text.isEmpty()) {
                    addAssistant(if (fr) "Que dois-je ajouter ?" else "What should I add?", fromVoice)
                    return
                }
                store.addListEntry(key, text)
                addAssistant(if (fr) "Ajouté à $title : $text." else "Added to $title: $text.", fromVoice)
            }
            com.nexus.assistant.core.tools.ListAction.SHOW -> {
                val entries = store.listEntries(key)
                addAssistant(
                    if (entries.isEmpty()) {
                        if (fr) "$title : vide pour l'instant." else "$title: empty for now."
                    } else {
                        title + " :\n" + entries.joinToString("\n") { "• ${if (it.done) "✓ " else ""}${it.text}" }
                    },
                    fromVoice,
                )
            }
            com.nexus.assistant.core.tools.ListAction.CLEAR -> {
                store.clearList(key)
                addAssistant(if (fr) "$title vidée." else "$title cleared.", fromVoice)
            }
        }
        store.addHistory("liste $key", command.op.name.lowercase())
    }

    /** Résumé du jour : agenda réel + batterie + actualités ; météo si ville connue. */
    private fun runDailySummary(fromVoice: Boolean, fr: Boolean) {
        setCore(CoreState.THINKING)
        launchSafely {
            // Agenda et batterie sont lus hors du thread principal.
            val agenda = withContext(Dispatchers.IO) {
                executor?.agenda(if (fr) "aujourd'hui" else "today")
            }
            val battery = withContext(Dispatchers.IO) { executor?.batteryStatus(fr) }
            val agendaText = agenda?.let { toolMessage(it) }.orEmpty()
            val batteryText = battery?.let { toolMessage(it) }.orEmpty()
            val news = if (fr) {
                "Actualités : https://news.google.com/"
            } else {
                "News: https://news.google.com/"
            }
            val header = if (fr) "Résumé du jour" else "Daily briefing"
            addAssistant(
                buildString {
                    appendLine(header)
                    appendLine(if (fr) "• Agenda :" else "• Agenda:")
                    appendLine(agendaText.ifBlank { if (fr) "  (non disponible)" else "  (unavailable)" })
                    appendLine(if (fr) "• Batterie : $batteryText" else "• Battery: $batteryText")
                    appendLine("• $news")
                    append(if (fr) "La météo nécessite une ville : dis « météo à Dakar »." else "Weather needs a city: say “weather in Dakar”.")
                }.trim(),
                fromVoice,
            )
            setCore(CoreState.IDLE)
        }
    }

    /** Profondeur d'imbrication des routines en cours (anti-boucle). */
    private var routineDepth = 0

    /** Profondeur d'imbrication des commandes apprises (anti-boucle). */
    private var customCommandDepth = 0

    /** Réexécute les étapes d'une routine nommée, dans l'ordre. */
    private fun runRoutine(name: String, fromVoice: Boolean, fr: Boolean) {
        val routine = store.routineFor(name)
        if (routine == null) {
            val known = store.snapshot.routines.map { it.name }
            addAssistant(
                if (fr) {
                    if (known.isEmpty()) "Aucune routine enregistrée. Dis « crée une routine du matin : … »."
                    else "Je ne connais pas cette routine. Disponibles : ${known.joinToString(", ")}."
                } else {
                    if (known.isEmpty()) "No routine saved. Say “create a morning routine: …”."
                    else "I don't know that routine. Available: ${known.joinToString(", ")}."
                },
                fromVoice,
            )
            return
        }
        if (routine.steps.isEmpty()) {
            addAssistant(if (fr) "Cette routine n'a aucune étape." else "That routine has no steps.", fromVoice)
            return
        }
        // Une routine ne peut pas s'appeler elle-même sans fin : au-delà de
        // deux niveaux d'imbrication, les étapes sont ignorées et dit.
        if (routineDepth >= MAX_ROUTINE_DEPTH) {
            addAssistant(
                if (fr) "Cette routine s'appelle elle-même : je m'arrête là pour ne pas tourner en boucle."
                else "This routine calls itself: I stop here instead of looping.",
                fromVoice,
            )
            return
        }
        // Les étapes repassent par le même chemin qu'une phrase tapée :
        // routines et commandes gardent exactement les mêmes garanties.
        routineDepth++
        try {
            routine.steps.forEach { step ->
                // Une étape qui redemande la même routine est ignorée.
                if (step.contains(routine.name, ignoreCase = true) && step.contains("routine", ignoreCase = true)) return@forEach
                processTurn(PendingTurn(step, fromVoice, imageBase64 = null))
            }
        } finally {
            routineDepth--
        }
        store.addHistory("routine ${routine.name}", "${routine.steps.size} étapes")
    }

    /**
     * Commande IA spécialisée (traduction, code, erreur, revue, résumé…).
     * L'entrée est le texte dicté/collé, ou le texte réellement affiché à
     * l'écran quand la commande porte sur « ce code » / « cette erreur ».
     */
    private fun runAiTask(task: QuickCommand.AiTask, fromVoice: Boolean, fr: Boolean) {
        // Document / code-barres / objet : la commande ouvre elle-même la
        // caméra. Répondre « prends la photo avec l'icône caméra » renvoyait
        // l'utilisateur vers un bouton, sans rien faire de la commande.
        when (task.kind) {
            AiTaskKind.SCAN_DOCUMENT -> {
                requestCapture(CaptureKind.DOCUMENT)
                return
            }
            AiTaskKind.RECOGNIZE_OBJECT -> {
                requestCapture(
                    if (task.input.trim().equals("code", ignoreCase = true)) CaptureKind.CODE
                    else CaptureKind.OBJECT,
                )
                return
            }
            else -> Unit
        }
        var input = task.input.trim()
        var extra = ""
        if (task.kind == AiTaskKind.TRANSLATE && input.contains('|')) {
            val target = input.substringBefore('|').trim()
            input = input.substringAfter('|').trim()
            if (target.isNotEmpty()) extra = if (fr) "Langue cible : $target." else "Target language: $target."
        }
        // Un lien n'est plus envoyé brut à l'IA (elle ne peut pas l'ouvrir et
        // inventait alors le contenu) : la page est téléchargée plus bas.
        val link = if (task.kind in LINK_TASKS) WebText.extractFirstUrl(input) else null
        if (input.isBlank() && link == null) {
            // Un résumé ou une traduction d'écran porte sur bien plus de texte
            // qu'un tour de chat : 8 000 caractères, pas 2 500.
            val limit = if (task.kind == AiTaskKind.SUMMARIZE || task.kind == AiTaskKind.LIVE_TRANSLATE) 8_000 else 2_500
            input = screenContextForPrompt(limit)
        }
        if (input.isBlank()) {
            addAssistant(
                if (fr) "Il me manque le texte : dicte-le, colle-le, ou active l'accessibilité pour que je lise l'écran."
                else "I need the text: dictate it, paste it, or enable accessibility so I can read the screen.",
                fromVoice,
            )
            return
        }
        // Agents spécialisés : seules les tâches qui y gagnent changent de
        // chemin (code, erreur, revue, documentation). Traduction, prix et
        // photos gardent exactement leur prompt actuel.
        val role = SpecialistRouter.roleFor(task.kind)
        if (role != null && store.snapshot.settings.specialistsEnabled) {
            runSpecialist(role, input, link, fromVoice)
            return
        }
        runAiPrompt(
            fromVoice = fromVoice,
            userMessage = input,
            systemPrompt = NexusPrompts.taskPrompt(task.kind, fr) + if (extra.isBlank()) "" else "\n\n$extra",
            pageLink = link,
        )
    }

    // --- Photos demandées par une commande (document, code, objet) ------------

    /**
     * Photo attendue par une commande (avec son heure) ; null = photo de chat
     * ordinaire. L'heure sert à périmer une demande qui n'a jamais été servie
     * (commande lancée depuis un onglet sans caméra), pour qu'une photo prise
     * plus tard ne soit pas traitée comme un document.
     */
    private var pendingCapture: Pair<CaptureKind, Long>? = null

    /** « scanne ce document » : l'écran ouvre la caméra dès qu'il voit l'état. */
    fun requestCapture(kind: CaptureKind) {
        pendingCapture = kind to System.currentTimeMillis()
        _ui.update { it.copy(captureRequest = kind) }
    }

    /** L'écran a lancé la caméra : la demande ne doit plus la relancer. */
    fun consumeCaptureRequest() {
        if (_ui.value.captureRequest != null) _ui.update { it.copy(captureRequest = null) }
    }

    /** Capture annulée : rien n'est envoyé, la demande est oubliée. */
    fun onCaptureCancelled() {
        pendingCapture = null
        consumeCaptureRequest()
    }

    /**
     * Photo prise (chat, écran vocal, ou commande). Si une commande
     * l'attendait, le code (QR / code-barres) est cherché LOCALEMENT d'abord,
     * hors réseau : c'est plus rapide et cela n'envoie rien au cloud.
     */
    fun onPhotoCaptured(imageBase64: String) {
        val kind = pendingCapture
            ?.takeIf { System.currentTimeMillis() - it.second <= CAPTURE_REQUEST_TTL_MS }
            ?.first
        pendingCapture = null
        consumeCaptureRequest()
        if (kind == null) {
            // Photo de chat ordinaire : même chemin qu'avant, inchangé.
            send("", imageBase64 = imageBase64)
            return
        }
        val fr = store.snapshot.settings.locale == Locale.FR
        setCore(CoreState.THINKING)
        _ui.update { it.copy(busy = true) }
        launchSafely {
            val code = if (kind == CaptureKind.DOCUMENT) {
                null
            } else {
                withContext(Dispatchers.Default) {
                    val bitmap = PhotoAttach.decode(imageBase64)
                    if (bitmap == null) {
                        null
                    } else {
                        CodeScanner.decode(
                            com.nexus.assistant.android.BitmapLuminance.of(bitmap),
                            bitmap.width,
                            bitmap.height,
                        )
                    }
                }
            }
            when {
                code != null -> {
                    reportScannedCode(code, fr)
                    _ui.update { it.copy(busy = false) }
                    setCore(CoreState.IDLE)
                }
                kind == CaptureKind.DOCUMENT -> runAiPrompt(
                    fromVoice = false,
                    userMessage = if (fr) "Lis ce document." else "Read this document.",
                    systemPrompt = NexusPrompts.taskPrompt(AiTaskKind.SCAN_DOCUMENT, fr),
                    imageBase64 = imageBase64,
                )
                else -> runAiPrompt(
                    fromVoice = false,
                    userMessage = if (fr) "Que vois-tu ?" else "What do you see?",
                    systemPrompt = NexusPrompts.taskPrompt(AiTaskKind.RECOGNIZE_OBJECT, fr),
                    imageBase64 = imageBase64,
                )
            }
        }
    }

    /**
     * Code scanné : c'est une DONNÉE, affichée telle quelle. Rien n'est
     * exécuté et aucune instruction qu'elle contiendrait n'est suivie.
     * Une URL n'est jamais ouverte d'office : elle est analysée localement
     * (arnaque) puis proposée en un geste explicite.
     */
    private fun reportScannedCode(code: com.nexus.assistant.core.vision.ScannedCode, fr: Boolean) {
        val raw = code.text.trim()
        if (raw.isEmpty()) return
        val url = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) raw else null
        val product = code.format in PRODUCT_FORMATS
        val lines = mutableListOf(
            if (fr) "Code ${code.format} — donnée lue sur la photo :"
            else "${code.format} code — data read from the photo:",
            raw,
        )
        when {
            url != null -> {
                val verdict = ScamDetector.analyze(url, fr)
                lines += ""
                lines += ScamDetector.report(verdict, fr)
                lines += if (fr) {
                    "Je ne l'ouvre pas de moi-même : appuie sur le bouton si tu veux y aller."
                } else {
                    "I won't open it myself: tap the button if you want to go there."
                }
                addAssistant(
                    lines.joinToString("\n"),
                    fromVoice = false,
                    listOf(ClientAction.Open(url, if (fr) "Ouvrir le lien" else "Open the link")),
                )
            }
            product -> {
                lines += ""
                lines += if (fr) {
                    "Je ne connais pas ce produit : ce numéro est une référence, il ne me dit rien de plus. " +
                        "Appuie pour lancer une recherche web."
                } else {
                    "I don't know this product: the number is just a reference, it tells me nothing more. " +
                        "Tap to search the web."
                }
                addAssistant(
                    lines.joinToString("\n"),
                    fromVoice = false,
                    listOf(ClientAction.Search(raw, searchUrl(raw))),
                )
            }
            else -> {
                lines += ""
                lines += if (fr) "C'est un contenu brut : je l'affiche tel quel, je ne l'exécute pas."
                else "This is raw content: I display it as is and don't execute it."
                addAssistant(lines.joinToString("\n"), fromVoice = false)
            }
        }
    }

    private fun searchUrl(query: String): String =
        "https://www.google.com/search?q=" + java.net.URLEncoder.encode(query, "UTF-8")

    /**
     * Appel IA avec un prompt de tâche, sans marqueurs d'action Android.
     *
     * [imageBase64] : photo jointe (scan de document, reconnaissance).
     * [pageLink] : lien de la commande (« résume cet article <lien> »). La page
     * est téléchargée ici, hors du thread principal, et son texte remplace le
     * lien. Si elle ne s'ouvre pas, un message honnête est affiché et RIEN
     * n'est envoyé à l'IA : un lien brut ne doit jamais passer pour le contenu.
     */
    private fun runAiPrompt(
        fromVoice: Boolean,
        userMessage: String,
        systemPrompt: String,
        imageBase64: String? = null,
        pageLink: String? = null,
    ) {
        val s = store.snapshot.settings
        val fr = s.locale == Locale.FR
        setCore(CoreState.THINKING)
        _ui.update { it.copy(busy = true) }
        launchSafely {
            var message = userMessage
            if (pageLink != null) {
                val page = withContext(Dispatchers.IO) { quick?.fetchPageText(pageLink, fr) }
                if (page == null) {
                    addAssistant(
                        if (fr) "Je n'ai pas pu ouvrir cette page." else "I couldn't open this page.",
                        fromVoice,
                    )
                    _ui.update { it.copy(busy = false) }
                    setCore(CoreState.IDLE)
                    return@launchSafely
                }
                message = pageMessage(message, pageLink, page, fr)
            }
            val request = AIRequest(
                userMessage = message,
                // Même règle que le tour de chat : aucun avis de service dans
                // l'historique, sinon l'IA le recopie à chaque réponse.
                history = HousekeepingNotice.history(store.snapshot.messages, limit = 8)
                    .map { AIRequest.Turn(fromUser = it.fromUser, text = it.text) },
                nexusStateLabel = CoreState.THINKING.name,
                systemPrompt = systemPrompt + "\n\n" + NexusPrompts.buildSystemPrompt(
                    locale = if (fr) "fr" else "en",
                    personality = s.personality.name.lowercase(),
                    userName = s.userName,
                    memories = store.snapshot.memories.map { it.fact },
                    nowLocal = nowLabel(),
                    sessionDigest = HousekeepingNotice.digest(store.snapshot.sessionDigest),
                    spokenStyle = fromVoice || s.voiceMode != VoiceMode.NEVER,
                    tone = s.tone,
                ),
                imageBase64 = imageBase64,
                imageMime = if (imageBase64 != null) "image/jpeg" else null,
            )
            val result = try {
                ai.complete(request)
            } catch (e: CancellationException) {
                _ui.update { it.copy(busy = false) }
                setCore(CoreState.IDLE)
                throw e
            } catch (_: Exception) {
                AiResult.failure(AIError.UNKNOWN, "nexus")
            }
            recordAiOutcome(result)
            when (result) {
                is AiResult.Success -> addAssistant(result.reply.text, fromVoice)
                is AiResult.Failure -> addAssistant(result.error.userMessage, fromVoice)
            }
            _ui.update { it.copy(busy = false) }
            setCore(CoreState.IDLE)
        }
    }

    /**
     * Prompt système de base d'un tour (langue, ton, prénom, mémoire, heure,
     * style parlé). Partagé par les spécialistes et les missions : une seule
     * composition, donc les mêmes garanties (aucune clé, historique filtré).
     */
    private fun basePromptFor(s: NexusSettings, fr: Boolean, fromVoice: Boolean): String =
        NexusPrompts.buildSystemPrompt(
            locale = if (fr) "fr" else "en",
            personality = s.personality.name.lowercase(),
            userName = s.userName,
            memories = store.snapshot.memories.map { it.fact },
            nowLocal = nowLabel(),
            sessionDigest = HousekeepingNotice.digest(store.snapshot.sessionDigest),
            spokenStyle = fromVoice || s.voiceMode != VoiceMode.NEVER,
            tone = s.tone,
        )

    /**
     * Tour spécialiste : un seul appel IA avec le prompt du rôle et les
     * compétences sélectionnées, puis une ligne de traçabilité (rôle,
     * compétences, limites) — écrite à l'écran seulement, jamais lue à voix
     * haute. Aucune action Android n'est déclenchée par ce chemin.
     */
    private fun runSpecialist(role: Specialist, input: String, pageLink: String?, fromVoice: Boolean) {
        val s = store.snapshot.settings
        val fr = s.locale == Locale.FR
        setCore(CoreState.THINKING)
        _ui.update { it.copy(busy = true) }
        launchSafely {
            try {
                var message = input
                if (pageLink != null) {
                    val page = withContext(Dispatchers.IO) { quick?.fetchPageText(pageLink, fr) }
                    if (page == null) {
                        addAssistant(
                            if (fr) "Je n'ai pas pu ouvrir cette page." else "I couldn't open this page.",
                            fromVoice,
                        )
                        return@launchSafely
                    }
                    message = pageMessage(message, pageLink, page, fr)
                }
                val outcome = specialistRunner.run(
                    role = role,
                    input = message,
                    basePrompt = basePromptFor(s, fr, fromVoice),
                    fr = fr,
                    history = HousekeepingNotice.history(store.snapshot.messages, limit = 8)
                        .map { AIRequest.Turn(fromUser = it.fromUser, text = it.text) },
                )
                // Même vérité que les autres tours : la pastille IA reflète
                // l'appel réellement fait (et son repli éventuel).
                recordAiOutcome(outcome.toAiResult())
                val text = outcome.text.ifBlank {
                    if (fr) "Je n'ai pas de réponse exploitable." else "I have no usable answer."
                }
                addAssistant(if (fromVoice) text else text + "\n\n" + outcome.report(fr), fromVoice)
            } finally {
                _ui.update { it.copy(busy = false) }
                setCore(CoreState.IDLE)
            }
        }
    }

    /**
     * Mission multi-agents (plan → réponse → vérification). Trois étapes au
     * plus, budget total dans [SpecialistPipeline] : si le délai est dépassé,
     * Nexus rend ce qui a été obtenu et le dit, au lieu d'attendre sans fin.
     */
    private fun runMission(goal: String, fromVoice: Boolean) {
        val s = store.snapshot.settings
        val fr = s.locale == Locale.FR
        setCore(CoreState.THINKING)
        _ui.update { it.copy(busy = true) }
        launchSafely {
            try {
                val result = specialistPipeline.mission(
                    goal = goal,
                    fr = fr,
                    basePrompt = basePromptFor(s, fr, fromVoice),
                    history = HousekeepingNotice.history(store.snapshot.messages, limit = 8)
                        .map { AIRequest.Turn(fromUser = it.fromUser, text = it.text) },
                )
                // Seule la dernière étape fixe l'état de la pastille IA.
                result.stages.lastOrNull()?.let { recordAiOutcome(it.toAiResult()) }
                addAssistant(result.header(fr), fromVoice = false)
                if (result.finalText.isNotBlank()) addAssistant(result.finalText, fromVoice)
                if (result.verification.isNotBlank()) {
                    addAssistant(
                        (if (fr) "Vérification :\n" else "Review:\n") + result.verification,
                        fromVoice = false,
                    )
                }
                if (result.incomplete && result.finalText.isBlank()) {
                    addAssistant(
                        if (fr) {
                            "Mission incomplète : rien d'exploitable n'a été produit. Réessaie ou reformule l'objectif."
                        } else {
                            "Incomplete mission: nothing usable was produced. Retry or rephrase the goal."
                        },
                        fromVoice,
                    )
                }
            } finally {
                _ui.update { it.copy(busy = false) }
                setCore(CoreState.IDLE)
            }
        }
    }

    /**
     * Contenu envoyé à l'IA à la place du lien : la consigne restante, l'aveu
     * de troncature s'il y en a un, puis le texte lisible de la page.
     */
    private fun pageMessage(
        instruction: String,
        link: String,
        page: com.nexus.assistant.core.web.PageText,
        fr: Boolean,
    ): String {
        val rest = instruction.replace(link, "").trim().trim(':', ',', ';', '-', '—').trim()
        return buildString {
            if (rest.isNotEmpty()) {
                appendLine(rest)
                appendLine()
            }
            if (page.truncated) {
                appendLine(
                    if (fr) "Le texte de la page a été coupé à ${WebText.MAX_PAGE_CHARS} caractères : la fin manque."
                    else "The page text was cut at ${WebText.MAX_PAGE_CHARS} characters: the end is missing.",
                )
                appendLine()
            }
            append(page.text)
        }.trim()
    }

    // --- Partie 7 : auto-diagnostic ---------------------------------------------

    /**
     * État réel des fonctions : chaque ligne dit ce qui répond maintenant,
     * sans promesse. Les sources sont les objets injectés au démarrage.
     */
    private fun diagnostics(fr: Boolean): String {
        val s = store.snapshot.settings
        fun yes() = if (fr) "oui" else "yes"
        fun no() = if (fr) "non" else "no"
        fun line(label: String, ok: Boolean, detail: String = "") =
            "• $label : ${if (ok) yes() else no()}${if (detail.isBlank()) "" else " — $detail"}"
        val screenOk = screen?.isAvailable() == true
        val items = listOf(
            line(if (fr) "IA en ligne" else "Online AI", aiConfigured(), if (aiConfigured()) "" else (if (fr) "clé à ajouter" else "add key")),
            line(if (fr) "Micro / voix" else "Mic / voice", true),
            line(if (fr) "Accessibilité écran" else "Screen accessibility", screenOk),
            line(if (fr) "Ouvrir des applications" else "Launch apps", executor != null),
            line(if (fr) "Appels / SMS" else "Calls / SMS", executor != null),
            line(if (fr) "Calendrier" else "Calendar", executor != null),
            line(if (fr) "Contrôle média" else "Media control", executor != null),
            line(if (fr) "Nouvelles commandes Android" else "New Android commands", quick != null),
            line(if (fr) "Listes / routines / historique" else "Lists / routines / history", true),
            line(if (fr) "Compte Gmail" else "Gmail account", isGmailConfigured()),
            line(
                if (fr) "Filtre de voix" else "Voice gate",
                s.voiceGate && store.snapshot.voiceProfile != null,
                if (s.voiceGate && store.snapshot.voiceProfile == null) (if (fr) "profil à enregistrer" else "enrol first") else "",
            ),
            line(if (fr) "Urgence" else "Emergency", s.emergencyKeyword.isNotBlank() && s.emergencyContact.isNotBlank()),
        )
        val head = if (fr) "Auto-diagnostic Nexus :" else "Nexus self-test:"
        val tail = if (fr) {
            "\nLimites connues : Wi-Fi, données mobiles et mode avion ne peuvent pas être basculés par une application normale ; WhatsApp vocal et mode sécurisé ne sont pas contrôlables par API."
        } else {
            "\nKnown limits: Wi-Fi, mobile data and airplane mode can't be toggled by a normal app; WhatsApp voice notes and secure mode aren't controllable by API."
        }
        return head + "\n" + items.joinToString("\n") + tail
    }

    // --- Partie 4 : lecture et réponse aux messages ---------------------------------

    /**
     * « Vérifie les messages WhatsApp d'aujourd'hui et propose des réponses ».
     *
     * Déroulé, sans montrer la navigation :
     *  1. lecture des messages du jour de l'application demandée (SMS natif,
     *     API Gmail, ou accessibilité WhatsApp) ;
     *  2. l'IA en fait un résumé et propose UNE réponse courte par message ;
     *  3. Nexus annonce tout cela dans la conversation, puis **demande la
     *     validation** ;
     *  4. seulement après un « oui » clair, les réponses partent par leur canal
     *     d'origine, et le résultat est rapporté message par message.
     *
     * Rien n'est envoyé sans confirmation, même après plusieurs heures
     * d'absence : la lecture a lieu au moment de la demande.
     */
    private fun runMessages(
        channel: com.nexus.assistant.core.messages.MessageChannel,
        instruction: String,
        fromVoice: Boolean,
    ) {
        val fr = store.snapshot.settings.locale == Locale.FR
        val reader = messageReader
        if (reader == null) {
            addAssistant(
                if (fr) "La lecture des messages n'est pas disponible sur cet appareil."
                else "Reading messages isn't available on this device.",
                fromVoice,
            )
            return
        }
        setCore(CoreState.THINKING)
        _ui.update { it.copy(busy = true) }
        launchSafely {
            val read = try {
                reader.readToday(channel, System.currentTimeMillis())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                com.nexus.assistant.core.messages.MessageReadResult.Error(
                    e.javaClass.simpleName,
                )
            }
            when (read) {
                is com.nexus.assistant.core.messages.MessageReadResult.PermissionMissing -> {
                    announceResult(
                        ToolResult.PermissionRequired(
                            com.nexus.assistant.core.messages.MessagesDigest.readFailure(read, fr),
                            read.permission,
                        ),
                        fromVoice,
                    )
                }
                is com.nexus.assistant.core.messages.MessageReadResult.NeedsAccount,
                is com.nexus.assistant.core.messages.MessageReadResult.Unavailable,
                is com.nexus.assistant.core.messages.MessageReadResult.Error,
                -> addAssistant(
                    com.nexus.assistant.core.messages.MessagesDigest.readFailure(read, fr),
                    fromVoice,
                )
                is com.nexus.assistant.core.messages.MessageReadResult.Ok -> {
                    val messages = read.messages
                        .take(com.nexus.assistant.core.messages.MessagesDigest.MAX_MESSAGES)
                    if (messages.isEmpty()) {
                        addAssistant(
                            com.nexus.assistant.core.messages.MessagesDigest.emptyRead(channel, fr),
                            fromVoice,
                        )
                    } else {
                        proposeReplies(messages, channel, instruction, fromVoice)
                    }
                }
            }
            _ui.update { it.copy(busy = false) }
            setCore(CoreState.IDLE)
        }
    }

    /** Étape 2 et 3 : résumé + réponses proposées, puis demande de validation. */
    private suspend fun proposeReplies(
        messages: List<com.nexus.assistant.core.messages.IncomingMessage>,
        channel: com.nexus.assistant.core.messages.MessageChannel,
        instruction: String,
        fromVoice: Boolean,
    ) {
        val fr = store.snapshot.settings.locale == Locale.FR
        val request = AIRequest(
            userMessage = com.nexus.assistant.core.messages.MessagesDigest.prompt(messages, fr),
            history = HousekeepingNotice.history(store.snapshot.messages, limit = 8)
                .map { AIRequest.Turn(fromUser = it.fromUser, text = it.text) },
            nexusStateLabel = CoreState.THINKING.name,
            systemPrompt = com.nexus.assistant.ai.prompts.NexusPrompts.messagesPrompt(fr),
        )
        val result = try {
            ai.complete(request)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            AiResult.failure(com.nexus.assistant.ai.AIError.UNKNOWN, "nexus")
        }
        recordAiOutcome(result)

        // Sans IA, Nexus lit quand même les messages et le dit franchement :
        // il ne fabrique jamais une réponse à la place de l'utilisateur.
        val digest = when (result) {
            is AiResult.Success -> com.nexus.assistant.core.messages.MessagesDigest.parse(
                result.reply.text,
                messages,
                fr,
            )
            is AiResult.Failure -> com.nexus.assistant.core.messages.MessagesDigest.listed(
                messages,
                fr,
            )
        }
        addAssistant(
            com.nexus.assistant.core.messages.MessagesDigest.render(digest, fr, channel),
            fromVoice,
        )
        if (digest.replies.isEmpty()) return
        confirmAndSend(digest, channel, fromVoice, fr)
    }

    /** Étape 4 : confirmation explicite, puis envoi réel dans chaque application. */
    private suspend fun confirmAndSend(
        digest: com.nexus.assistant.core.messages.MessagesDigest.Digest,
        channel: com.nexus.assistant.core.messages.MessageChannel,
        fromVoice: Boolean,
        fr: Boolean,
    ) {
        val sendable = digest.replies.filter { it.sendable }
        val undeliverable = digest.replies.filterNot { it.sendable }
        if (sendable.isEmpty()) {
            addAssistant(
                if (fr) {
                    "Je n'ai pas de destination pour répondre à " +
                        undeliverable.joinToString(", ") { it.sender } + "."
                } else {
                    "I have no destination to reply to " +
                        undeliverable.joinToString(", ") { it.sender } + "."
                },
                fromVoice,
            )
            return
        }
        val accepted = askConfirmation(
            com.nexus.assistant.core.messages.MessagesDigest.confirmation(digest, fr),
            fromVoice,
        )
        if (!accepted) {
            addAssistant(
                if (fr) "D'accord, je n'envoie rien pour l'instant."
                else "Okay, I'm sending nothing for now.",
                fromVoice,
            )
            return
        }
        val sender = replySender
        if (sender == null) {
            addAssistant(
                if (fr) "L'envoi de messages n'est pas disponible sur cet appareil."
                else "Sending messages isn't available on this device.",
                fromVoice,
            )
            return
        }
        setCore(CoreState.EXECUTING)
        val sent = mutableListOf<com.nexus.assistant.core.messages.ProposedReply>()
        val failed = mutableListOf<Pair<com.nexus.assistant.core.messages.ProposedReply, String>>()
        sendable.forEach { reply ->
            val outcome = try {
                sender.send(reply)
            } catch (_: Exception) {
                toolUnavailable()
            }
            if (outcome is ToolResult.Success) sent += reply else failed += reply to toolMessage(outcome)
        }
        addAssistant(
            com.nexus.assistant.core.messages.MessagesDigest.sentReport(sent, failed, fr),
            fromVoice,
        )
        setCore(CoreState.IDLE)
    }

    private fun runWeather(location: String, fromVoice: Boolean) {
        setCore(CoreState.THINKING)
        launchSafely {
            val locale = store.snapshot.settings.locale
            val reply = try {
                val report = WeatherClient.fetch(location)
                WeatherClient.format(report, locale)
            } catch (_: CancellationException) {
                setCore(CoreState.IDLE)
                return@launchSafely
            } catch (_: Exception) {
                if (locale == Locale.FR) "Je n'ai pas trouvé la météo pour « $location »."
                else "I couldn't find the weather for \"$location\"."
            }
            addAssistant(reply, fromVoice)
            setCore(CoreState.IDLE)
        }
    }

    private fun runCloud(turn: PendingTurn) {
        val text = turn.text
        val fromVoice = turn.fromVoice
        val imageBase64 = turn.imageBase64
        val settings = store.snapshot.settings
        setCore(CoreState.THINKING)
        _ui.update { it.copy(busy = true) }
        launchSafely {
            val request = AIRequest(
                userMessage = text,
                // L'historique envoyé à l'IA écarte les avis de service (accès
                // calendrier, clé manquante, connexion interrompue) : recopiés
                // d'un tour à l'autre, ils faisaient répondre l'IA sur l'agenda
                // quelle que soit la question.
                history = HousekeepingNotice.history(store.snapshot.messages, limit = 16)
                    .map { AIRequest.Turn(fromUser = it.fromUser, text = it.text) },
                nexusStateLabel = CoreState.THINKING.name,
                systemPrompt = NexusPrompts.buildSystemPrompt(
                    locale = if (settings.locale == Locale.FR) "fr" else "en",
                    personality = settings.personality.name.lowercase(),
                    userName = settings.userName,
                    memories = store.snapshot.memories.map { it.fact },
                    nowLocal = nowLabel(),
                    screenContext = screenContextForPrompt(maxChars = 400),
                    // Mémoire contextuelle des sessions précédentes : les
                    // anciens avis de service sont retirés à l'injection.
                    sessionDigest = HousekeepingNotice.digest(store.snapshot.sessionDigest),
                    // Ton choisi (travail = formel, détente = décontracté).
                    tone = settings.tone,
                    // Réponse destinée à être écoutée : phrases parlables.
                    spokenStyle = fromVoice || settings.voiceMode != VoiceMode.NEVER,
                ) + (if (isProfessor(text)) "\n\n[Votre utilisateur est en mode professeur : répondez comme un professeur patient et clair, adapté au niveau de l'élève.]" else ""),
                imageBase64 = imageBase64,
                imageMime = if (imageBase64 != null) "image/jpeg" else null,
            )
            val result = try { ai.complete(request) } catch (e: CancellationException) { throw e } catch (_: Exception) { AiResult.failure(AIError.UNKNOWN, "nexus") }
            // Cause précise + santé réelle (repli = réponse servie ailleurs).
            recordAiOutcome(result)
            when (result) {
                is AiResult.Success -> {
                    // Marqueurs d'action de l'IA (« [ACTION:open_app|WhatsApp] ») :
                    // retirés du texte affiché, puis réellement exécutés.
                    val (reply, directives) = ActionDirectives.parse(result.reply.text)
                    val dir = Regex("\\[MEMORISE:\\s*(.+?)\\]", RegexOption.IGNORE_CASE)
                    val facts = dir.findAll(reply).map { it.groupValues[1].trim() }.filter { it.length > 2 }.toList()
                    val cleaned = com.nexus.assistant.core.local.ResponseText.clean(dir.replace(reply, ""))
                    facts.forEach { fact ->
                        store.addMemory(fact)
                        _ui.update { it.copy(memories = store.snapshot.memories.map { m -> m.fact }) }
                    }
                    val shown = cleaned.ifBlank { reply }.trim()
                    if (shown.isEmpty() && directives.isEmpty()) {
                        // Réponse 2xx sans texte exploitable : elle est traitée
                        // comme une panne passagère et réessayée. Jamais
                        // remplacée par un message par défaut (agenda, clé…).
                        recordAiOutcome(AiResult.failure(AIError.EMPTY_RESPONSE, "nexus"))
                        keepForRetry(turn, fromVoice)
                    } else {
                        // Filet d'honnêteté : si le modèle annonce une confirmation
                        // sans marqueur exécutable, aucune demande n'arrivera
                        // jamais — on le dit au lieu de laisser attendre l'utilisateur.
                        val note = com.nexus.assistant.core.agent.ActionDirectives
                            .honestyNote(shown, directives.isNotEmpty(), settings.locale == Locale.FR)
                        addAssistant(if (note == null) shown else "$shown\n$note", fromVoice)
                        if (directives.isNotEmpty()) runAiDirectives(directives, fromVoice)
                        // Une réponse réussie : les rappels de panne peuvent de
                        // nouveau s'afficher si la connexion retombe plus tard.
                        connectionNoticeShown = false
                        // Un tour réussi peut libérer la boîte d'envoi.
                        drainOutbox()
                    }
                }
                is AiResult.Failure -> {
                    val fb = result.error == AIError.MISSING_KEY || result.error == AIError.AUTH
                    if (fb) {
                        // Une seule explication par session. Ensuite, une phrase
                        // neutre : plus de harcèlement sur la clé à chaque tour.
                        val fr = store.snapshot.settings.locale == Locale.FR
                        if (!keyHintShown) {
                            keyHintShown = true
                            addAssistant(
                                if (fr)
                                    "Cette demande a besoin de l'IA en ligne. Ajoute une clé dans Réglages → IA. " +
                                        "En attendant, je gère en local : heure, minuteur, rappels, apps, calcul."
                                else "This request needs online AI. Add a key in Settings → AI. " +
                                    "Meanwhile I handle locally: time, timers, reminders, apps, math.",
                                fromVoice,
                            )
                        } else {
                            addAssistant(
                                if (fr) "Mode local : je ne peux pas répondre à cette demande sans l'IA en ligne."
                                else "Local mode: I can't answer this one without online AI.",
                                fromVoice,
                            )
                        }
                    } else {
                        // Panne passagère : on garde le message et on le dit franchement.
                        keepForRetry(turn, fromVoice)
                    }
                }
            }
            _ui.update { it.copy(busy = false) }
            setCore(CoreState.IDLE)
        }
    }

    /**
     * Garde un tour dont l'envoi IA a échoué pour une raison passagère et
     * l'annonce sans détour : le message n'est pas perdu, il repartira au
     * retour de la connexion (ou via l'icône « rafraîchir »).
     */
    private fun keepForRetry(turn: PendingTurn, fromVoice: Boolean) {
        val fr = store.snapshot.settings.locale == Locale.FR
        if (turn.attempts >= MAX_OUTBOX_ATTEMPTS) {
            addAssistant(
                if (fr) "Je n'ai pas réussi à joindre l'IA après plusieurs essais. Reformule ou réessaie plus tard."
                else "I couldn't reach the AI after several attempts. Rephrase or try again later.",
                fromVoice,
            )
            return
        }
        outbox.addLast(turn.copy(attempts = turn.attempts + 1))
        refreshPending()
        // Relance automatique : le message ne dépend plus d'un changement de
        // réseau pour repartir (voir scheduleOutboxRetry).
        scheduleOutboxRetry()
        // Le message d'attente n'est affiché qu'une fois pour toute la panne,
        // pas une fois par message : sinon chaque phrase relançait le même
        // discours sur la connexion.
        if (!connectionNoticeShown) {
            connectionNoticeShown = true
            val localHint = store.snapshot.settings.smartOffline
            val offline = networkSource?.status?.value == ConnectionStatus.OFFLINE
            // Honnêteté : on ne dit « plus de réseau » que si le réseau est
            // réellement absent. Un service IA muet sur une bonne connexion
            // est annoncé comme tel — sinon Nexus semblait se déconnecter
            // sans raison au moindre hoquet du fournisseur.
            val base = when {
                fr && offline -> "Pas de réseau. Ton message est gardé et repartira dès que la connexion revient."
                fr -> "L'IA n'a pas répondu, mais ta connexion fonctionne. Ton message est gardé : je réessaie tout seul."
                offline -> "No network. Your message is kept and will be sent when the connection returns."
                else -> "The AI didn't answer, but your connection is fine. Your message is kept: I'll retry automatically."
            }
            val message = if (localHint) {
                base + if (fr) {
                    " En attendant, je réponds en local : heure, minuteur, rappels, apps, calcul."
                } else {
                    " Meanwhile I work locally: time, timers, reminders, apps, math."
                }
            } else {
                base
            }
            addAssistant(message, fromVoice)
        }
    }

    private fun runCalendar(event: LocalIntent.CalendarEvent, fromVoice: Boolean) {
        setCore(CoreState.EXECUTING)
        val locale = store.snapshot.settings.locale
        val result = try { executor?.calendarEvent(event.startMillis, event.endMillis, event.title) ?: toolUnavailable() } catch (_: Exception) { toolUnavailable() }
        if (result is ToolResult.Success) {
            addAssistant(result.message, fromVoice)
        } else {
            val iso = java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(event.startMillis))
            val url = LocalIntentEngine.calendarEventUrl(event.title, iso)
            addAssistant(
                if (locale == Locale.FR) "J'ouvre l'événement « ${event.title} » dans Google Calendar."
                else "Opening a \"${event.title}\" event in Google Calendar.",
                fromVoice,
                listOf(ClientAction.Open(url, "Calendar · ${event.title}")),
            )
        }
        setCore(CoreState.IDLE)
    }

    private fun readScreen(fromVoice: Boolean) {
        setCore(CoreState.THINKING)
        val locale = store.snapshot.settings.locale
        when {
            screen == null || !screen.isAvailable() -> addAssistant(
                if (locale == Locale.FR) "Je ne peux pas lire l'écran : active l'accessibilité Nexus dans Réglages → Accessibilité."
                else "I can't read the screen: enable Nexus accessibility in Settings → Accessibility.",
                fromVoice,
            )
            else -> {
                val app = screen.currentAppName()
                val text = screen.readScreenText()
                if (text.isNullOrBlank()) {
                    addAssistant(if (locale == Locale.FR) "L'écran actuel n'expose pas de texte lisible." else "The current screen exposes no readable text.", fromVoice)
                } else {
                    val header = app?.let { if (locale == Locale.FR) "Écran — $it :" else "Screen — $it:" } ?: if (locale == Locale.FR) "Écran :" else "Screen:"
                    addAssistant("$header\n$text", fromVoice)
                }
            }
        }
        setCore(CoreState.IDLE)
    }

    private fun runScreenAction(fromVoice: Boolean, block: () -> Boolean) {
        setCore(CoreState.EXECUTING)
        val locale = store.snapshot.settings.locale
        val ok = try { block() } catch (_: Exception) { false }
        addAssistant(
            when {
                ok -> if (locale == Locale.FR) "C'est fait." else "Done."
                else -> if (locale == Locale.FR) "Impossible : le service d'accessibilité Nexus doit être actif." else "Can't: the Nexus accessibility service must be enabled."
            },
            fromVoice,
        )
        setCore(CoreState.IDLE)
    }

    private fun screenContextForPrompt(maxChars: Int = 400): String {
        val g = screen ?: return ""
        if (!g.isAvailable()) return ""
        // L'écran de Nexus lui-même n'est JAMAIS injecté : Nexus relirait sa
        // propre conversation (y compris un ancien message sur le calendrier)
        // et le renverrait en boucle, quelle que soit la question posée.
        val pkg = runCatching { g.currentPackageName() }.getOrNull()
        if (pkg != null && pkg.startsWith(OWN_PACKAGE)) return ""
        val app = g.currentAppName()
        val text = g.readScreenText(maxChars) ?: return ""
        val header = app?.let { "[$it] " }.orEmpty()
        return (header + text).take(maxChars + 100)
    }

    private fun nowLabel(): String {
        val s = store.snapshot.settings
        val fmt = java.text.SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", if (s.locale == Locale.FR) java.util.Locale.FRENCH else java.util.Locale.US)
        return fmt.format(java.util.Date())
    }

    private fun isProfessor(text: String) = LocalIntentEngine.isProfessorMode(text)

    /**
     * Message de service (et non réponse) : avis d'accès manquant, clé à
     * configurer, connexion interrompue. Ces lignes ne partent JAMAIS dans
     * l'historique de l'IA : recopiées, elles la faisaient répondre sur
     * l'agenda ou la clé à chaque question.
     */
    private fun isHousekeepingNotice(text: String): Boolean = HousekeepingNotice.isNotice(text)

    private fun runAgent(goal: String, fromVoice: Boolean) {
        val s = store.snapshot.settings
        val fr = s.locale == Locale.FR
        setCore(CoreState.THINKING)
        _ui.update { it.copy(busy = true) }
        launchSafely {
            try {
                val request = AIRequest(
                    userMessage = goal,
                    // Même filtre que les autres tours : un avis de service
                    // (« autorise l'accès au calendrier »…) ne doit jamais
                    // nourrir l'IA, même en mode agent.
                    history = HousekeepingNotice.history(store.snapshot.messages, limit = 10)
                        .map { AIRequest.Turn(fromUser = it.fromUser, text = it.text) },
                    nexusStateLabel = CoreState.EXECUTING.name,
                    systemPrompt = NexusPrompts.agentPrompt(
                        goal = goal,
                        locale = if (fr) "fr" else "en",
                        userName = s.userName,
                        memories = store.snapshot.memories.map { it.fact },
                        nowLocal = nowLabel(),
                        screenContext = screenContextForPrompt(),
                    ),
                )
                val result = try { ai.complete(request) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                // Même vérité que le tour normal : une clé absente dans le mode
                // agent n'est pas une « panne IA ».
                result?.let { recordAiOutcome(it) }
                val plan = (result as? AiResult.Success)?.let { AgentPlanParser.parse(it.reply.text) }
                when {
                    plan == null -> {
                        val text = (result as? AiResult.Success)?.reply?.text ?: if (fr) "Je n'ai pas réussi à planifier cette mission." else "I couldn't plan this mission."
                        addAssistant(text, fromVoice)
                    }
                    plan.steps.isEmpty() -> addAssistant(plan.reply.ifBlank { if (fr) "Aucune action nécessaire." else "No action needed." }, fromVoice)
                    else -> {
                        addAssistant(if (fr) "🤖 Agent — mission : ${plan.goal} (${plan.steps.size} étapes)." else "🤖 Agent — mission: ${plan.goal} (${plan.steps.size} steps).", fromVoice)
                        // Une même catégorie d'action n'est confirmée qu'une
                        // seule fois par mission : dix SMS ne donnent pas dix
                        // demandes à valider.
                        val approvedThisMission = mutableSetOf<String>()
                        val runner = AgentRunner(
                            tools = buildAgentTools(),
                            confirm = { pending ->
                                // Une catégorie déjà autorisée une fois (appels,
                                // messages, pilotage de l'écran...) ne redemande
                                // rien : le guidage vocal multi-étapes reste
                                // fluide, geste après geste.
                                val category = ActionCategory.ofTool(pending.tool)
                                when {
                                    category != null && isCategoryApproved(category) -> true
                                    pending.tool in approvedThisMission -> true
                                    else -> {
                                        val accepted = if (category != null) {
                                            ensureAuthorized(category, pending.description, fromVoice)
                                        } else {
                                            askConfirmation(pending.description, fromVoice)
                                        }
                                        if (accepted) approvedThisMission += pending.tool
                                        accepted
                                    }
                                }
                            },
                        )
                        val report = runner.run(plan) { step ->
                            when {
                                step == null -> Unit
                                step.message.isEmpty() && !step.skipped && !step.ok -> {
                                    addAssistant("▶ ${step.index}/${step.total} · ${step.tool}", fromVoice = false)
                                    onAgentProgress?.invoke("▶ ${step.index}/${step.total} · ${step.tool}")
                                }
                                else -> {
                                    val icon = if (step.ok) "✓" else if (step.skipped) "⛔" else "✗"
                                    val line = "$icon ${step.index}/${step.total} · ${step.message}"
                                    addAssistant(line, fromVoice = false)
                                    onAgentProgress?.invoke(line)
                                }
                            }
                        }
                        addAssistant(plan.reply.ifBlank { report.summary(fr) }, fromVoice)
                    }
                }
            } finally {
                _ui.update { it.copy(busy = false, pendingConfirmation = null) }
                setCore(CoreState.IDLE)
            }
        }
    }

    private fun buildAgentTools(): Map<String, AgentRunner.AgentTool> {
        val exec = executor
        val scr = screen
        val fr = store.snapshot.settings.locale == Locale.FR
        fun unavailable() = toolUnavailable()
        fun screenDown() = ToolResult.Unavailable(if (fr) "Accessibilité inactive : active-la dans Réglages → Accessibilité." else "Accessibility disabled: enable it in Settings → Accessibility.")
        fun numberIn(arg: String) = Regex("(\\+?\\d[\\d\\s().-]{6,}\\d)").find(arg)?.value?.trim() ?: arg.trim()
        return mapOf(
            "open_app" to AgentRunner.AgentTool { arg -> exec?.launchApp(arg) ?: unavailable() },
            "open_url" to AgentRunner.AgentTool { arg -> exec?.open(arg) ?: unavailable() },
            "search" to AgentRunner.AgentTool { arg -> exec?.open(LocalIntentEngine.googleSearchUrl(arg)) ?: unavailable() },
            "youtube" to AgentRunner.AgentTool { arg -> exec?.open(LocalIntentEngine.youtubeSearchUrl(arg)) ?: unavailable() },
            "call" to AgentRunner.AgentTool { arg -> exec?.call(numberIn(arg)) ?: unavailable() },
            "sms" to AgentRunner.AgentTool { arg ->
                val parts = arg.split('|', limit = 2)
                exec?.sms(numberIn(parts[0]), parts.getOrNull(1)?.trim()) ?: unavailable()
            },
            "email" to AgentRunner.AgentTool { arg ->
                val parts = arg.split('|').map { it.trim() }
                if (parts.size >= 3) {
                    exec?.email(parts[0], parts[1], parts.drop(2).joinToString(" | ")) ?: unavailable()
                } else ToolResult.InvalidInput("Format attendu : destinataire | sujet | corps")
            },
            "calendar" to AgentRunner.AgentTool { arg ->
                val parts = arg.split('|').map { it.trim() }
                val title = parts.getOrNull(0).orEmpty().ifEmpty { "Événement" }
                val start = parts.getOrNull(1)?.let { raw -> parseAgentDate(raw) ?: parseAgentWhen(raw) } ?: (System.currentTimeMillis() + 3600_000L)
                exec?.calendarEvent(start, start + 3600_000L, title) ?: unavailable()
            },
            "reminder" to AgentRunner.AgentTool { arg ->
                val parts = arg.split('|', limit = 2)
                val text = parts.getOrNull(0)?.trim().orEmpty().ifEmpty { "Rappel" }
                val whenMillis = parts.getOrNull(1)?.let { parseAgentWhen(it) } ?: (System.currentTimeMillis() + 300_000L)
                store.addReminder(text, whenMillis)
                _ui.update { it.copy(reminders = store.snapshot.reminders) }
                exec?.reminder(text, whenMillis) ?: unavailable()
            },
            "memory" to AgentRunner.AgentTool { arg ->
                if (arg.isBlank()) ToolResult.InvalidInput("Fait vide.")
                else {
                    store.addMemory(arg.trim())
                    _ui.update { it.copy(memories = store.snapshot.memories.map { m -> m.fact }) }
                    ToolResult.Success(if (fr) "Mémorisé." else "Remembered.")
                }
            },
            "note" to AgentRunner.AgentTool { arg ->
                val parts = arg.split('|').map { it.trim() }
                val title = parts.getOrNull(0).orEmpty()
                val body = parts.getOrNull(1) ?: title
                store.addNote(title.ifEmpty { body.take(48) }, body)
                _ui.update { it.copy(notes = store.snapshot.notes) }
                ToolResult.Success(if (fr) "Note enregistrée." else "Note saved.")
            },
            "read_screen" to AgentRunner.AgentTool { _ ->
                if (scr == null || !scr.isAvailable()) screenDown()
                else scr.readScreenText()?.let { ToolResult.Success(it) } ?: ToolResult.Failure("Écran illisible.")
            },
            "tap" to AgentRunner.AgentTool { arg ->
                if (scr?.isAvailable() == true && scr.tapOn(arg)) ToolResult.Success("Élément touché.")
                else ToolResult.Failure("Élément introuvable (accessibilité inactive ?).")
            },
            "scroll" to AgentRunner.AgentTool { arg ->
                if (scr?.isAvailable() == true && scr.scroll(forward = !arg.contains("up", true))) ToolResult.Success("Écran défilé.")
                else ToolResult.Failure("Défilement impossible (accessibilité inactive ?).")
            },
            "back" to AgentRunner.AgentTool { _ ->
                if (scr?.globalAction(com.nexus.assistant.core.vision.ScreenAction.BACK) == true) ToolResult.Success("Retour.")
                else ToolResult.Failure("Impossible (accessibilité inactive ?).")
            },
            "home" to AgentRunner.AgentTool { _ ->
                if (scr?.globalAction(com.nexus.assistant.core.vision.ScreenAction.HOME) == true) ToolResult.Success("Accueil.")
                else ToolResult.Failure("Impossible (accessibilité inactive ?).")
            },
            "split_screen" to AgentRunner.AgentTool { arg ->
                val parts = arg.split('|').map { it.trim() }.filter { it.isNotEmpty() }
                if (parts.isEmpty()) ToolResult.InvalidInput("Quelle application mettre en écran partagé ?")
                else exec?.splitScreen(parts[0], parts.getOrNull(1)) ?: unavailable()
            },
            "floating_app" to AgentRunner.AgentTool { arg ->
                if (arg.isBlank()) ToolResult.InvalidInput("Quelle application ouvrir en fenêtre flottante ?")
                else exec?.floatingWindow(arg) ?: unavailable()
            },
            "recents" to AgentRunner.AgentTool { _ ->
                if (scr?.globalAction(com.nexus.assistant.core.vision.ScreenAction.RECENTS) == true) ToolResult.Success("Récents.")
                else ToolResult.Failure("Impossible (accessibilité inactive ?).")
            },
            "media_play" to AgentRunner.AgentTool { _ -> exec?.mediaCommand(MediaCommand.PLAY) ?: unavailable() },
            "media_pause" to AgentRunner.AgentTool { _ -> exec?.mediaCommand(MediaCommand.PAUSE) ?: unavailable() },
            "media_next" to AgentRunner.AgentTool { _ -> exec?.mediaCommand(MediaCommand.NEXT) ?: unavailable() },
            "media_previous" to AgentRunner.AgentTool { _ -> exec?.mediaCommand(MediaCommand.PREVIOUS) ?: unavailable() },
            "weather" to AgentRunner.AgentTool { arg ->
                try {
                    val report = WeatherClient.fetch(arg.ifBlank { "Paris" })
                    ToolResult.Success(WeatherClient.format(report, store.snapshot.settings.locale))
                } catch (_: Exception) { ToolResult.Failure("Météo introuvable pour cette ville.") }
            },
            "open_settings" to AgentRunner.AgentTool { arg -> exec?.openSettings(arg.trim()) ?: unavailable() },
        )
    }

    private fun parseAgentDate(raw: String): Long? = try { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).parse(raw)?.time } catch (_: Exception) { null }
    private fun parseAgentWhen(raw: String): Long {
        val now = System.currentTimeMillis()
        Regex("dans\\s+(\\d+)\\s*(min|h|heure|heures|s)\\b", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val n = m.groupValues[1].toLong()
            val unit = m.groupValues[2].lowercase()
            val multiplier = when { unit.startsWith("h") -> 3600_000L; unit == "s" -> 1000L; else -> 60_000L }
            return now + n * multiplier
        }
        Regex("(\\d{1,2})\\s*(?::|h)\\s*(\\d{2})?").find(raw)?.let { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0
            if (h in 0..23 && min in 0..59) {
                val cal = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, min); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
                if (cal.timeInMillis <= now) cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
                return cal.timeInMillis
            }
        }
        return now + 300_000L
    }

    private fun addAssistant(text: String, fromVoice: Boolean, actions: List<ClientAction> = emptyList()) {
        val locale = store.snapshot.settings.locale
        val chips = actions.map { it.chipLabel(locale) }
        // Point unique de passage des réponses : marqueurs internes, préfixes de
        // rôle et répétitions parasites sont retirés ici, pour tous les chemins
        // (local, IA, outils, agent) et pour l'affichage comme pour la voix.
        val cleaned = com.nexus.assistant.core.local.ResponseText.cleanOrOriginal(text)
        val line = ChatLine(id = NexusStore.uuid(), fromUser = false, text = cleaned, actionLabels = chips)
        store.addMessage(line)
        _ui.update { it.copy(messages = store.snapshot.messages) }
        refreshSessionDigest()
        maybeSpeak(cleaned, fromVoice)
    }

    /**
     * Mémoire contextuelle entre sessions (Partie 7) : un résumé compact des
     * derniers échanges est persisté et réinjecté dans le prompt à chaque
     * tour, pour que Nexus reprenne la conversation sans qu'on répète tout.
     * Les avis de service (agenda, clé, connexion) en sont exclus : ce ne sont
     * pas des faits de conversation.
     */
    private fun refreshSessionDigest() {
        val digest = HousekeepingNotice.history(store.snapshot.messages, limit = 12)
            .joinToString("\n") { line ->
                val who = if (line.fromUser) "Utilisateur" else "Nexus"
                "$who : ${line.text.replace("\n", " ").take(180)}"
            }
        runCatching { store.updateDigest(digest) }
    }

    private fun shouldSpeakVoiceTurn() = store.snapshot.settings.voiceMode == VoiceMode.VOICE || store.snapshot.settings.voiceMode == VoiceMode.ALWAYS
    private fun shouldSpeakTextTurn() = store.snapshot.settings.voiceMode == VoiceMode.ALWAYS
    private fun maybeSpeak(text: String, fromVoice: Boolean) {
        if (fromVoice || text.isBlank()) return
        if (!shouldSpeakTextTurn()) return
        directTts?.speak(text)
    }

    /**
     * Exécute les actions locales. Un échec d'appel ou de SMS (contact
     * introuvable, numéro ambigu, permission refusée) est AFFICHÉ tel quel :
     * si rien n'a été lancé, l'utilisateur le voit au lieu de lire une phrase
     * qui prétend le contraire.
     *
     * @return true si aucune action n'a échoué de manière annoncée
     */
    private fun applyActions(actions: List<ClientAction>, fromVoice: Boolean): Boolean {
        val fr = store.snapshot.settings.locale == Locale.FR
        var allOk = true
        for (action in actions) {
            when (action) {
                is ClientAction.Timer -> startTimer(action.seconds, action.label)
                is ClientAction.Reminder -> {
                    store.addReminder(action.text, action.whenMillis)
                    _ui.update { it.copy(reminders = store.snapshot.reminders) }
                    executor?.scheduleReminder(action.whenMillis, "Nexus", "Rappel : ${action.text}")
                    feedback(if (store.snapshot.settings.locale == Locale.FR) "Rappel créé" else "Reminder set")
                }
                is ClientAction.Routine -> {
                    store.addReminder(action.text, action.whenMillis, routine = action.repeat)
                    _ui.update { it.copy(reminders = store.snapshot.reminders) }
                    executor?.scheduleReminder(action.whenMillis, "Nexus", "Routine : ${action.text}")
                    feedback(if (store.snapshot.settings.locale == Locale.FR) "Routine créée" else "Routine set")
                }
                is ClientAction.Memory -> {
                    store.addMemory(action.fact)
                    _ui.update { it.copy(memories = store.snapshot.memories.map { m -> m.fact }) }
                    feedback(if (store.snapshot.settings.locale == Locale.FR) "Mémorisé" else "Remembered")
                }
                is ClientAction.Note -> {
                    store.addNote(action.title, action.body)
                    _ui.update { it.copy(notes = store.snapshot.notes) }
                    feedback(if (store.snapshot.settings.locale == Locale.FR) "Note enregistrée" else "Note saved")
                }
                is ClientAction.Open -> executor?.open(action.url)
                is ClientAction.Youtube -> executor?.open(action.url)
                is ClientAction.Search -> executor?.open(action.url)
                // Appels et messages : autorisation globale par catégorie
                // (demandée une seule fois), puis exécution réelle.
                is ClientAction.Call -> allOk = sensitiveAction(
                    category = ActionCategory.CALLS,
                    description = callDescription(action.number, fr),
                    fromVoice = fromVoice,
                ) {
                    runTool(fromVoice) { executor?.call(action.number) ?: toolUnavailable() }
                } && allOk
                is ClientAction.Sms -> allOk = sensitiveAction(
                    category = ActionCategory.MESSAGES,
                    description = messageDescription(action.number, fr),
                    fromVoice = fromVoice,
                ) {
                    runTool(fromVoice) { executor?.sms(action.number, action.body) ?: toolUnavailable() }
                } && allOk
            }
        }
        return allOk
    }

    /**
     * Action sensible depuis le chemin local : exécutée tout de suite si sa
     * catégorie est déjà autorisée (aucune attente), sinon l'autorisation est
     * demandée une seule fois dans une coroutine, puis l'action part.
     *
     * @return true si l'action a été lancée immédiatement ; false quand la
     * phrase optimiste ne doit pas être affichée d'avance.
     */
    private fun sensitiveAction(
        category: ActionCategory,
        description: String,
        fromVoice: Boolean,
        run: () -> Unit,
    ): Boolean {
        if (isCategoryApproved(category)) {
            run()
            return true
        }
        launchSafely {
            if (ensureAuthorized(category, description, fromVoice)) run()
        }
        return false
    }

    private fun callDescription(target: String, fr: Boolean): String =
        if (fr) "Appeler $target" else "Call $target"

    private fun messageDescription(target: String, fr: Boolean): String =
        if (fr) "Écrire à $target" else "Text $target"

    /** true si le résultat est annoncé comme réussi (ou silencieux), false si un échec a été dit. */
    private fun reportAction(result: ToolResult, fromVoice: Boolean): Boolean {
        if (result is ToolResult.Success) return true
        announceResult(result, fromVoice)
        return false
    }

    /**
     * Minuteurs dont l'alarme Android n'a pas pu être programmée : eux seuls
     * préviennent depuis le ticker de l'app (pas de double notification).
     */
    private val timerFallbackNotifications = mutableSetOf<String>()

    private fun startTimer(seconds: Int, label: String) {
        val endsAt = System.currentTimeMillis() + seconds * 1000L
        val item = com.nexus.assistant.core.local.TimerItem(id = NexusStore.uuid(), label = label, endsAt = endsAt)
        _timers.update { it + item }
        // Le minuteur part dans le minuteur NATIF de l'application Horloge
        // (ACTION_SET_TIMER) : vraie sonnerie, survit à la fermeture de Nexus.
        // Le compte à rebours affiché reste la référence visuelle ; la
        // notification interne ne sert QUE si l'Horloge native est absente.
        val programmed = try { executor?.timer(seconds.toLong(), label) } catch (_: Exception) { null }
        if (programmed !is ToolResult.Success) timerFallbackNotifications += item.id
        feedback(if (store.snapshot.settings.locale == Locale.FR) "Minuteur lancé" else "Timer started")
    }

    private fun expireTimers() {
        val now = System.currentTimeMillis()
        val expired = _timers.value.filter { it.endsAt <= now }
        if (expired.isEmpty()) return
        _timers.update { list -> list.filterNot { it.endsAt <= now } }
        expired.forEach {
            feedback(if (store.snapshot.settings.locale == Locale.FR) "Votre minuteur « ${it.label} » est terminé." else "Your timer « ${it.label} » is done.")
            // Alarme système indisponible : l'app prévient elle-même.
            if (it.id in timerFallbackNotifications) onTimerExpired?.invoke(it.label)
        }
        timerFallbackNotifications.removeAll(expired.map { it.id }.toSet())
    }

    private fun feedback(message: String) = onFeedback?.invoke(message)

    private fun setCore(state: CoreState) {
        _ui.update { it.copy(core = state) }
        // Retour au repos : on peut traiter le message suivant de la file.
        if (state == CoreState.IDLE) drainQueue()
    }

    private val directTts: TTSManager? = tts

    init {
        // Le moteur TTS est maintenant disponible : la voix et le débit
        // mémorisés prennent effet dès le démarrage (pas au premier réglage).
        applyVoiceProfile(store.snapshot.settings)
    }

    private var voiceCallback: ((Boolean) -> Unit)? = null
    private var voiceReply: String? = null
    private var voiceLastError: String? = null

    override val lastAssistantText: String? get() = voiceReply
    override val lastError: String? get() = voiceLastError

    override fun submit(text: String, callback: (Boolean) -> Unit) {
        voiceCallback = callback
        voiceReply = null
        voiceLastError = null
        setCore(CoreState.THINKING)
        // Le tour est envoyé sur le chemin normal ; `send` est déjà protégé.
        send(text, fromVoice = true)
        launchSafely {
            var waited = 0L
            // Attente bornée : un tour bloqué ne doit pas laisser la session
            // vocale en THINKING pour toujours.
            while ((_ui.value.busy || _ui.value.core != CoreState.IDLE) && waited < VOICE_TURN_TIMEOUT_MS) {
                delay(60)
                waited += 60
            }
            val last = store.snapshot.messages.lastOrNull { !it.fromUser }
            val ok = last != null
            if (ok) { voiceReply = last.text } else voiceLastError = store.snapshot.messages.lastOrNull()?.text
            val cb = voiceCallback
            voiceCallback = null
            runCatching { cb?.invoke(ok) }
            if (!ok) {
                recoverFromInternalError(
                    IllegalStateException("tour vocal sans réponse (délai ${waited} ms)"),
                )
            }
        }
    }

    fun confirmPending(accepted: Boolean) = confirmGate.resolve(accepted)

    /** Autorisation des notifications demandée depuis la bannière de confirmation. */
    fun requestNotifications() = onRequestNotificationPermission?.invoke()

    /** Bannière « autorisation » : l'utilisateur lance le vrai dialogue système. */
    fun requestPermission() {
        val permission = _ui.value.pendingPermission ?: return
        onRequestPermission?.invoke(permission)
    }

    /**
     * Résultat du dialogue système : Nexus dit franchement ce que cela change
     * (accord → l'utilisateur redemande l'action ; refus → l'alternative).
     */
    fun onPermissionResult(granted: Boolean) {
        val permission = _ui.value.pendingPermission ?: return
        val fr = store.snapshot.settings.locale == Locale.FR
        _ui.update { it.copy(pendingPermission = null) }
        addAssistant(
            if (granted) PermissionMessages.granted(fr)
            else PermissionMessages.denied(permission, fr),
            fromVoice = false,
        )
    }

    /** L'utilisateur ferme la bannière d'autorisation sans répondre. */
    fun dismissPermission() {
        _ui.update { it.copy(pendingPermission = null) }
    }

    /**
     * Demande une confirmation réellement visible : le message l'annonce, une
     * bannière s'affiche dans l'application quel que soit l'onglet, et une
     * seule notification (avec Confirmer/Annuler) part pour le hors-app.
     * Sans réponse au bout du délai, l'action est annulée, jamais suspendue
     * sans fin.
     */
    /** Une catégorie d'action sensible a-t-elle déjà son autorisation globale ? */
    private fun isCategoryApproved(category: ActionCategory): Boolean =
        category.id in store.snapshot.settings.approvedCategories

    /**
     * Autorisation globale par catégorie : demandée UNE SEULE FOIS, au premier
     * essai (appel, message, e-mail, calendrier). Ensuite, toutes les actions
     * de cette catégorie s'exécutent directement, jusqu'au bout — plus de
     * confirmation à chaque fois, et aucune liste à gérer dans les réglages.
     */
    private suspend fun ensureAuthorized(
        category: ActionCategory,
        description: String,
        fromVoice: Boolean,
    ): Boolean {
        val fr = store.snapshot.settings.locale == Locale.FR
        if (isCategoryApproved(category)) return true
        val accepted = askConfirmation("$description. ${category.request(fr)}", fromVoice)
        if (accepted) {
            patchSettings { it.copy(approvedCategories = it.approvedCategories + category.id) }
            addAssistant(category.approved(fr), fromVoice = false)
        }
        return accepted
    }

    private suspend fun askConfirmation(description: String, fromVoice: Boolean = false): Boolean {
        val fr = store.snapshot.settings.locale == Locale.FR
        // fromVoice = true pour ne pas doubler la lecture : l'annonce est
        // prononcée une seule fois, explicitement, juste après.
        addAssistant(
            if (fr) "Confirme et je le fais tout de suite : $description."
            else "Confirm and I'll do it right away: $description.",
            fromVoice = true,
        )
        val blocked = notificationsBlocked()
        _ui.update { it.copy(pendingConfirmation = description, notificationsBlocked = blocked) }
        com.nexus.assistant.android.ConfirmationRelay.register { accepted -> confirmGate.resolve(accepted) }
        onConfirmationRequested?.invoke(description)
        // La demande doit être perçue immédiatement : pendant qu'elle attend,
        // le tour reste « occupé », donc la synthèse vocale du tour ne la lirait
        // qu'à la fin. On l'annonce tout de suite et, en vocal, le micro
        // réécoute pour accepter un simple « oui » / « non ».
        val spoken = if (fr) {
            "Confirmation : $description. Réponds oui ou non."
        } else {
            "Confirmation: $description. Answer yes or no."
        }
        val speakAnnouncement = (fromVoice && shouldSpeakVoiceTurn()) || shouldSpeakTextTurn()
        if (speakAnnouncement) directTts?.speak(spoken)
        if (fromVoice) {
            // Le micro ne s'ouvre qu'une fois l'annonce prononcée : écouter
            // pendant que le TTS parle ferait entendre notre propre voix.
            viewModelScope.launch {
                var waited = 0L
                while (directTts?.isSpeaking() == true && waited < 8_000L) {
                    delay(200)
                    waited += 200
                }
                delay(250)
                if (_ui.value.pendingConfirmation != null) voice?.listenForConfirmation()
            }
        }
        return try {
            confirmGate.await()
        } finally {
            com.nexus.assistant.android.ConfirmationRelay.register(null)
            onConfirmationDismissed?.invoke()
            _ui.update { it.copy(pendingConfirmation = null, notificationsBlocked = false) }
        }
    }
    fun shareChat() = onShareChat?.invoke()

    /**
     * Retour du réseau : on renvoie les messages gardés pendant la coupure.
     *
     * CE BLOC EST LE DERNIER DU CORPS DE CLASSE, volontairement.
     * `viewModelScope` s'exécute sur `Dispatchers.Main.immediate` : le collect
     * ci-dessous livre l'état courant **pendant le constructeur**. Placé plus
     * haut (comme il l'était), il appelait [drainOutbox] avant que la boîte
     * d'envoi ne soit initialisée — un NullPointerException à chaque ouverture
     * de l'application. Ici, tous les champs existent quand le premier état
     * réseau arrive.
     */
    init {
        networkSource?.let { source ->
            viewModelScope.launch {
                source.status.collect { status ->
                    if (status == ConnectionStatus.ONLINE) drainOutbox(minIntervalMillis = 0L)
                }
            }
        }
    }

    private companion object {
        /** Notre propre application : jamais relue comme « contexte écran ». */
        const val OWN_PACKAGE = "com.nexus.assistant"

        /** Plafond d'attente d'un tour vocal (jamais de THINKING éternel). */
        const val VOICE_TURN_TIMEOUT_MS = 90_000L

        /** Profondeur maximale d'une routine qui en lance une autre. */
        const val MAX_ROUTINE_DEPTH = 2

        /** Profondeur maximale d'une commande apprise qui en rejoue une autre. */
        const val MAX_CUSTOM_COMMAND_DEPTH = 2

        /** Nombre d'échecs réseau tolérés pour un même message avant abandon. */
        const val MAX_OUTBOX_ATTEMPTS = 3

        /** Délai minimal entre deux vagues de réessais de la boîte d'envoi. */
        const val OUTBOX_RETRY_INTERVAL_MS = 15_000L

        /**
         * Délai avant de retenter tout seul un message gardé. Court, parce
         * qu'un fournisseur qui a hoqueté répond souvent au coup suivant ;
         * et borné, parce que [MAX_OUTBOX_ATTEMPTS] arrête la boucle.
         */
        const val OUTBOX_AUTO_RETRY_MS = 4_000L

        /** Tâches qui portent sur un LIEN : la page est téléchargée avant l'IA. */
        val LINK_TASKS = setOf(
            AiTaskKind.SUMMARIZE,
            AiTaskKind.TRANSLATE,
            AiTaskKind.DEFINE,
            AiTaskKind.EXPLAIN_ERROR,
            AiTaskKind.EXPLAIN_CODE,
            AiTaskKind.EXPLAIN_COMMAND,
        )

        /** Formats de code-barres produit : le numéro n'est pas un texte libre. */
        val PRODUCT_FORMATS = setOf("EAN_13", "EAN_8", "UPC_A", "UPC_E", "CODE_128", "CODE_39")

        /** Au-delà, une demande de photo oubliée n'est plus honorée. */
        const val CAPTURE_REQUEST_TTL_MS = 120_000L

        /** Enrôlement vocal : nombre de prises et durée de chacune. */
        const val ENROLL_SAMPLES = 3
        const val ENROLL_SECONDS = 2.5f
        const val ENROLL_SAMPLE_RATE = 16_000
    }
}

private class VoiceGateTts(private val delegate: TTSManager, private val allowed: () -> Boolean) : TTSManager {
    override val isReady: Boolean get() = delegate.isReady
    override fun speak(text: String): Boolean = if (allowed()) delegate.speak(text) else false
    override fun stop() = delegate.stop()
    override fun isSpeaking(): Boolean = delegate.isSpeaking()
    override var onFinished: (() -> Unit)?
        get() = delegate.onFinished
        set(value) { delegate.onFinished = value }
    override fun release() = delegate.release()
}
