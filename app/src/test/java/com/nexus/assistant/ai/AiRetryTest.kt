package com.nexus.assistant.ai

import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Partie 5 — plus de faux « IA hors ligne ».
 *
 * Une panne passagère (5xx, connexion coupée, délai) est réessayée avant
 * d'annoncer quoi que ce soit ; et « hors ligne » n'est dit que si le réseau
 * est réellement absent.
 */
class AiRetryTest {

    private class FakeKeys(private val keys: Map<String, String>) : ApiKeyProvider {
        override fun getApiKey(providerId: String): String? = keys[providerId]
    }

    /** Échange HTTP programmable : chaque appel consomme la réponse suivante. */
    private class ScriptedExchange(private val steps: List<() -> HttpWire>) : HttpExchange {
        var calls = 0
            private set

        override fun exchange(key: String, body: String, timeoutMillis: Long): HttpWire {
            val step = steps.getOrElse(calls) { steps.last() }
            calls++
            return step()
        }
    }

    private fun gemini(keys: ApiKeyProvider, exchange: HttpExchange, online: Boolean = true) =
        GeminiProvider(
            keyProvider = keys,
            network = NetworkChecker { online },
            timeoutMillis = 5_000,
            http = exchange,
        )

    private val okBody = """
        {"candidates":[{"content":{"parts":[{"text":"Bonjour !"}]}}]}
    """.trimIndent()

    @Test
    fun `un 502 passager est reessaye et la reponse finit par arriver`() = runTest {
        val exchange = ScriptedExchange(
            listOf(
                { HttpWire(502, "bad gateway") },
                { HttpWire(502, "bad gateway") },
                { HttpWire(200, okBody) },
            ),
        )
        val result = gemini(FakeKeys(mapOf("gemini" to "cle")), exchange)
            .complete(AIRequest(userMessage = "salut"))
        val success = assertIs<AiResult.Success>(result)
        assertEquals("Bonjour !", success.reply.text)
        assertEquals(3, exchange.calls, "les tentatives ont bien eu lieu")
    }

    @Test
    fun `une connexion coupee puis retablie donne une reponse, pas un hors ligne`() = runTest {
        val exchange = ScriptedExchange(
            listOf(
                { throw IOException("connection reset") },
                { HttpWire(200, okBody) },
            ),
        )
        val result = gemini(FakeKeys(mapOf("gemini" to "cle")), exchange)
            .complete(AIRequest(userMessage = "salut"))
        assertIs<AiResult.Success>(result)
        assertEquals(2, exchange.calls)
    }

    @Test
    fun `le reseau en ligne mais le service muet ne dit jamais hors ligne`() = runTest {
        val exchange = ScriptedExchange(listOf({ throw IOException("timeout") }))
        val result = gemini(FakeKeys(mapOf("gemini" to "cle")), exchange, online = true)
            .complete(AIRequest(userMessage = "salut"))
        val failure = assertIs<AiResult.Failure>(result)
        assertEquals(AIError.CONNECTION_FAILED, failure.error)
        // La cause affichée n'est pas une coupure Internet.
        assertEquals(
            com.nexus.assistant.ui.vocal.AiIssue.NETWORK,
            com.nexus.assistant.ui.vocal.aiIssueOf(failure.error),
        )
        assertEquals(3, exchange.calls, "trois essais avant de conclure")
    }

    @Test
    fun `reseau reellement absent - la, et seulement la, hors ligne`() = runTest {
        val exchange = ScriptedExchange(listOf({ HttpWire(200, okBody) }))
        val result = gemini(FakeKeys(mapOf("gemini" to "cle")), exchange, online = false)
            .complete(AIRequest(userMessage = "salut"))
        val failure = assertIs<AiResult.Failure>(result)
        assertEquals(AIError.NO_NETWORK, failure.error)
        assertEquals(0, exchange.calls, "aucun appel reseau inutile hors ligne")
    }

    @Test
    fun `une cle refusee n est jamais reessayee`() = runTest {
        val exchange = ScriptedExchange(listOf({ HttpWire(403, "forbidden") }))
        val result = gemini(FakeKeys(mapOf("gemini" to "cle")), exchange)
            .complete(AIRequest(userMessage = "salut"))
        val failure = assertIs<AiResult.Failure>(result)
        assertEquals(AIError.AUTH, failure.error)
        assertEquals(1, exchange.calls, "inutile de reessayer une cle refusee")
    }

    @Test
    fun `un quota atteint fait basculer sans boucle`() = runTest {
        val exchange = ScriptedExchange(listOf({ HttpWire(429, "quota") }))
        val result = gemini(FakeKeys(mapOf("gemini" to "cle")), exchange)
            .complete(AIRequest(userMessage = "salut"))
        assertEquals(AIError.QUOTA, (result as AiResult.Failure).error)
        assertEquals(1, exchange.calls)
    }

    @Test
    fun `les erreurs transitoires et definitives sont distinguees`() {
        // Un délai dépassé a déjà consommé le budget du moteur : c'est
        // l'orchestrateur qui bascule, on ne réessaie pas le même moteur.
        assertEquals(false, AiRetry.isTransient(AIError.TIMEOUT))
        assertTrue(AiRetry.isTransient(AIError.HTTP))
        assertTrue(AiRetry.isTransient(AIError.CONNECTION_FAILED))
        assertEquals(false, AiRetry.isTransient(AIError.AUTH))
        assertEquals(false, AiRetry.isTransient(AIError.MISSING_KEY))
        assertEquals(false, AiRetry.isTransient(AIError.QUOTA))
        assertTrue(AiRetry.isTransientCode(503))
        assertTrue(AiRetry.isTransientCode(408))
        assertEquals(false, AiRetry.isTransientCode(404))
        assertEquals(false, AiRetry.isTransientCode(400))
    }

    private class MemoryKeys(private val saved: MutableMap<String, String>) : ApiKeyAdmin {
        val read = mutableListOf<String>()
        override fun getApiKey(providerId: String): String? {
            read += providerId
            return saved[providerId]
        }
        override fun saveApiKey(providerId: String, apiKey: String) {
            saved[providerId] = apiKey
        }
        override fun clearApiKey(providerId: String) {
            saved.remove(providerId)
        }
        override fun hasApiKey(providerId: String): Boolean = saved[providerId] != null
    }

    @Test
    fun `chaque cle enregistree est reellement utilisee par son moteur`() = runTest {
        // Le test demande à CHAQUE moteur de répondre : chaque clé est donc lue
        // et envoyée à son propre service — jamais celle d'un autre.
        val keys = MemoryKeys(mutableMapOf("gemini" to "cle-gemini", "groq" to "cle-groq"))
        val used = mutableListOf<String>()
        val exchange = HttpExchange { key, _, _ ->
            used += key
            when (key) {
                "cle-gemini" -> HttpWire(503, "{{service indisponible}}")
                "cle-groq" -> HttpWire(
                    200,
                    """{"choices":[{"message":{"content":"Salut, Groq ici."}}]}""",
                )
                else -> HttpWire(401, "clé inconnue")
            }
        }
        val registry = AiEngineRegistry(keys = keys, http = exchange)

        val gemini = registry.probe(AiEngineRegistry.GEMINI)
        assertEquals(false, gemini.ok, "Gemini est en panne dans ce scénario")
        val groq = registry.probe(AiEngineRegistry.GROQ)
        assertTrue(groq.ok, "Groq doit répondre avec sa propre clé")
        assertTrue(used.contains("cle-gemini"), "la clé Gemini a été lue")
        assertTrue(used.contains("cle-groq"), "la clé Groq a été lue et utilisée")
        assertEquals(listOf("cle-gemini"), used.takeWhile { it == "cle-gemini" }.distinct())
    }

    @Test
    fun `la cascade bascule vraiment sur le moteur suivant`() = runTest {
        // Deux fournisseurs factices, sans réseau ni délai réel : le premier
        // échoue en panne passagère, le second répond — la réponse est marquée
        // comme venant d'un repli.
        val failing = object : AIProvider {
            override val id = "panne"
            override val isAvailable = true
            override suspend fun complete(request: AIRequest): AiResult =
                AiResult.failure(AIError.HTTP, id)
        }
        val working = object : AIProvider {
            override val id = "groq"
            override val isAvailable = true
            override suspend fun complete(request: AIRequest): AiResult =
                AiResult.success(AIReply(text = "Salut, Groq ici.", provider = id))
        }
        val manager = AIManager(primary = failing, fallbacks = listOf(working))
        val result = manager.complete(AIRequest(userMessage = "salut"))
        assertTrue(result is AiResult.Success, "résultat inattendu : $result")
        val success = result as AiResult.Success
        assertEquals("groq", success.reply.provider)
        assertTrue(success.reply.usedFallback, "la réponse vient bien d'un repli")
    }
}
