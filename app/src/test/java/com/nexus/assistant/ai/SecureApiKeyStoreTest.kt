package com.nexus.assistant.ai

import java.io.ByteArrayInputStream
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tests de la reprise des clés d'un fichier de secrets local vers le stockage
 * chiffré (Android Keystore). Aucun chiffrement n'est exercé ici : seule la
 * fonction pure d'extraction est testée, ce qui suffit à garantir quelles
 * clés sont reprises — et surtout lesquelles ne le sont PAS.
 *
 * Aucune clé réelle n'apparaît dans ce fichier.
 */
class SecureApiKeyStoreTest {

    // --- Enregistrement d'une clé : aller-retour réel ---------------------

    /** Chiffrement factice : préfixe les valeurs, comme un vrai chiffré. */
    private class FakeCipher(
        private val sealer: (String) -> String = { "scelle:$it" },
        private val opener: (String) -> String = { it.removePrefix("scelle:") },
    ) : KeyCipher {
        override fun encrypt(plain: String) = sealer(plain)
        override fun decrypt(sealed: String) = opener(sealed)
    }

    /** Stockage en mémoire + journal capturé (aucune trace disque). */
    private class Harness(
        cipher: KeyCipher = FakeCipher(),
        private val acceptWrites: Boolean = true,
    ) {
        val stored = mutableMapOf<String, String>()
        val journal = mutableListOf<String>()
        val store = SecureApiKeyStore(
            readEncrypted = { stored[it] },
            writeEncrypted = { id, value ->
                if (acceptWrites) {
                    stored[id] = value
                    true
                } else {
                    false
                }
            },
            removeEncrypted = { stored.remove(it) },
            cipher = cipher,
            log = { journal += it },
        )
    }

    @Test
    fun `une cle enregistree se relit a l identique`() {
        val h = Harness()

        h.store.saveApiKey("gemini", "cle-gemini-123")

        assertEquals("cle-gemini-123", h.store.getApiKey("gemini"))
        assertTrue(h.store.hasApiKey("gemini"))
        // Le journal ne contient jamais la clé elle-même.
        assertTrue(h.journal.isNotEmpty())
        assertFalse(h.journal.any { it.contains("cle-gemini-123") })
    }

    @Test
    fun `une cle illisible a la relecture est refusee, pas annoncee enregistree`() {
        // Cas réel : le Keystore rend une clé différente à chaque appel, donc
        // le déchiffrement immédiat échoue. L'enregistrement doit échouer.
        val h = Harness(cipher = FakeCipher(opener = { error("clé Keystore différente") }))

        val failure = assertFailsWith<IllegalStateException> {
            h.store.saveApiKey("groq", "cle-groq-123")
        }
        assertTrue(failure.message!!.contains("relecture impossible"))
        // La cause exacte est journalisée, sans la clé.
        assertTrue(h.journal.any { it.contains("relecture impossible") })
        assertFalse(h.journal.any { it.contains("cle-groq-123") })
    }

    @Test
    fun `un chiffrement impossible est signale clairement`() {
        val h = Harness(cipher = FakeCipher(sealer = { error("Keystore indisponible") }))

        val failure = assertFailsWith<IllegalStateException> {
            h.store.saveApiKey("xai", "cle-xai")
        }
        assertTrue(failure.message!!.contains("chiffrement impossible"))
        assertTrue(h.journal.any { it.contains("Keystore indisponible") })
    }

    @Test
    fun `une ecriture refusee n enregistre rien`() {
        val h = Harness(acceptWrites = false)

        assertFailsWith<IllegalStateException> { h.store.saveApiKey("openai", "cle-openai") }
        assertTrue(h.stored.isEmpty())
    }

    @Test
    fun `une cle dechiffree de travers n est jamais retournee`() {
        val h = Harness(cipher = FakeCipher(opener = { error("mauvaise clé") }))
        h.stored["mistral"] = "scelle:cle-mistral"

        assertNull(h.store.getApiKey("mistral"))
        assertFalse(h.store.hasApiKey("mistral"))
    }

    @Test
    fun `effacer une cle la supprime vraiment`() {
        val h = Harness()
        h.store.saveApiKey("deepseek", "cle-deepseek")
        assertTrue(h.store.hasApiKey("deepseek"))

        h.store.clearApiKey("deepseek")

        assertFalse(h.store.hasApiKey("deepseek"))
        assertNull(h.store.getApiKey("deepseek"))
    }

    /** Charge un fichier de secrets factice (mêmes règles que Properties). */
    private fun props(vararg lines: String): Properties =
        Properties().apply { load(ByteArrayInputStream(lines.joinToString("\n").toByteArray())) }

    @Test
    fun `seules les entrees api_key non vides sont reprises`() {
        val props = props(
            "# Secrets locaux Nexus - NON versionne",
            "gemini.api_key=cle-gemini",
            "groq.api_key=  cle-groq  ",
            "xai.api_key=",
            "openai.api_key=",
            "autre.reglage=peu-importe",
        )

        val imported = SecureApiKeyStore.localKeysToImport(props) { false }

        // Les espaces autour de la clé sont nettoyés, le réglage sans rapport
        // et la clé vide sont ignorés.
        assertEquals(listOf("gemini" to "cle-gemini", "groq" to "cle-groq"), imported.sortedBy { it.first })
        assertEquals(2, imported.size)
    }

    @Test
    fun `une cle deja enregistree n est jamais ecrasee`() {
        val props = props("gemini.api_key=cle-du-fichier", "groq.api_key=cle-groq")

        val imported = SecureApiKeyStore.localKeysToImport(props) { id -> id == "gemini" }

        // Gemini a déjà une clé chiffrée : le réglage de l'utilisateur gagne.
        assertEquals(listOf("groq" to "cle-groq"), imported)
    }

    @Test
    fun `un fichier sans cle api n importe rien`() {
        val props = props("# commentaire", "texte.sans_suffixe=valeur", "")
        assertTrue(SecureApiKeyStore.localKeysToImport(props) { false }.isEmpty())
    }

    @Test
    fun `un identifiant vide est ignore`() {
        // « .api_key=valeur » : pas de moteur nommé, donc aucune clé exploitable.
        val props = props(".api_key=orpheline")
        assertTrue(SecureApiKeyStore.localKeysToImport(props) { false }.isEmpty())
    }

    @Test
    fun `tous les moteurs du catalogue peuvent etre repris`() {
        val ids = listOf(
            "gemini", "groq", "xai", "openai", "openrouter",
            "mistral", "deepseek", "cerebras", "anthropic",
        )
        val props = props(*ids.map { "$it.api_key=cle-$it" }.toTypedArray())

        val imported = SecureApiKeyStore.localKeysToImport(props) { false }

        assertEquals(ids.size, imported.size)
        assertEquals(ids.sorted(), imported.map { it.first }.sorted())
        assertFalse(imported.any { it.second.isBlank() })
    }

    @Test
    fun `les valeurs sont reprises telles quelles sans troncature`() {
        // Une clé longue (formes AQ.…, sk-…, etc.) doit ressortir intacte.
        val longue = "AQ." + "abcdefghij".repeat(6)
        val props = props("gemini.api_key=$longue")

        val imported = SecureApiKeyStore.localKeysToImport(props) { false }

        assertEquals(listOf("gemini" to longue), imported)
        assertEquals(longue.length, imported.single().second.length)
    }
}
