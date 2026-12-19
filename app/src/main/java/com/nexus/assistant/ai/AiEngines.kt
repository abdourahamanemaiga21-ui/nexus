package com.nexus.assistant.ai

/**
 * État d'un test de clé/modèle lancé depuis les réglages.
 *
 * Le test est un VRAI appel au fournisseur choisi : il distingue donc
 * « clé enregistrée » de « clé valide » et « modèle accessible », ce qu'une
 * simple liste déroulante ne peut pas faire.
 */
sealed interface ProbeState {
    /** Test en cours : un appel réseau réel est parti vers ce moteur. */
    data object Running : ProbeState

    /** Test terminé : soit ça marche ([ok]), soit on connaît la cause exacte. */
    data class Done(val ok: Boolean, val model: String?, val error: AIError?) : ProbeState
}

/**
 * Catalogue des moteurs IA de Nexus et construction de la chaîne d'appel.
 *
 * Neuf moteurs sont branchés : Gemini (protocole dédié), puis huit services
 * au protocole « OpenAI-compatible » (Groq, xAI, OpenAI, OpenRouter, Mistral,
 * DeepSeek, Cerebras, Anthropic) : un seul code pour les huit. Un moteur
 * n'entre dans la chaîne que s'il a une clé enregistrée : un moteur muet ne
 * doit jamais faire échouer la réponse d'un autre.
 *
 * Le moteur choisi par l'utilisateur passe en premier, les autres suivent en
 * secours (bascule rapide d'AIManager). Les photos, elles, partent vers un
 * moteur capable de les lire ([AiRouter]) : ajouter un moteur texte ne doit
 * pas casser l'analyse d'images.
 *
 * Aucune dépendance Android : entièrement testable en JVM.
 */
class AiEngineRegistry(
    private val keys: ApiKeyAdmin,
    private val network: NetworkChecker? = null,
    private val http: HttpExchange? = null,
) {

    /** Un moteur et ses modèles candidats (le premier est le défaut). */
    data class Engine(
        val id: String,
        val label: String,
        val kind: Kind,
        val models: List<String>,
        val supportsVision: Boolean,
        val baseUrl: String? = null,
        /**
         * Température envoyée au service. null = champ omis du corps :
         * Claude 4.7+ refuse toute valeur différente de 1 et répondrait 400.
         */
        val temperature: Double? = 0.7,
    ) {
        enum class Kind { GEMINI, OPENAI_COMPATIBLE }
    }

    /** État affiché dans les réglages. */
    data class Status(
        val id: String,
        val label: String,
        val configured: Boolean,
        val model: String,
        val supportsVision: Boolean,
    )

    val engines: List<Engine> = listOf(
        Engine(
            id = GEMINI,
            label = "Google Gemini",
            kind = Engine.Kind.GEMINI,
            // Repli interne : flash-lite (le plus rapide) puis 3.8-flash.
            models = listOf("gemini-flash-lite-latest", "gemini-3.8-flash"),
            supportsVision = true,
        ),
        Engine(
            id = GROQ,
            label = "Groq (Llama)",
            kind = Engine.Kind.OPENAI_COMPATIBLE,
            baseUrl = "https://api.groq.com/openai/v1",
            // Le service renomme/retire ses modèles : liste de candidats,
            // le premier qui répond est ensuite réutilisé directement.
            models = listOf(
                "openai/gpt-oss-120b",
                "meta-llama/llama-4-scout-17b-16e-instruct",
                "qwen/qwen3-32b",
            ),
            // Les modèles texte par défaut de Groq ne lisent pas les images :
            // les photos restent routées vers Gemini (voir AiRouter).
            supportsVision = false,
        ),
        Engine(
            id = XAI,
            label = "xAI Grok",
            kind = Engine.Kind.OPENAI_COMPATIBLE,
            baseUrl = "https://api.x.ai/v1",
            models = listOf("grok-4", "grok-3-mini"),
            supportsVision = false,
        ),
        Engine(
            id = OPENAI,
            label = "OpenAI",
            kind = Engine.Kind.OPENAI_COMPATIBLE,
            baseUrl = "https://api.openai.com/v1",
            models = listOf("gpt-5-mini", "gpt-4o-mini"),
            supportsVision = true,
        ),
        Engine(
            id = OPENROUTER,
            label = "OpenRouter (400+ modèles)",
            kind = Engine.Kind.OPENAI_COMPATIBLE,
            baseUrl = "https://openrouter.ai/api/v1",
            models = listOf("openai/gpt-4o-mini", "google/gemini-2.5-flash"),
            supportsVision = true,
        ),
        Engine(
            id = MISTRAL,
            label = "Mistral AI",
            kind = Engine.Kind.OPENAI_COMPATIBLE,
            baseUrl = "https://api.mistral.ai/v1",
            models = listOf("mistral-small-latest", "mistral-large-latest"),
            supportsVision = false,
        ),
        Engine(
            id = DEEPSEEK,
            label = "DeepSeek",
            kind = Engine.Kind.OPENAI_COMPATIBLE,
            baseUrl = "https://api.deepseek.com/v1",
            models = listOf("deepseek-chat", "deepseek-reasoner"),
            supportsVision = false,
        ),
        Engine(
            id = CEREBRAS,
            label = "Cerebras (ultra-rapide)",
            kind = Engine.Kind.OPENAI_COMPATIBLE,
            baseUrl = "https://api.cerebras.ai/v1",
            models = listOf("gpt-oss-120b", "qwen-3.8-27b"),
            supportsVision = false,
        ),
        Engine(
            id = ANTHROPIC,
            label = "Anthropic (Claude)",
            kind = Engine.Kind.OPENAI_COMPATIBLE,
            baseUrl = "https://api.anthropic.com/v1",
            models = listOf("claude-sonnet-4-6", "claude-opus-5-5"),
            supportsVision = true,
            // Couche de compatibilité OpenAI : le champ est omis, Claude 4.7+
            // refusant toute température strictement inférieure à 1.
            temperature = null,
        ),
    )

    fun engineIds(): List<String> = engines.map { it.id }

    /** Modèle réellement utilisé pour un moteur (choix utilisateur sinon défaut). */
    fun modelFor(engineId: String, overrides: Map<String, String>): String {
        val engine = engines.firstOrNull { it.id == engineId }
        return overrides[engineId]?.trim()?.takeIf { it.isNotEmpty() }
            ?: engine?.models?.firstOrNull()
            .orEmpty()
    }

    /** État de chaque moteur pour l'écran de réglages. */
    fun status(overrides: Map<String, String>): List<Status> = engines.map { engine ->
        Status(
            id = engine.id,
            label = engine.label,
            configured = keys.hasApiKey(engine.id),
            model = modelFor(engine.id, overrides),
            supportsVision = engine.supportsVision,
        )
    }

    fun isConfigured(engineId: String): Boolean = keys.hasApiKey(engineId)

    /** Au moins un moteur est-il utilisable ? (pastille verte de l'écran vocal). */
    fun hasAnyConfigured(): Boolean = engines.any { keys.hasApiKey(it.id) }

    /** Enregistre une clé ; false si la clé est vide ou le stockage refuse. */
    fun saveKey(engineId: String, apiKey: String): Boolean {
        val cleaned = apiKey.trim()
        if (cleaned.isEmpty()) return false
        return try {
            keys.saveApiKey(engineId, cleaned)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun clearKey(engineId: String) = keys.clearApiKey(engineId)

    fun hasKey(engineId: String): Boolean = keys.hasApiKey(engineId)

    /** Résultat d'un test réel : ce moteur a-t-il vraiment répondu ? */
    data class Probe(
        val engineId: String,
        val ok: Boolean,
        val model: String? = null,
        val error: AIError? = null,
    )

    /**
     * Teste POUR DE VRAI un moteur : un appel minimal part vers son service,
     * avec la clé enregistrée et le modèle demandé. Aucun repli n'est monté
     * autour : on teste bien CE moteur-là, pas la chaîne. C'est le seul moyen
     * honnête de dire si la clé est valide et quel modèle répond.
     *
     * La clé n'est jamais journalisée ni retournée : seuls le modèle et la
     * cause d'échec remontent.
     */
    suspend fun probe(engineId: String, overrides: Map<String, String> = emptyMap()): Probe {
        val engine = engines.firstOrNull { it.id == engineId }
            ?: return Probe(engineId, ok = false, error = AIError.UNKNOWN)
        val model = modelFor(engineId, overrides)
        if (!keys.hasApiKey(engineId)) {
            return Probe(engineId, ok = false, model = model, error = AIError.MISSING_KEY)
        }
        val result = try {
            provider(engine, model).complete(
                AIRequest(
                    userMessage = "ping",
                    systemPrompt = "Réponds exactement par : OK",
                ),
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            AiResult.failure(AIError.UNKNOWN, engineId)
        }
        return when (result) {
            // Le modèle réellement servi par le service (pas celui espéré).
            is AiResult.Success -> Probe(engineId, ok = true, model = result.reply.model ?: model)
            is AiResult.Failure -> Probe(engineId, ok = false, model = model, error = result.error)
        }
    }

    /**
     * Orchestrateur prêt à l'emploi : le moteur [primaryId] d'abord (s'il est
     * configuré), les autres moteurs configurés en secours. Les photos sont
     * routées vers un moteur qui sait les lire.
     */
    fun orchestrator(primaryId: String = GEMINI, overrides: Map<String, String> = emptyMap()): AIOrchestrator {
        val configured = engines.filter { keys.hasApiKey(it.id) }
        val generalOrder = configured.sortedByDescending { it.id == primaryId }
        val visionOrder = configured.filter { it.supportsVision }.sortedByDescending { it.id == primaryId }

        val general = chain(generalOrder, overrides)
        val vision = if (visionOrder.isEmpty() || visionOrder == generalOrder) {
            general
        } else {
            chain(visionOrder, overrides)
        }
        return AiRouter(general = general, vision = vision)
    }

    private fun chain(selected: List<Engine>, overrides: Map<String, String>): AIManager {
        // Aucun moteur configuré : Gemini répond « clé absente » avec un
        // message clair, plutôt qu'un échec silencieux.
        val ordered = selected.ifEmpty { engines.filter { it.id == GEMINI } }

        val providers = buildList {
            ordered.forEach { engine ->
                add(provider(engine, modelFor(engine.id, overrides)))
                // Repli interne Gemini : un autre modèle du même service.
                if (engine.kind == Engine.Kind.GEMINI) {
                    engine.models.drop(1).forEach { add(provider(engine, it)) }
                }
            }
        }

        return AIManager(
            primary = providers.first(),
            fallbacks = providers.drop(1),
            timeoutMillis = TIMEOUT_MILLIS,
            hedgeDelayMillis = HEDGE_DELAY_MILLIS,
            totalBudgetMillis = TOTAL_BUDGET_MILLIS,
        )
    }

    private fun provider(engine: Engine, model: String): AIProvider = when (engine.kind) {
        Engine.Kind.GEMINI -> GeminiProvider(
            keyProvider = keys,
            network = network,
            timeoutMillis = TIMEOUT_MILLIS,
            model = model,
            http = http,
        )

        Engine.Kind.OPENAI_COMPATIBLE -> OpenAiCompatProvider(
            id = engine.id,
            baseUrl = engine.baseUrl.orEmpty(),
            models = (listOf(model) + engine.models).distinct(),
            keyProvider = keys,
            network = network,
            timeoutMillis = TIMEOUT_MILLIS,
            supportsVision = engine.supportsVision,
            http = http,
            temperature = engine.temperature,
        )
    }

    companion object {
        const val GEMINI = "gemini"
        const val GROQ = "groq"
        const val XAI = "xai"
        const val OPENAI = "openai"
        const val OPENROUTER = "openrouter"
        const val MISTRAL = "mistral"
        const val DEEPSEEK = "deepseek"
        const val CEREBRAS = "cerebras"
        const val ANTHROPIC = "anthropic"

        /**
         * Délai par fournisseur avant de considérer qu'il ne répondra pas.
         *
         * 12 s suffisaient pour un « ping » mais pas pour une vraie réponse :
         * le prompt Nexus est long (profil, mémoire, contexte écran), et une
         * génération complète sur un modèle gratuit dépasse souvent ce délai.
         * Le tour était alors coupé et annoncé comme une panne de connexion
         * alors que le service était simplement en train de répondre. 20 s
         * laisse la place à une réponse réelle sans faire patienter sans fin.
         */
        const val TIMEOUT_MILLIS = 20_000L

        /** Au-delà de ce délai sans réponse, le fournisseur suivant démarre. */
        const val HEDGE_DELAY_MILLIS = 4_000L

        /** Plafond absolu d'un tour, pour ne jamais faire patienter sans fin. */
        const val TOTAL_BUDGET_MILLIS = 35_000L
    }
}

/**
 * Route chaque requête vers la bonne chaîne : une demande avec photo part
 * vers un moteur qui lit les images, les autres suivent le moteur choisi.
 */
class AiRouter(
    private val general: AIOrchestrator,
    private val vision: AIOrchestrator,
) : AIOrchestrator {
    override suspend fun complete(request: AIRequest): AiResult =
        if (request.imageBase64 != null) vision.complete(request) else general.complete(request)
}
