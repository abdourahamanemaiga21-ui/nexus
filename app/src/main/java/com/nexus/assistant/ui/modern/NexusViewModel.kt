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
import com.nexus.assistant.android.NetworkStatusSource
import com.nexus.assistant.core.ToolResult
import com.nexus.assistant.core.agent.ActionCategory
import com.nexus.assistant.core.agent.ActionDirectives
import com.nexus.assistant.core.agent.AgentPlanParser
import com.nexus.assistant.core.agent.AgentRunner
import com.nexus.assistant.core.agent.AiDirective
import com.nexus.assistant.core.agent.ConfirmationGate
import com.nexus.assistant.core.tools.ActionParsers
import com.nexus.assistant.core.tools.PermissionMessages
import com.nexus.assistant.core.local.ChatLine
import com.nexus.assistant.core.local.ClientAction
import com.nexus.assistant.core.local.CoreState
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
import com.nexus.assistant.core.vision.ScreenGateway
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    tts: TTSManager? = null,
    speechEngine: SpeechEngine? = null,
    /** Source d'état réseau (écran vocal). Null → considéré en ligne (tests). */
    private val networkSource: NetworkStatusSource? = null,
    /** Surveillance du micro pendant la synthèse (interruption vocale). */
    bargeIn: com.nexus.assistant.voice.BargeInMonitor = com.nexus.assistant.voice.NoBargeInMonitor,
    /** Une clé du fournisseur IA est-elle configurée ? (pastille verte). */
    private val aiConfigured: () -> Boolean = { false },
) : ViewModel(), VoiceChatBridge {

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
    ) {
        val lastMessage: ChatLine? get() = messages.lastOrNull()
    }

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val _timers = MutableStateFlow<List<com.nexus.assistant.core.local.TimerItem>>(emptyList())
    val timers: StateFlow<List<com.nexus.assistant.core.local.TimerItem>> = _timers.asStateFlow()

    val voice: VoiceSession? = speechEngine?.let { engine ->
        tts?.let { manager ->
            VoiceSession(engine, VoiceGateTts(manager) { shouldSpeakVoiceTurn() }, this, bargeIn)
        }
    }

    val voiceState: StateFlow<VoiceState> = voice?.state ?: MutableStateFlow(VoiceState.IDLE)
    val voicePartial: StateFlow<String> = voice?.partial ?: MutableStateFlow("")
    val voiceError: StateFlow<String?> = voice?.error ?: MutableStateFlow(null)

    /** Niveau micro 0..1 (RMS STT) : fait respirer l'orbe de l'écran vocal. */
    val voiceLevel: StateFlow<Float> = voice?.level ?: MutableStateFlow(0f)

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
    private val _aiIssue = MutableStateFlow(AiIssue.NONE)
    val aiIssue: StateFlow<AiIssue> = _aiIssue.asStateFlow()

    /**
     * Résultat du dernier test de clé/modèle lancé depuis les réglages, par
     * moteur. Un test est un VRAI appel au fournisseur : il dit si la clé est
     * valide, quel modèle a réellement répondu, ou pourquoi ça échoue.
     */
    private val _aiTests = MutableStateFlow<Map<String, ProbeState>>(emptyMap())
    val aiTests: StateFlow<Map<String, ProbeState>> = _aiTests.asStateFlow()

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

    /** Enregistre la clé d'un moteur (chiffrée). False si le stockage refuse. */
    fun saveAiKey(engineId: String, apiKey: String): Boolean {
        val saved = engines?.saveKey(engineId, apiKey) ?: false
        if (saved) {
            rebuildAi()
            feedback(if (store.snapshot.settings.locale == Locale.FR) "Clé enregistrée" else "Key saved")
        }
        return saved
    }

    fun clearAiKey(engineId: String) {
        engines?.clearKey(engineId)
        rebuildAi()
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
     * Enregistre l'issue RÉELLE d'un appel IA : cause précise + santé
     * constatée. Point unique de vérité, pour que l'écran vocal et les
     * réglages ne racontent jamais deux versions différentes du même échec.
     */
    private fun recordAiOutcome(result: AiResult) {
        when (result) {
            is AiResult.Success -> {
                _aiHealth.value = if (result.reply.usedFallback) AiHealth.DEGRADED else AiHealth.OK
                _aiIssue.value = AiIssue.NONE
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
        lastOutboxAttempt = 0L
        _ui.update { it.copy(busy = false, core = CoreState.IDLE, pending = 0) }
    }

    /** Personnalisation de l'orbe : style (registre ui/orb) + teinte + mode dynamique. */
    fun setOrbStyle(style: Int) =
        patchSettings { it.copy(orbStyle = style.coerceIn(0, OrbStyles.lastIndex)) }
    fun setOrbTheme(theme: Int) = patchSettings { it.copy(orbTheme = theme.coerceIn(0, OrbPalettes.lastIndex)) }
    fun setOrbDynamic(enabled: Boolean) = patchSettings { it.copy(orbDynamic = enabled) }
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
                    viewModelScope.launch {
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

    private fun processTurn(turn: PendingTurn) {
        val text = turn.text
        val fromVoice = turn.fromVoice
        val imageBase64 = turn.imageBase64
        val locale = store.snapshot.settings.locale
        val local = if (text.isNotEmpty() && imageBase64 == null) LocalIntentEngine.match(text, locale) else null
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
            is LocalIntent.Alarm -> runTool(fromVoice) { executor?.alarm(local.hour, local.minute) ?: toolUnavailable() }
            is LocalIntent.DeviceSettings -> runTool(fromVoice) { executor?.openSettings(local.key) ?: toolUnavailable() }
            is LocalIntent.CalendarEvent -> runCalendar(local, fromVoice)
            is LocalIntent.ReadScreen -> readScreen(fromVoice)
            is LocalIntent.TapOn -> runScreenAction(fromVoice) { screen?.tapOn(local.label) == true }
            is LocalIntent.GlobalAction -> runScreenAction(fromVoice) { screen?.globalAction(local.kind) == true }
            is LocalIntent.AgentRun -> runAgent(local.goal, fromVoice)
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
                        executor?.scheduleReminder(at, "Nexus", "Rappel : $text")
                        feedback(if (fr) "Rappel créé" else "Reminder set")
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

    private fun runWeather(location: String, fromVoice: Boolean) {
        setCore(CoreState.THINKING)
        viewModelScope.launch {
            val locale = store.snapshot.settings.locale
            val reply = try {
                val report = WeatherClient.fetch(location)
                WeatherClient.format(report, locale)
            } catch (_: CancellationException) {
                setCore(CoreState.IDLE)
                return@launch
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
        viewModelScope.launch {
            val request = AIRequest(
                userMessage = text,
                history = store.snapshot.messages.takeLast(16).map {
                    AIRequest.Turn(fromUser = it.fromUser, text = it.text)
                },
                nexusStateLabel = CoreState.THINKING.name,
                systemPrompt = NexusPrompts.buildSystemPrompt(
                    locale = if (settings.locale == Locale.FR) "fr" else "en",
                    personality = settings.personality.name.lowercase(),
                    userName = settings.userName,
                    memories = store.snapshot.memories.map { it.fact },
                    nowLocal = nowLabel(),
                    screenContext = screenContextForPrompt(maxChars = 400),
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
                    val shown = cleaned.ifBlank { reply }
                    // Filet d'honnêteté : si le modèle annonce une confirmation
                    // sans marqueur exécutable, aucune demande n'arrivera
                    // jamais — on le dit au lieu de laisser attendre l'utilisateur.
                    val note = com.nexus.assistant.core.agent.ActionDirectives
                        .honestyNote(shown, directives.isNotEmpty(), settings.locale == Locale.FR)
                    addAssistant(if (note == null) shown else "$shown\n$note", fromVoice)
                    if (directives.isNotEmpty()) runAiDirectives(directives, fromVoice)
                    // Un tour réussi peut libérer la boîte d'envoi.
                    drainOutbox()
                }
                is AiResult.Failure -> {
                    val fb = result.error == AIError.MISSING_KEY || result.error == AIError.AUTH
                    if (fb) {
                        addAssistant(
                            if (store.snapshot.settings.locale == Locale.FR)
                                "Ajoute ta clé API dans Réglages pour l'IA en ligne. En attendant, je réponds en local : heure, minuteur, rappels, apps, calcul."
                            else "Add your API key in Settings for online AI. Meanwhile I work locally: time, timers, reminders, apps, math.",
                            fromVoice,
                        )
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
        // Le message d'attente n'est affiché qu'une fois par message.
        if (turn.attempts == 0) {
            val localHint = store.snapshot.settings.smartOffline
            val message = when {
                fr && localHint ->
                    "Connexion à l'IA interrompue. Ton message est gardé et repartira au retour du réseau. " +
                        "En attendant, je réponds en local : heure, minuteur, rappels, apps, calcul."
                fr -> "Connexion à l'IA interrompue. Ton message est gardé : je le réessaie dès que la connexion revient."
                localHint ->
                    "AI connection dropped. Your message is kept and will be sent when the network returns. " +
                        "Meanwhile I work locally: time, timers, reminders, apps, math."
                else -> "AI connection dropped. Your message is kept: I'll retry as soon as the connection returns."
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

    private fun runAgent(goal: String, fromVoice: Boolean) {
        val s = store.snapshot.settings
        val fr = s.locale == Locale.FR
        setCore(CoreState.THINKING)
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val request = AIRequest(
                    userMessage = goal,
                    history = store.snapshot.messages.takeLast(10).map { AIRequest.Turn(fromUser = it.fromUser, text = it.text) },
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
                            confirm = { description ->
                                val key = description.lowercase().substringBefore(' ').trim()
                                if (key.isNotEmpty() && key in approvedThisMission) {
                                    true
                                } else {
                                    val accepted = askConfirmation(description, fromVoice)
                                    if (accepted && key.isNotEmpty()) approvedThisMission += key
                                    accepted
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
                exec?.scheduleReminder(whenMillis, "Nexus", "Rappel : $text") ?: unavailable()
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
        maybeSpeak(cleaned, fromVoice)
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
        viewModelScope.launch {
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
        // Le minuteur est aussi programmé dans Android : la notification de fin
        // arrive même si Nexus est en arrière-plan ou tué. Le compte à rebours
        // affiché reste la référence visuelle.
        val scheduled = try { executor?.scheduleTimer(label, endsAt) } catch (_: Exception) { null }
        if (scheduled !is ToolResult.Success) timerFallbackNotifications += item.id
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
        send(text, fromVoice = true)
        viewModelScope.launch {
            while (_ui.value.busy || _ui.value.core != CoreState.IDLE) delay(60)
            val last = store.snapshot.messages.lastOrNull { !it.fromUser }
            val ok = last != null
            if (ok) { voiceReply = last.text } else voiceLastError = store.snapshot.messages.lastOrNull()?.text
            val cb = voiceCallback
            voiceCallback = null
            cb?.invoke(ok)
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
        /** Nombre d'échecs réseau tolérés pour un même message avant abandon. */
        const val MAX_OUTBOX_ATTEMPTS = 3

        /** Délai minimal entre deux vagues de réessais de la boîte d'envoi. */
        const val OUTBOX_RETRY_INTERVAL_MS = 15_000L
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
