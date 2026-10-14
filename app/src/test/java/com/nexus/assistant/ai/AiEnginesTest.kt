package com.nexus.assistant.ai

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Phase 10 — catalogue des moteurs IA : quels moteurs existent, lesquels
 * entrent réellement dans la chaîne (clé présente), dans quel ordre, et où
 * partent les photos. Aucun réseau réel : l'échange HTTP est factice.
 *
 * Temps réel ([runBlocking]) volontaire : AIManager borne ses fournisseurs
 * avec withTimeout, ce qu'une horloge virtuelle de test ferait expirer avant
 * la réponse factice.
 */
class AiEnginesTest {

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

    /** Échange HTTP factice : identifie le protocole et le modèle appelés. */
    private class FakeHttp : HttpExchange {
        val geminiBodies = mutableListOf<String>()
        val openAiModels = mutableListOf<String>()

        override fun exchange(key: String, body: String, timeoutMillis: Long): HttpWire =
            if (body.contains("systemInstruction")) {
                geminiBodies += body
                HttpWire(
                    200,
                    """{"candidates":[{"content":{"parts":[{"text":"gemini"}]}}]}""",
                )
            } else {
                val model = Regex(""""model":"([^"]+)"""").find(body)?.groupValues?.get(1).orEmpty()
                openAiModels += model
                HttpWire(200, """{"choices":[{"message":{"role":"assistant","content":"openai"}}]}""")
            }
    }

    @Test
    fun `les moteurs proposes et leur etat refletent les cles`() {
        val keys = MemoryKeys(mutableMapOf("groq" to "k"))
        val registry = AiEngineRegistry(keys)
        // Neuf moteurs : Gemini (protocole dédié) + huit services compatibles
        // OpenAI. Ajouter un moteur est purement déclaratif (voir AiEngines).
        assertEquals(
            listOf(
                "gemini", "groq", "xai", "openai", "openrouter",
                "mistral", "deepseek", "cerebras", "anthropic",
            ),
            registry.engineIds(),
        )

        val status = registry.status(emptyMap())
        assertEquals(9, status.size)
        assertFalse(status.first { it.id == "gemini" }.configured)
        assertTrue(status.first { it.id == "groq" }.configured)
        assertFalse(status.first { it.id == "xai" }.configured)
        assertTrue(status.first { it.id == "gemini" }.supportsVision)
    }

    @Test
    fun `un moteur sans cle n est pas interroge`() = runBlocking {
        val http = FakeHttp()
        val keys = MemoryKeys(mutableMapOf("groq" to "k"))
        val registry = AiEngineRegistry(keys, http = http)

        val result = registry.orchestrator(primaryId = "gemini").complete(AIRequest(userMessage = "salut"))

        assertIs<AiResult.Success>(result)
        assertEquals(listOf("openai/gpt-oss-120b"), http.openAiModels)
        assertTrue(http.geminiBodies.isEmpty(), "Gemini sans clé ne doit pas être appelé")
    }

    @Test
    fun `le moteur choisi passe en premier et les autres restent en secours`() = runBlocking {
        val http = FakeHttp()
        val keys = MemoryKeys(mutableMapOf("gemini" to "g", "groq" to "k"))
        val registry = AiEngineRegistry(keys, http = http)

        registry.orchestrator(primaryId = "groq").complete(AIRequest(userMessage = "salut"))

        // Groq répond immédiatement : c'est lui qui sert la réponse, et le
        // secours Gemini (lancé seulement après 4 s) est annulé avant d'agir.
        assertEquals("openai/gpt-oss-120b", http.openAiModels.first())
        assertTrue(http.geminiBodies.isEmpty())
    }

    @Test
    fun `les photos partent vers un moteur qui sait les lire`() = runBlocking {
        val http = FakeHttp()
        val keys = MemoryKeys(mutableMapOf("gemini" to "g", "groq" to "k"))
        val registry = AiEngineRegistry(keys, http = http)

        val result = registry.orchestrator(primaryId = "groq").complete(
            AIRequest(userMessage = "regarde ça", imageBase64 = "AAAA", imageMime = "image/jpeg"),
        )

        assertIs<AiResult.Success>(result)
        assertEquals("gemini", result.reply.provider)
        assertTrue(http.geminiBodies.single().contains("inline_data"))
        assertTrue(http.openAiModels.isEmpty(), "un moteur sans vision ne reçoit pas la photo")
    }

    @Test
    fun `sans aucune cle la reponse explique qu il faut une cle`() = runBlocking {
        val registry = AiEngineRegistry(MemoryKeys(), http = FakeHttp())
        assertFalse(registry.hasAnyConfigured())
        val result = registry.orchestrator().complete(AIRequest(userMessage = "salut"))
        assertEquals(AIError.MISSING_KEY, (result as AiResult.Failure).error)
    }

    @Test
    fun `le modele personnalise remplace le defaut`() {
        val keys = MemoryKeys(mutableMapOf("groq" to "k"))
        val registry = AiEngineRegistry(keys)
        assertEquals("openai/gpt-oss-120b", registry.modelFor("groq", emptyMap()))
        assertEquals("mon-modele", registry.modelFor("groq", mapOf("groq" to "mon-modele")))
        assertEquals("mon-modele", registry.status(mapOf("groq" to "mon-modele")).first { it.id == "groq" }.model)
    }

    @Test
    fun `enregistrer puis effacer une cle met a jour l etat`() {
        val keys = MemoryKeys()
        val registry = AiEngineRegistry(keys)
        assertFalse(registry.isConfigured("xai"))
        assertTrue(registry.saveKey("xai", "  cle-xai  "))
        assertTrue(registry.isConfigured("xai"))
        // La clé enregistrée est nettoyée des espaces autour.
        assertEquals("cle-xai", keys.getApiKey("xai"))
        assertFalse(registry.saveKey("xai", "   "))
        registry.clearKey("xai")
        assertFalse(registry.isConfigured("xai"))
    }
}
