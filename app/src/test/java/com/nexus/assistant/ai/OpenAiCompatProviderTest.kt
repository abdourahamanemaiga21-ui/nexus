package com.nexus.assistant.ai

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Phase 10 — tests JVM du fournisseur « OpenAI-compatible » (Groq, xAI) :
 * requête construite sans clé, requête vision, mapping des erreurs HTTP,
 * et bascule vers le modèle candidat suivant quand un service retire un
 * modèle. Aucun appel réseau réel.
 */
class OpenAiCompatProviderTest {

    /** Source de clés en mémoire (aucune clé réelle). */
    private class MemoryKeys(
        private val map: MutableMap<String, String> = mutableMapOf(),
    ) : ApiKeyAdmin {
        override fun getApiKey(providerId: String): String? = map[providerId]
        override fun saveApiKey(providerId: String, apiKey: String) {
            map[providerId] = apiKey
        }
        override fun clearApiKey(providerId: String) {
            map.remove(providerId)
        }
        override fun hasApiKey(providerId: String): Boolean = map.containsKey(providerId)
    }

    /** Échange HTTP factice : enregistre les corps envoyés, répond au choix. */
    private class FakeHttp(private val answers: MutableList<HttpWire>) : HttpExchange {
        val bodies = mutableListOf<String>()
        override fun exchange(key: String, body: String, timeoutMillis: Long): HttpWire {
            bodies += body
            return answers.removeAt(0)
        }
    }

    private fun provider(
        http: HttpExchange,
        models: List<String> = listOf("modele-1"),
        vision: Boolean = false,
    ) = OpenAiCompatProvider(
        id = "groq",
        baseUrl = "https://api.groq.com/openai/v1",
        models = models,
        keyProvider = MemoryKeys(mutableMapOf("groq" to "cle-test")),
        supportsVision = vision,
        http = http,
    )

    private fun openAiOk(text: String = "Bonjour") =
        """{"choices":[{"message":{"role":"assistant","content":"$text"}}]}"""

    // --- Requête -------------------------------------------------------------

    @Test
    fun `la requete contient le systeme, l historique et jamais la cle`() = runTest {
        val http = FakeHttp(mutableListOf(HttpWire(200, openAiOk())))
        val p = provider(http)
        p.complete(
            AIRequest(
                userMessage = "ouvre WhatsApp",
                history = listOf(
                    AIRequest.Turn(fromUser = true, text = "salut"),
                    AIRequest.Turn(fromUser = false, text = "bonjour"),
                ),
                systemPrompt = "Tu es NEXUS.",
            ),
        )
        val body = http.bodies.single()
        assertTrue(body.contains("\"role\":\"system\""))
        assertTrue(body.contains("Tu es NEXUS."))
        assertTrue(body.contains("\"role\":\"assistant\""))
        assertTrue(body.contains("ouvre WhatsApp"))
        assertTrue(body.contains("\"model\":\"modele-1\""))
        assertFalse(body.contains("cle-test"))
    }

    @Test
    fun `une photo sans support vision echoue honnetement sans appel reseau`() = runTest {
        val http = FakeHttp(mutableListOf())
        val p = provider(http)
        val result = p.complete(AIRequest(userMessage = "regarde", imageBase64 = "AAAA", imageMime = "image/jpeg"))
        assertIs<AiResult.Failure>(result)
        assertEquals(AIError.VISION_UNSUPPORTED, result.error)
        assertTrue(http.bodies.isEmpty())
    }

    @Test
    fun `avec support vision la requete porte l image en data url`() = runTest {
        val http = FakeHttp(mutableListOf(HttpWire(200, openAiOk())))
        val p = provider(http, vision = true)
        p.complete(AIRequest(userMessage = "regarde", imageBase64 = "AAAA", imageMime = "image/jpeg"))
        val body = http.bodies.single()
        assertTrue(body.contains("image_url"))
        assertTrue(body.contains("data:image/jpeg;base64,AAAA"))
    }

    // --- Erreurs HTTP ---------------------------------------------------------

    @Test
    fun `les codes http produisent des erreurs typees`() = runTest {
        val p = provider(FakeHttp(mutableListOf()))
        assertEquals(AIError.QUOTA, (p.mapHttp(HttpWire(429, "")) as AiResult.Failure).error)
        assertEquals(AIError.AUTH, (p.mapHttp(HttpWire(401, "")) as AiResult.Failure).error)
        assertEquals(AIError.AUTH, (p.mapHttp(HttpWire(403, "")) as AiResult.Failure).error)
        assertEquals(AIError.HTTP, (p.mapHttp(HttpWire(500, "")) as AiResult.Failure).error)
    }

    @Test
    fun `reponse vide ou illisible distinguee d une erreur`() = runTest {
        val p = provider(FakeHttp(mutableListOf()))
        assertEquals(AIError.EMPTY_RESPONSE, (p.parseSuccess("""{"choices":[]}""") as AiResult.Failure).error)
        assertEquals(AIError.INVALID_RESPONSE, (p.parseSuccess("pas du json") as AiResult.Failure).error)
        assertEquals(AIError.HTTP, (p.parseSuccess("""{"error":{"message":"boom"}}""") as AiResult.Failure).error)
        val ok = p.parseSuccess(openAiOk("Salut"))
        assertIs<AiResult.Success>(ok)
        assertEquals("Salut", ok.reply.text)
        assertEquals("groq", ok.reply.provider)
    }

    // --- Modèles : bascule et mémorisation ------------------------------------

    @Test
    fun `un modele retire fait passer au candidat suivant puis est memorise`() = runTest {
        val http = FakeHttp(
            mutableListOf(
                HttpWire(400, """{"error":{"message":"The model `modele-1` does not exist or is deprecated"}}"""),
                HttpWire(200, openAiOk("Réponse 2")),
                // Deuxième appel : le modèle validé répond directement.
                HttpWire(200, openAiOk("Réponse 3")),
            ),
        )
        val p = provider(http, models = listOf("modele-1", "modele-2"))
        val first = p.complete(AIRequest(userMessage = "salut"))
        assertIs<AiResult.Success>(first)
        assertTrue(http.bodies[0].contains("modele-1"))
        assertTrue(http.bodies[1].contains("modele-2"))

        // Deuxième appel : le modèle validé est réutilisé directement.
        val second = p.complete(AIRequest(userMessage = "encore"))
        assertIs<AiResult.Success>(second)
        assertEquals(3, http.bodies.size)
        assertTrue(http.bodies[2].contains("modele-2"))
    }

    @Test
    fun `une erreur 400 sans rapport avec le modele ne boucle pas`() = runTest {
        val http = FakeHttp(
            mutableListOf(HttpWire(400, """{"error":{"message":"messages: field required"}}""")),
        )
        val p = provider(http, models = listOf("modele-1", "modele-2"))
        val result = p.complete(AIRequest(userMessage = "salut"))
        assertIs<AiResult.Failure>(result)
        assertEquals(AIError.HTTP, result.error)
        assertEquals(1, http.bodies.size)
    }

    @Test
    fun `sans cle l appel echoue avant tout reseau`() = runTest {
        val http = FakeHttp(mutableListOf())
        val p = OpenAiCompatProvider(
            id = "xai",
            baseUrl = "https://api.x.ai/v1",
            models = listOf("grok-4"),
            keyProvider = MemoryKeys(),
            http = http,
        )
        val result = p.complete(AIRequest(userMessage = "salut"))
        assertEquals(AIError.MISSING_KEY, (result as AiResult.Failure).error)
        assertTrue(http.bodies.isEmpty())
    }
}
