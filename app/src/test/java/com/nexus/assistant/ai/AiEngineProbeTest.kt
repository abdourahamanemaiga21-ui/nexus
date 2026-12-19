package com.nexus.assistant.ai

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tests du bouton « Tester » des réglages : le moteur est interrogé POUR DE
 * VRAI, mais l'échange HTTP est factice — aucun réseau, aucune clé réelle.
 *
 * Ce qui est vérifié : quel moteur est appelé, avec quelle clé, quel modèle
 * répond, et ce que Nexus en dit honnêtement (clé absente / clé refusée /
 * quota / modèle retiré / panne service). Aucun succès n'est simulé.
 *
 * Temps réel ([runBlocking]) : les fournisseurs bornent leur appel avec un
 * délai qu'une horloge virtuelle expirerait avant la réponse factice.
 */
class AiEngineProbeTest {

    /** Source de clés en mémoire : aucune clé réelle dans ce fichier. */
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

    /** Échange HTTP factice : note la clé reçue et le corps envoyé. */
    private class FakeHttp(private val answer: HttpWire) : HttpExchange {
        val keys = mutableListOf<String>()
        val bodies = mutableListOf<String>()
        override fun exchange(key: String, body: String, timeoutMillis: Long): HttpWire {
            keys += key
            bodies += body
            return answer
        }
    }

    /** Échange factice qui répond une fois par appel (modèles retirés…). */
    private class Answers(private val list: MutableList<HttpWire>) : HttpExchange {
        override fun exchange(key: String, body: String, timeoutMillis: Long): HttpWire = list.removeAt(0)
    }

    private fun ok() = HttpWire(200, """{"choices":[{"message":{"role":"assistant","content":"OK"}}]}""")

    @Test
    fun `sans cle le test le dit sans appeler le reseau`() = runBlocking {
        val http = FakeHttp(ok())
        val probe = AiEngineRegistry(MemoryKeys(), http = http).probe("groq")

        assertFalse(probe.ok)
        assertEquals(AIError.MISSING_KEY, probe.error)
        assertTrue(http.keys.isEmpty(), "aucun appel réseau ne part sans clé")
    }

    @Test
    fun `une cle valide est prouvee par une vraie reponse et le modele servi`() = runBlocking {
        val http = FakeHttp(ok())
        val keys = MemoryKeys(mutableMapOf("groq" to "cle-groq"))
        val probe = AiEngineRegistry(keys, http = http).probe("groq")

        assertTrue(probe.ok)
        assertNull(probe.error)
        // Le test part bien vers Groq avec SA clé, et nomme le modèle servi.
        assertEquals(listOf("cle-groq"), http.keys)
        assertEquals("openai/gpt-oss-120b", probe.model)
        assertTrue(http.bodies.single().contains("openai/gpt-oss-120b"))
    }

    @Test
    fun `le modele choisi par l utilisateur est celui teste et rapport`() = runBlocking {
        val http = FakeHttp(ok())
        val keys = MemoryKeys(mutableMapOf("groq" to "k"))
        val probe = AiEngineRegistry(keys, http = http).probe("groq", mapOf("groq" to "mon-modele"))

        assertTrue(probe.ok)
        assertEquals("mon-modele", probe.model)
        assertTrue(http.bodies.single().contains("mon-modele"))
    }

    @Test
    fun `une cle refusee est distinguee d une panne reseau`() = runBlocking {
        val http = FakeHttp(HttpWire(401, """{"error":{"message":"invalid api key"}}"""))
        val keys = MemoryKeys(mutableMapOf("groq" to "k"))
        val probe = AiEngineRegistry(keys, http = http).probe("groq")

        assertFalse(probe.ok)
        assertEquals(AIError.AUTH, probe.error)
    }

    @Test
    fun `un quota depasse est dit tel quel`() = runBlocking {
        val http = FakeHttp(HttpWire(429, """{"error":{"message":"rate limit"}}"""))
        val keys = MemoryKeys(mutableMapOf("groq" to "k"))
        val probe = AiEngineRegistry(keys, http = http).probe("groq")

        assertFalse(probe.ok)
        assertEquals(AIError.QUOTA, probe.error)
    }

    @Test
    fun `tous les modeles retires donnent une erreur de modele pas de cle`() = runBlocking {
        val http = Answers(
            mutableListOf(
                HttpWire(400, """{"error":{"message":"The model `openai/gpt-oss-120b` does not exist"}}"""),
                HttpWire(400, """{"error":{"message":"The model `meta-llama/llama-4-scout-17b-16e-instruct` does not exist"}}"""),
                HttpWire(400, """{"error":{"message":"The model `qwen/qwen3-32b` does not exist"}}"""),
            ),
        )
        val keys = MemoryKeys(mutableMapOf("groq" to "k"))
        val probe = AiEngineRegistry(keys, http = http).probe("groq")

        assertFalse(probe.ok)
        assertEquals(AIError.MODEL_UNAVAILABLE, probe.error)
    }

    @Test
    fun `une panne de service reste une erreur http`() = runBlocking {
        val http = FakeHttp(HttpWire(503, """{"error":{"message":"upstream unavailable"}}"""))
        val keys = MemoryKeys(mutableMapOf("groq" to "k"))
        val probe = AiEngineRegistry(keys, http = http).probe("groq")

        assertFalse(probe.ok)
        assertEquals(AIError.HTTP, probe.error)
    }

    @Test
    fun `le test d un moteur ne bascule pas vers un autre moteur`() = runBlocking {
        // Groq est en panne mais Gemini a une clé : tester Groq doit échouer,
        // pas réussir grâce à Gemini. C'est la différence entre « tester »
        // et « demander une réponse ».
        val http = FakeHttp(HttpWire(500, ""))
        val keys = MemoryKeys(mutableMapOf("groq" to "k-groq", "gemini" to "k-gemini"))
        val probe = AiEngineRegistry(keys, http = http).probe("groq")

        assertFalse(probe.ok)
        assertEquals(AIError.HTTP, probe.error)
        // Seule la clé de Groq est utilisée : aucune bascule vers Gemini. La
        // panne 500 étant passagère, le même moteur est réessayé (AiRetry) —
        // c'est justement ce qui évite un faux « hors ligne » —, mais jamais
        // un autre moteur.
        assertEquals(listOf("k-groq"), http.keys.distinct())
        assertEquals(AiRetry.MAX_ATTEMPTS, http.keys.size)
    }

    @Test
    fun `le moteur gemini est teste avec sa propre cle et son protocole`() = runBlocking {
        val http = FakeHttp(HttpWire(200, """{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}"""))
        val keys = MemoryKeys(mutableMapOf("gemini" to "k-gemini", "groq" to "k-groq"))
        val probe = AiEngineRegistry(keys, http = http).probe("gemini")

        assertTrue(probe.ok)
        assertEquals("gemini-flash-lite-latest", probe.model)
        assertEquals(listOf("k-gemini"), http.keys)
        assertTrue(http.bodies.single().contains("systemInstruction"))
    }

    @Test
    fun `un moteur inconnu ne fait pas croire a un succes`() = runBlocking {
        val http = FakeHttp(ok())
        val probe = AiEngineRegistry(MemoryKeys(), http = http).probe("moteur-inexistant")

        assertFalse(probe.ok)
        assertEquals(AIError.UNKNOWN, probe.error)
        assertTrue(http.keys.isEmpty(), "un moteur inconnu ne doit rien appeler")
    }
}
