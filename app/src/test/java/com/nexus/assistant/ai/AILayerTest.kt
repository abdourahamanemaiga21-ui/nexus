package com.nexus.assistant.ai

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Tests de la couche IA (Phase E) : 100 % hors ligne, sans clé réelle ni
 * appel réseau. Gemini est testé via construction/parsing de requêtes et
 * réponses factices ; le manager via des fournisseurs factices.
 * Aucune clé n'apparaît dans ce fichier.
 * Convention : noms de tests ASCII (le FS de build refuse les accents).
 */
class AILayerTest {

    // --- Fakes --------------------------------------------------------------

    private class StaticKeys(var value: String?) : ApiKeyProvider {
        override fun getApiKey(providerId: String): String? = value
    }

    private class FakeProvider(
        override val id: String,
        override val isAvailable: Boolean = true,
        var next: AiResult = AiResult.failure(AIError.UNKNOWN, id),
        val delayMillis: Long = 0,
    ) : AIProvider {
        var calls: Int = 0
        override suspend fun complete(request: AIRequest): AiResult {
            calls++
            if (delayMillis > 0) delay(delayMillis)
            return next
        }
    }

    // --- 1. Contrat AIProvider ---------------------------------------------

    @Test
    fun `contrat provider - les moteurs reels sont disponibles et honnetes sans cle`() = runTest {
        assertTrue(GeminiProvider(StaticKeys(null)).isAvailable)

        val groq = OpenAiCompatProvider(
            id = "groq",
            baseUrl = "https://api.groq.com/openai/v1",
            models = listOf("openai/gpt-oss-120b"),
            keyProvider = StaticKeys("cle-test"),
        )
        assertTrue(groq.isAvailable)

        // Sans clé : échec typé honnête, jamais une réponse simulée.
        val xai = OpenAiCompatProvider(
            id = "xai",
            baseUrl = "https://api.x.ai/v1",
            models = listOf("grok-4"),
            keyProvider = StaticKeys(null),
        )
        val result = xai.complete(AIRequest(userMessage = "salut"))
        assertIs<AiResult.Failure>(result)
        assertEquals(AIError.MISSING_KEY, result.error)
    }

    // --- 2. GeminiProvider : requete -----------------------------------------

    @Test
    fun `gemini construit une requete conforme sans jamais y inclure la cle`() = runTest {
        val provider = GeminiProvider(StaticKeys("AIzaTestKey"))
        val body = provider.buildRequestBody(
            AIRequest(
                userMessage = "Bonjour Nexus",
                history = listOf(
                    AIRequest.Turn(fromUser = true, text = "salut"),
                    AIRequest.Turn(fromUser = false, text = "bonjour"),
                ),
            ),
        )

        assertTrue(body.contains("\"systemInstruction\""))
        assertTrue(body.contains("\"role\":\"user\""))
        assertTrue(body.contains("\"role\":\"model\""))
        assertTrue(body.contains("Bonjour Nexus"))
        // La clé ne doit jamais voyager dans le corps JSON.
        assertFalse(body.contains("AIzaTestKey"))
    }

    @Test
    fun `gemini sans cle retourne MISSING_KEY sans aucun appel reseau`() = runTest {
        var httpCalled = false
        val provider = GeminiProvider(
            keyProvider = StaticKeys(null),
            http = { _, _, _ -> httpCalled = true; HttpWire(200, "{}") },
        )
        val result = provider.complete(AIRequest(userMessage = "Bonjour"))
        assertIs<AiResult.Failure>(result)
        assertEquals(AIError.MISSING_KEY, result.error)
        assertFalse(httpCalled)
    }

    // --- 3. GeminiProvider : parsing et erreurs HTTP -------------------------

    private fun geminiWith(wire: HttpWire): GeminiProvider =
        GeminiProvider(StaticKeys("AIzaTestKey"), http = { _, _, _ -> wire })

    @Test
    fun `gemini parse une reponse valide`() = runTest {
        val wire = HttpWire(
            200,
            """{"candidates":[{"content":{"role":"model","parts":[{"text":"Bonjour !"}]},"finishReason":"STOP"}]}""",
        )
        val result = geminiWith(wire).parseSuccess(wire.body)
        assertIs<AiResult.Success>(result)
        assertEquals("Bonjour !", result.reply.text)
        assertEquals("gemini", result.reply.provider)
        assertFalse(result.reply.usedFallback)
    }

    @Test
    fun `gemini mappe les codes HTTP vers des erreurs typees`() = runTest {
        assertEquals(
            AIError.QUOTA,
            assertIs<AiResult.Failure>(geminiWith(HttpWire(429, "{}")).mapHttp(HttpWire(429, "{}"))).error,
        )
        assertEquals(
            AIError.AUTH,
            assertIs<AiResult.Failure>(geminiWith(HttpWire(403, "{}")).mapHttp(HttpWire(403, "{}"))).error,
        )
        assertEquals(
            AIError.HTTP,
            assertIs<AiResult.Failure>(geminiWith(HttpWire(500, "{}")).mapHttp(HttpWire(500, "{}"))).error,
        )
    }

    // --- 4. Reponse vide / JSON invalide --------------------------------------

    @Test
    fun `gemini signale une reponse vide ou bloquee`() = runTest {
        val empty = geminiWith(HttpWire(200, """{"candidates":[]}""")).parseSuccess("""{"candidates":[]}""")
        assertIs<AiResult.Failure>(empty)
        assertEquals(AIError.EMPTY_RESPONSE, empty.error)

        val blocked = geminiWith(HttpWire(200, """{"promptFeedback":{"blockReason":"SAFETY"}}"""))
            .parseSuccess("""{"promptFeedback":{"blockReason":"SAFETY"}}""")
        assertIs<AiResult.Failure>(blocked)
        assertEquals(AIError.EMPTY_RESPONSE, blocked.error)
    }

    @Test
    fun `gemini signale un JSON invalide`() = runTest {
        val result = geminiWith(HttpWire(200, "pas du json {")).parseSuccess("pas du json {")
        assertIs<AiResult.Failure>(result)
        assertEquals(AIError.INVALID_RESPONSE, result.error)
    }

    // --- 5. AIManager : fallback ----------------------------------------------

    @Test
    fun `manager - succes du primaire sans fallback`() = runTest {
        val primary = FakeProvider("gemini", next = AiResult.success(AIReply("ok", "gemini")))
        val fallback = FakeProvider("groq", isAvailable = false)
        val manager = AIManager(primary = primary, fallbacks = listOf(fallback))

        val result = manager.complete(AIRequest(userMessage = "test"))
        assertIs<AiResult.Success>(result)
        assertFalse(result.reply.usedFallback)
        assertEquals(1, primary.calls)
        assertEquals(0, fallback.calls)
    }

    @Test
    fun `manager - quota declenche le fallback et marque usedFallback`() = runTest {
        val primary = FakeProvider("gemini", next = AiResult.failure(AIError.QUOTA, "gemini"))
        val fallback = FakeProvider("groq", next = AiResult.success(AIReply("reponse de secours", "groq")))
        val manager = AIManager(primary = primary, fallbacks = listOf(fallback))

        val result = manager.complete(AIRequest(userMessage = "test"))
        assertIs<AiResult.Success>(result)
        assertEquals("reponse de secours", result.reply.text)
        assertTrue(result.reply.usedFallback)
        assertEquals(1, primary.calls)
        assertEquals(1, fallback.calls)
    }

    // --- 6. Timeout ------------------------------------------------------------

    @Test
    fun `manager - timeout du primaire declenche le fallback`() = runTest {
        val primary = FakeProvider("gemini", delayMillis = 5_000)
        val fallback = FakeProvider("groq", next = AiResult.success(AIReply("apres timeout", "groq")))
        val manager = AIManager(primary = primary, fallbacks = listOf(fallback), timeoutMillis = 1_000)

        val result = manager.complete(AIRequest(userMessage = "test"))
        assertIs<AiResult.Success>(result)
        assertTrue(result.reply.usedFallback)
    }

    // --- 7. Cle absente / auth : pas de fallback ------------------------------

    @Test
    fun `manager - cle absente n appelle pas le fallback`() = runTest {
        val primary = FakeProvider("gemini", next = AiResult.failure(AIError.MISSING_KEY, "gemini"))
        val fallback = FakeProvider("groq", next = AiResult.success(AIReply("secours", "groq")))
        val manager = AIManager(primary = primary, fallbacks = listOf(fallback))

        val result = manager.complete(AIRequest(userMessage = "test"))
        assertIs<AiResult.Failure>(result)
        assertEquals(AIError.MISSING_KEY, result.error)
        assertEquals(0, fallback.calls)
    }

    @Test
    fun `manager - auth refusee n appelle pas le fallback`() = runTest {
        val primary = FakeProvider("gemini", next = AiResult.failure(AIError.AUTH, "gemini"))
        val fallback = FakeProvider("groq", next = AiResult.success(AIReply("secours", "groq")))
        val manager = AIManager(primary = primary, fallbacks = listOf(fallback))

        val result = manager.complete(AIRequest(userMessage = "test"))
        assertIs<AiResult.Failure>(result)
        assertEquals(AIError.AUTH, result.error)
        assertEquals(0, fallback.calls)
    }

    // --- 8. Echec de tous les fournisseurs -------------------------------------

    @Test
    fun `manager - echec de tous retourne la derniere erreur recuperable`() = runTest {
        val primary = FakeProvider("gemini", next = AiResult.failure(AIError.NO_NETWORK, "gemini"))
        val fallback = FakeProvider("groq", next = AiResult.failure(AIError.HTTP, "groq"))
        val manager = AIManager(primary = primary, fallbacks = listOf(fallback))

        val result = manager.complete(AIRequest(userMessage = "test"))
        assertIs<AiResult.Failure>(result)
        assertEquals(AIError.HTTP, result.error)
        assertEquals("groq", result.provider)
    }

    @Test
    fun `manager - exception inconnue du primaire tente quand meme le fallback`() = runTest {
        val primary = object : AIProvider {
            override val id = "gemini"
            override val isAvailable = true
            override suspend fun complete(request: AIRequest): AiResult = throw IllegalStateException("boom")
        }
        val fallback = FakeProvider("groq", next = AiResult.success(AIReply("secours", "groq")))
        val manager = AIManager(primary = primary, fallbacks = listOf(fallback))

        val result = manager.complete(AIRequest(userMessage = "test"))
        assertIs<AiResult.Success>(result)
        assertTrue(result.reply.usedFallback)
    }

    // --- 9. Bascule rapide (latence) et budget total ---------------------------------

    @Test
    fun `manager - primaire lent ne bloque pas la reponse`() = runTest {
        // Le primaire mettrait 60 s ; le repli démarre après 1 s de lenteur.
        val primary = FakeProvider(
            "gemini",
            next = AiResult.success(AIReply("trop tard", "gemini")),
            delayMillis = 60_000,
        )
        val fallback = FakeProvider("groq", next = AiResult.success(AIReply("rapide", "groq")))
        val manager = AIManager(
            primary = primary,
            fallbacks = listOf(fallback),
            timeoutMillis = 30_000,
            hedgeDelayMillis = 1_000,
            totalBudgetMillis = 25_000,
        )

        val elapsed0 = testScheduler.currentTime
        val result = manager.complete(AIRequest(userMessage = "test"))
        val elapsed = testScheduler.currentTime - elapsed0

        assertIs<AiResult.Success>(result)
        assertEquals("rapide", result.reply.text)
        assertTrue(result.reply.usedFallback)
        assertEquals(1, primary.calls, "le primaire lent a bien ete lance")
        assertEquals(1, fallback.calls)
        assertTrue(elapsed < 5_000, "la reponse doit arriver vite, pas apres 60 s (mesure: $elapsed ms)")
    }

    @Test
    fun `manager - budget total borne l attente quand tous sont lents`() = runTest {
        val slow = { id: String ->
            FakeProvider(
                id,
                next = AiResult.success(AIReply("trop tard", id)),
                delayMillis = 60_000,
            )
        }
        val manager = AIManager(
            primary = slow("gemini"),
            fallbacks = listOf(slow("groq")),
            timeoutMillis = 30_000,
            hedgeDelayMillis = 1_000,
            totalBudgetMillis = 3_000,
        )

        val elapsed0 = testScheduler.currentTime
        val result = manager.complete(AIRequest(userMessage = "test"))
        val elapsed = testScheduler.currentTime - elapsed0

        assertIs<AiResult.Failure>(result)
        assertEquals(AIError.TIMEOUT, result.error)
        assertTrue(elapsed <= 4_000, "le tour doit etre plafonne (mesure: $elapsed ms)")
    }

    // --- ContextBridge -----------------------------------------------------------

    @Test
    fun `contextBridge borne l historique et ne transmet pas tout le contexte`() {
        val history = (1..12).map {
            com.nexus.assistant.core.NexusMessage(fromUser = it % 2 == 1, text = "m$it")
        }
        val context = com.nexus.assistant.core.NexusContext(
            userInput = "message actuel",
            history = history,
        )
        val request = ContextBridge.toAIRequest(context)
        assertEquals(8, request.history.size)
        assertEquals("m12", request.history.last().text)
        assertEquals("message actuel", request.userMessage)
    }
}
