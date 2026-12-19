package com.nexus.assistant.voice

import com.nexus.assistant.core.local.VoiceSessionMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Orchestrateur de la session vocale : branché sur le [VoiceChatBridge] (lui-même
 * branché sur le ChatViewModel existant), il ne connaît ni Gemini ni NexusBrain —
 * la voix emprunte exactement le chemin du texte.
 *
 * Deux modes, avec des règles distinctes :
 *
 * **Silence intelligent** ([VoiceSessionMode.SMART_SILENCE]) — une question, une
 * réponse : le tour se conclut sur silence, la réponse est lue, puis Nexus rend
 * la main.
 *
 * **Appel continu** ([VoiceSessionMode.CONTINUOUS_CALL]) — le vrai mode appel :
 *  - le micro ne se ferme jamais tout seul, ni sur un silence, ni après un
 *    échec récupérable du moteur : **seul l'utilisateur arrête** (bouton STOP,
 *    bascule du mode, ou mot d'arrêt) ;
 *  - l'écoute reprend immédiatement après la réponse parlée (délai minimal,
 *    pas de pause de politesse) ;
 *  - pendant que Nexus parle, [BargeInMonitor] garde le micro ouvert et coupe
 *    la synthèse dès qu'une voix humaine est détectée ; le mot « stop » est
 *    reconnu comme un ordre d'arrêt de la voix, jamais comme un message ;
 *  - un silence n'est **jamais** une raison de sortir du mode : l'écoute
 *    redémarre, avec un ralentissement progressif pour ne pas marteler le
 *    moteur ;
 *  - un garde-fou relance le moteur si l'écoute n'a jamais démarré
 *    effectivement (l'ancienne boucle « écoute qui s'active et se désactive
 *    sans rien entendre »).
 *
 * Machine à états (aucun état ne peut rester bloqué) :
 *   IDLE → LISTENING → (FinalResult) → THINKING (ChatViewModel) → SPEAKING → IDLE
 *   LISTENING → ERROR → IDLE   (erreur STT fatale : permission, moteur absent)
 *   THINKING → ERROR → IDLE    (échec IA : remonté par le bridge)
 *   SPEAKING → IDLE            (fin TTS, erreur TTS ou interruption)
 *   SPEAKING → LISTENING       (interruption vocale ou mot d'arrêt)
 *
 * Concurrence : un seul traitement à la fois ; startListening pendant une
 * session active arrête proprement la précédente (TTS stop, STT cancel).
 */
class VoiceSession(
    private val speechEngine: SpeechEngine,
    private val tts: TTSManager,
    private val bridge: VoiceChatBridge,
    /**
     * Surveillance du micro pendant la synthèse : dès que l'utilisateur
     * reprend la parole, Nexus se tait et écoute (interruption vocale).
     * [NoBargeInMonitor] = pas d'interruption vocale (appareil sans micro).
     */
    private val bargeIn: BargeInMonitor = NoBargeInMonitor,
    /** Horloge injectable : les tests pilotent le temps frame par frame. */
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * Prévient l'hôte (l'application) que la conversation continue vient de
     * s'ouvrir ou de se fermer : c'est ce qui démarre / arrête le service
     * premier plan « microphone » ([VoiceCallService]). Aucune dépendance
     * Android ici : les tests passent un simple lambda.
     */
    private val onCallActive: (Boolean) -> Unit = {},
    /** Règles du mode appel (délais, mots d'arrêt) — injectables en test. */
    private val policy: CallModePolicy = CallModePolicy(),
    /**
     * Erreur interne inattendue de la voix : l'application branche ici
     * l'écriture du journal, pour que la cause soit lisible après coup.
     */
    private val onInternalError: ((Throwable) -> Unit)? = null,
    /**
     * Filtrage par la voix de l'utilisateur (Partie 7). [voiceGateEnabled]
     * reflète le réglage ; [voiceProfile] fournit l'empreinte enregistrée.
     * Par défaut, le filtre est inactif : les tests et les appareils sans
     * enrôlement gardent exactement l'ancien comportement.
     */
    private val voiceGateEnabled: () -> Boolean = { false },
    private val voiceProfile: () -> com.nexus.assistant.core.local.VoiceProfile? = { null },
) {

    /**
     * Conversation continue activée (comme un appel téléphonique) : le micro
     * reste ouvert, y compris pendant que Nexus parle, jusqu'à l'arrêt
     * explicite de l'utilisateur.
     */
    private val _conversation = kotlinx.coroutines.flow.MutableStateFlow(false)
    val conversation: kotlinx.coroutines.flow.StateFlow<Boolean> = _conversation

    /** Portée des temporisations vocales (annulée à la libération). */
    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate,
    )

    /** Pauses silencieuses consécutives : sert au ralentissement des relances. */
    private var silentTurns: Int = 0

    /** Échecs consécutifs du moteur STT : même rôle (jamais de boucle serrée). */
    private var listenFailures: Int = 0

    /** Relance programmée de l'écoute (une seule à la fois). */
    private var restartJob: Job? = null

    /** Garde-fou : l'écoute demandée a-t-elle réellement démarré ? */
    private var startWatchdog: Job? = null

    /** État courant exposé à l'UI. */
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(VoiceState.IDLE)
    val state: kotlinx.coroutines.flow.StateFlow<VoiceState> = _state

    /** Dernier texte partiel reconnu (affichage vivant, jamais historisé). */
    private val _partial = kotlinx.coroutines.flow.MutableStateFlow("")
    val partial: kotlinx.coroutines.flow.StateFlow<String> = _partial

    /** Message d'erreur lisible (null si aucun). */
    private val _error = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val error: kotlinx.coroutines.flow.StateFlow<String?> = _error

    /** Niveau micro normalisé 0..1 (dernier RMS reçu) : pilote l'orbe. */
    private val _level = kotlinx.coroutines.flow.MutableStateFlow(0f)
    val level: kotlinx.coroutines.flow.StateFlow<Float> = _level

    /** true entre FinalResult et l'émission de la réponse (protège de la double écoute). */
    private var processing: Boolean = false

    /** true si le micro est actuellement surveillé pour interrompre la voix. */
    private var bargeInActive: Boolean = false

    /**
     * Fin de tour détectée localement (« silence intelligent ») : l'écoute se
     * conclut toute seule dès que l'utilisateur se tait, sans bouton à toucher.
     * Le seuil de silence dépend du mode (vif en appel continu).
     */
    private var endDetector: SpeechEndDetector = SpeechEndDetector.forMode(VoiceSessionMode.SMART_SILENCE)

    /** true quand la fin du tour a été demandée sur silence (voir [onVoiceEvent]). */
    private var turnEndPending: Boolean = false

    /** Texte partiel au moment de la demande de fin : jamais perdu. */
    private var pendingPartial: String = ""

    /** Mode d'écoute courant, déduit de l'état réel de la conversation. */
    private val sessionMode: VoiceSessionMode
        get() = if (_conversation.value) VoiceSessionMode.CONTINUOUS_CALL else VoiceSessionMode.SMART_SILENCE

    init {
        // Fin de lecture routée par le système d'événements (une seule place
        // gère SPEAKING → IDLE) : fin naturelle comme arrêt manuel.
        tts.onFinished = {
            safeEvent(VoiceEvent.TtsFinished)
        }
        // Les événements du moteur arrivent DANS ses propres rappels système :
        // une exception non rattrapée y tuerait le processus. Tout passe donc
        // par un point unique protégé.
        speechEngine.listener = { event -> safeEvent(event) }
    }

    /** Dispatch protégé d'un événement vocal : jamais fatal, toujours journalisé. */
    private fun safeEvent(event: VoiceEvent) {
        try {
            onVoiceEvent(event)
        } catch (e: Throwable) {
            reportInternalError(e)
        }
    }

    /** Démarre (ou reprend) la conversation continue et écoute immédiatement. */
    fun startConversation(): Boolean {
        val already = _conversation.value
        _conversation.value = true
        silentTurns = 0
        listenFailures = 0
        // Le mode appel est signalé une seule fois : l'hôte démarre alors le
        // service premier plan « microphone ».
        if (!already) onCallActive(true)
        if (_state.value == VoiceState.LISTENING) return true
        return startListening()
    }

    /** Interrompt la conversation continue : Nexus redevient à la demande. */
    fun stopConversation() {
        val wasOn = _conversation.value
        _conversation.value = false
        silentTurns = 0
        listenFailures = 0
        restartJob?.cancel()
        restartJob = null
        startWatchdog?.cancel()
        startWatchdog = null
        stopBargeIn()
        if (_state.value == VoiceState.LISTENING) speechEngine.stopListening()
        if (wasOn) onCallActive(false)
    }

    /**
     * Démarre une session d'écoute. Interrompt proprement toute session en cours
     * (TTS en lecture → arrêt ; écoute déjà active → no-op).
     * Retourne false avec un message utilisateur si le micro est refusé ou
     * le moteur indisponible — l'application reste utilisable en texte.
     */
    fun startListening(): Boolean {
        _error.value = null

        // Jamais parler et écouter en même temps : le micro doit être libre
        // pour la reconnaissance, donc la surveillance d'interruption s'arrête.
        stopBargeIn()

        // Interruption : Nexus parle → couper la voix avant d'écouter.
        if (_state.value == VoiceState.SPEAKING) tts.stop()

        when {
            !speechEngine.hasMicrophonePermission -> {
                fail("Le microphone n'est pas autorisé.")
                return false
            }
            !speechEngine.isAvailable -> {
                fail("La reconnaissance vocale est indisponible.")
                return false
            }
            _state.value == VoiceState.LISTENING -> return true // déjà en écoute
            processing -> return false // réponse en préparation : pas de double session
        }

        _partial.value = ""
        speechEngine.startListening()
        armStartWatchdog()
        return true
    }

    /**
     * Réécoute aussitôt pour une réponse courte (« oui » / « non ») pendant
     * que le tour attend une confirmation. Le verrou « réponse en préparation »
     * est volontairement ignoré : c'est ce même tour qui attend, donc le
     * prochain résultat final sera intercepté comme une réponse — envoyé au
     * cerveau par le chemin normal, qui reconnaît oui/non.
     */
    fun listenForConfirmation() {
        if (_state.value == VoiceState.LISTENING) return // déjà à l'écoute
        if (!speechEngine.hasMicrophonePermission) return
        if (!speechEngine.isAvailable) return
        _partial.value = ""
        speechEngine.startListening()
        armStartWatchdog()
    }

    /** Arrêt manuel de l'écoute (l'utilisateur a appuyé pour couper le micro). */
    fun stopListening() {
        if (_state.value == VoiceState.LISTENING) {
            speechEngine.stopListening() // ListeningStopped ramènera à IDLE
        }
    }

    /** Arrête la lecture TTS en cours (retour IDLE via le callback TTS). */
    fun stopSpeaking() {
        stopBargeIn()
        if (_state.value == VoiceState.SPEAKING) tts.stop()
    }

    /** Permission refusée côté UI : message clair, état stable, jamais de boucle de demande. */
    fun onMicrophoneDenied() {
        fail("Le microphone n'est pas autorisé. Autorise-le dans les réglages pour parler à Nexus.")
    }

    /** Annulation totale : STT + TTS + état, sans événements résiduels. */
    fun cancel() {
        val wasOn = _conversation.value
        _conversation.value = false
        stopBargeIn()
        restartJob?.cancel()
        restartJob = null
        startWatchdog?.cancel()
        startWatchdog = null
        speechEngine.cancelListening()
        tts.stop()
        processing = false
        silentTurns = 0
        listenFailures = 0
        turnEndPending = false
        pendingPartial = ""
        endDetector.reset()
        _partial.value = ""
        _level.value = 0f
        _state.value = VoiceState.IDLE
        if (wasOn) onCallActive(false)
    }

    /** À appeler à la destruction du ViewModel : aucune fuite de ressources. */
    fun release() {
        speechEngine.listener = null
        tts.onFinished = null
        cancel()
        scope.cancel()
        bargeIn.dispose()
        tts.release()
        speechEngine.dispose()
    }

    // --- Événements du moteur STT ------------------------------------------

    private fun onVoiceEvent(event: VoiceEvent) {
        when (event) {
            is VoiceEvent.ListeningStarted -> {
                _error.value = null
                listenFailures = 0
                startWatchdog?.cancel()
                startWatchdog = null
                // Nouveau tour : le détecteur de fin repart de zéro, dans le
                // mode réellement en cours (silence intelligent ou appel
                // continu : le silence toléré n'est pas le même).
                endDetector = SpeechEndDetector.forMode(sessionMode)
                endDetector.start(clock())
                turnEndPending = false
                pendingPartial = ""
                if (!processing) _state.value = VoiceState.LISTENING
            }

            is VoiceEvent.PartialResult -> {
                _partial.value = event.text
            }

            is VoiceEvent.FinalResult -> {
                _partial.value = ""
                _level.value = 0f
                endDetector.reset()
                turnEndPending = false
                pendingPartial = ""
                // Un résultat final signifie que la session de reconnaissance
                // est close : on ne reste pas « en écoute » alors que plus rien
                // n'écoute (c'était la boucle qui clignotait sans entendre).
                if (_state.value == VoiceState.LISTENING) _state.value = VoiceState.IDLE
                val text = event.text.trim()
                if (text.isEmpty()) {
                    // Silence ou reconnaissance vide : pas de message fantôme.
                    _state.value = VoiceState.IDLE
                    _error.value = "Je n'ai pas compris."
                    onSilentTurn()
                    return
                }
                // Mot d'arrêt : il coupe la voix et rend la parole à
                // l'utilisateur. Jamais envoyé à l'IA, jamais transformé en
                // message dans la conversation.
                if (policy.isStopCommand(text)) {
                    stopSpeaking()
                    _error.value = null
                    if (_conversation.value) scheduleRestart(announceNothingHeard = false)
                    else _state.value = VoiceState.IDLE
                    return
                }
                submitTurn(text)
            }

            is VoiceEvent.SttError -> {
                processing = false
                turnEndPending = false
                pendingPartial = ""
                if (event.noSpeech) {
                    _error.value = event.userMessage
                    _state.value = VoiceState.IDLE
                    onSilentTurn()
                    return
                }
                // Erreur récupérable (moteur occupé, audio, réseau) : en mode
                // appel, la conversation continue — on relance, de plus en
                // plus doucement, au lieu de tout arrêter.
                if (_conversation.value && !policy.isFatal(event.userMessage)) {
                    _error.value = event.userMessage
                    _state.value = VoiceState.IDLE
                    listenFailures++
                    scheduleRestart(announceNothingHeard = false)
                    return
                }
                fail(event.userMessage)
                endConversation(null)
            }

            is VoiceEvent.ListeningStopped -> {
                // Le micro vient d'être libéré : plus aucun niveau à mesurer.
                // Le tour en cours (s'il a été conclu sur silence) reste en
                // attente : c'est la fenêtre de grâce qui le règle, avec le
                // texte partiel déjà mis de côté — la parole entendue ne se
                // perd pas si le moteur ne rend jamais de résultat final.
                endDetector.reset()
                _partial.value = ""
                _level.value = 0f
                if (_state.value == VoiceState.LISTENING) _state.value = VoiceState.IDLE
                // En appel continu, le moteur qui rend la main sans résultat
                // ne doit pas laisser le micro fermé : on relance — sauf si le
                // tour est déjà en cours de conclusion (fenêtre de grâce), auquel
                // cas c'est cette conclusion qui relancera l'écoute.
                if (_conversation.value && !processing && !turnEndPending) {
                    scheduleRestart(announceNothingHeard = false)
                }
            }

            is VoiceEvent.TtsFinished -> {
                stopBargeIn()
                if (_state.value == VoiceState.SPEAKING) {
                    _state.value = VoiceState.IDLE
                    onSpeakingEnded()
                }
            }

            is VoiceEvent.TtsError -> {
                // La réponse reste visible dans la conversation ; la voix échoue
                // sans casser le flux : retour IDLE.
                stopBargeIn()
                _error.value = event.userMessage
                if (_state.value == VoiceState.SPEAKING) {
                    _state.value = VoiceState.IDLE
                    onSpeakingEnded()
                }
            }

            is VoiceEvent.RmsLevel -> {
                val level = event.level.coerceIn(0f, 1f)
                // Volume micro : uniquement pendant l'écoute, remis à zéro ensuite.
                val listening = _state.value == VoiceState.LISTENING
                _level.value = if (listening) level else 0f

                // Silence intelligent : l'utilisateur s'est tu → on demande au
                // moteur de conclure le tour (résultat final) au lieu de laisser
                // le micro ouvert. En mode appel, se taire n'est pas une fin de
                // conversation : seul le silence du TOUR est concerné.
                if (listening && !turnEndPending && endDetector.update(level, clock())) {
                    concludeTurnOnSilence()
                }
            }
        }
    }

    /**
     * Silence détecté pendant un tour : l'utilisateur a fini de parler.
     *
     * On demande d'abord au moteur de reconnaissance de conclure (il rend alors
     * un résultat final propre : c'est le chemin normal). S'il reste muet — le
     * cas qui laissait auparavant le micro ouvert pour toujours, l'orbe tournant
     * dans le vide — la session conclut elle-même après une courte fenêtre de
     * grâce : le texte partiel déjà entendu est envoyé, sinon le tour silencieux
     * est traité comme tel (relance en appel continu, main rendue sinon).
     */
    private fun concludeTurnOnSilence() {
        turnEndPending = true
        pendingPartial = _partial.value.trim()
        speechEngine.stopListening()
        if (!turnEndPending) return // le moteur a déjà conclu (résultat final reçu)
        scope.launch {
            delay(CONCLUDE_GRACE_MS)
            if (!turnEndPending || processing) return@launch
            turnEndPending = false
            val text = pendingPartial
            pendingPartial = ""
            if (_state.value == VoiceState.LISTENING) _state.value = VoiceState.IDLE
            if (text.isNotEmpty()) {
                submitTurn(text)
            } else {
                _error.value = "Je n'ai rien entendu."
                onSilentTurn()
            }
        }
    }

    /**
     * Envoie un tour reconnu au cerveau — chemin unique, exactement celui d'une
     * frappe au clavier. Utilisé par le résultat final du moteur STT comme par
     * le silence intelligent (texte partiel déjà entendu).
     */
    private fun submitTurn(text: String) {
        if (processing) return
        silentTurns = 0
        listenFailures = 0
        processing = true
        _state.value = VoiceState.THINKING
        // Le pont est appelé DEPUIS le rappel du moteur de reconnaissance :
        // une exception interne y fermait auparavant l'application en plein
        // milieu d'une phrase. Elle est désormais journalisée et la session
        // revient proprement au repos.
        val sent = try {
            bridge.submit(text) { success -> onTurnResult(success) }
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            reportInternalError(e)
            false
        }
        if (!sent) {
            processing = false
            _error.value = "Je n'ai pas pu traiter cette phrase. Réessaie."
            _state.value = VoiceState.IDLE
            if (_conversation.value) scheduleRestart(announceNothingHeard = false)
        }
    }

    /** Résultat d'un tour envoyé au cerveau (succès, échec, ou lecture). */
    private fun onTurnResult(success: Boolean) {
        processing = false
        if (success) {
            val spoken = bridge.lastAssistantText
            if (spoken != null) {
                _state.value = VoiceState.SPEAKING
                val started = try {
                    tts.speak(spoken)
                    tts.isSpeaking()
                } catch (e: Throwable) {
                    reportInternalError(e)
                    false
                }
                // Si le TTS est indisponible, on ne reste pas en SPEAKING.
                if (!started) {
                    _state.value = VoiceState.IDLE
                    onSpeakingEnded()
                } else {
                    startBargeIn()
                }
            } else {
                _state.value = VoiceState.IDLE
                onSpeakingEnded()
            }
        } else {
            // Échec IA (réseau, quota...) : message déjà affiché dans la
            // conversation par le ViewModel.
            _state.value = VoiceState.ERROR
            _error.value = bridge.lastError ?: "Une erreur est survenue. Réessaie."
            _state.value = VoiceState.IDLE
            // En conversation continue, on ne coupe pas la conversation :
            // l'utilisateur peut reformuler tout de suite.
            if (_conversation.value) {
                scheduleRestart(announceNothingHeard = false)
            }
        }
    }

    /** Erreur interne : consignée dans le journal de plantage, jamais fatale. */
    private fun reportInternalError(error: Throwable) {
        runCatching {
            com.nexus.assistant.CrashLog.mark(
                "voix : ${error::class.java.simpleName}: ${error.message}",
            )
        }
        runCatching { onInternalError?.invoke(error) }
    }

    private fun fail(message: String) {
        _error.value = message
        _state.value = VoiceState.ERROR
        _state.value = VoiceState.IDLE
    }

    // --- Interruption vocale (barge-in) ------------------------------------

    /**
     * Surveille le micro pendant que Nexus parle. Désactivé si le micro n'est
     * pas autorisé ou si l'appareil ne sait pas surveiller : dans ce cas, il
     * reste toujours le bouton STOP et le bouton micro.
     */
    private fun startBargeIn() {
        if (!bargeIn.isAvailable) return
        if (!speechEngine.hasMicrophonePermission) return
        // Le moniteur sait que la lecture est en cours : son seuil adaptatif
        // s'élève pour ne pas confondre la voix de Nexus avec l'utilisateur.
        bargeIn.setPlaybackActive(true)
        bargeInActive = true
        // L'empreinte vocale de la personne qui parle est transmise quand le
        // filtrage par la voix est activé : une autre voix n'interrompt plus
        // Nexus (Partie 7). Sans profil enregistré, le filtre laisse passer.
        bargeIn.start { features -> onUserStartedSpeaking(features) }
    }

    private fun stopBargeIn() {
        if (bargeInActive) bargeIn.setPlaybackActive(false)
        bargeInActive = false
        bargeIn.stop()
    }

    /**
     * L'utilisateur a repris la parole pendant la réponse : Nexus se tait
     * immédiatement et écoute — jamais parler et écouter en même temps.
     * Appelé sur le thread principal par le moniteur.
     */
    private fun onUserStartedSpeaking(features: VoiceGate.Features? = null) {
        if (_state.value != VoiceState.SPEAKING) {
            // Voix détectée hors lecture : rien à interrompre, mais le micro
            // de surveillance est bien libéré (le seuil redevient normal).
            stopBargeIn()
            return
        }

        // Filtrage par la voix (Partie 7) : quand il est activé et qu'un profil
        // existe, une voix qui ne correspond pas n'interrompt PAS Nexus. Le
        // verdict est calculé sur l'audio réel de l'interruption ; sans audio
        // exploitable ou sans profil, Nexus laisse passer (jamais de blocage
        // silencieux).
        if (voiceGateEnabled()) {
            val verdict = VoiceGate.check(voiceProfile(), features)
            if (!verdict.sameSpeaker) {
                stopBargeIn()
                _error.value = "Voix non reconnue : je continue la réponse."
                // Le micro de surveillance est relâché : la lecture reprend
                // normalement, sans couper la phrase de Nexus.
                return
            }
        }
        // Libère le micro de surveillance avant de relancer la reconnaissance
        // (un seul propriétaire du micro à la fois sur Android).
        stopBargeIn()
        // tts.stop() route l'événement de fin, ce qui libère l'état.
        tts.stop()
        if (_state.value == VoiceState.SPEAKING) _state.value = VoiceState.IDLE
        _partial.value = ""
        startListening()
    }

    /** Fin d'une réponse parlée : en conversation continue, on réécoute aussitôt. */
    private fun onSpeakingEnded() {
        if (!_conversation.value) return
        scheduleRestart(announceNothingHeard = false)
    }

    /**
     * Relance l'écoute. Le délai est minimal en mode appel (le micro reste
     * « ouvert » au sens de la conversation) et s'allonge progressivement
     * après des échecs répétés — jamais de boucle serrée, jamais d'arrêt.
     */
    private fun scheduleRestart(announceNothingHeard: Boolean) {
        if (!_conversation.value) return
        if (processing) return
        if (restartJob?.isActive == true) return
        val delayMillis = policy.retryDelay(maxOf(silentTurns, listenFailures))
        restartJob = scope.launch {
            delay(delayMillis)
            restartJob = null
            if (!_conversation.value || processing) return@launch
            if (_state.value == VoiceState.LISTENING) return@launch
            if (announceNothingHeard) _error.value = "Je n'ai rien entendu."
            startListening()
        }
    }

    /**
     * Tour silencieux (rien reconnu).
     *
     * En mode appel continu, c'est un événement normal : on réécoute, sans
     * jamais quitter la conversation (le silence n'est pas un ordre). En mode
     * silence intelligent, on rend la main après une relance.
     */
    private fun onSilentTurn() {
        if (!_conversation.value) return
        silentTurns++
        scheduleRestart(announceNothingHeard = true)
    }

    /**
     * Garde-fou de démarrage : si le moteur n'a pas signalé qu'il écoute
     * réellement au bout de [LISTEN_START_TIMEOUT_MS], on le relance. C'est le
     * correctif de la boucle « l'écoute s'active et se désactive sans rien
     * entendre » (moteur occupé qui ne rend jamais la main).
     */
    private fun armStartWatchdog() {
        startWatchdog?.cancel()
        startWatchdog = scope.launch {
            delay(LISTEN_START_TIMEOUT_MS)
            startWatchdog = null
            if (_state.value != VoiceState.LISTENING) {
                // Aucun ListeningStarted reçu : le moteur est muet.
                if (_conversation.value && !processing) {
                    listenFailures++
                    speechEngine.cancelListening()
                    _state.value = VoiceState.IDLE
                    scheduleRestart(announceNothingHeard = false)
                }
            }
        }
    }

    /** Sort de la conversation continue avec un message optionnel. */
    private fun endConversation(message: String?) {
        val wasOn = _conversation.value
        _conversation.value = false
        silentTurns = 0
        listenFailures = 0
        restartJob?.cancel()
        restartJob = null
        stopBargeIn()
        if (message != null) _error.value = message
        if (wasOn) onCallActive(false)
    }

    private companion object {
        /**
         * Fenêtre de grâce après une conclusion sur silence : le résultat final
         * du moteur arrive normalement en quelques dizaines de millisecondes ;
         * au-delà, la session conclut elle-même avec ce qu'elle a entendu.
         */
        const val CONCLUDE_GRACE_MS = 900L

        /**
         * Délai maximal laissé au moteur pour signaler son démarrage effectif
         * avant d'être relancé (moteur occupé qui ne rend jamais la main).
         */
        const val LISTEN_START_TIMEOUT_MS = 2_500L
    }
}
