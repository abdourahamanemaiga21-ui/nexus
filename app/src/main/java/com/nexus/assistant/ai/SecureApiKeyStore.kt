package com.nexus.assistant.ai

import android.content.Context
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.Properties
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stockage local sécurisé des clés API des moteurs IA (Gemini, Groq, xAI,
 * OpenAI, OpenRouter, Mistral, DeepSeek, Cerebras, Anthropic).
 *
 * - La clé est chiffrée (AES-GCM) par une clé Android Keystore non exportable
 *   et stockée chiffrée dans les préférences privées de l'app : rien en clair
 *   dans l'APK, ni dans Git, ni dans les logs.
 * - Alternative développement : un fichier local non versionné
 *   (ai-secrets.properties, présent dans .gitignore) peut fournir la clé.
 *
 * Aucune valeur de clé n'est jamais journalisée : seules des méta-informations
 * (présence, longueur) sont exposées.
 */
class SecureApiKeyStore private constructor(
    private val readEncrypted: (String) -> String?,
    private val writeEncrypted: (String, String) -> Unit,
    private val removeEncrypted: (String) -> Unit,
    private val localProperties: Properties?,
) : ApiKeyAdmin {

    /** Importe une clé pour un fournisseur (chiffrement Keystore puis stockage). */
    override fun saveApiKey(providerId: String, apiKey: String) {
        require(apiKey.isNotBlank()) { "clé vide pour $providerId" }
        writeEncrypted(providerId, encrypt(apiKey))
    }

    /** Indique si une clé est disponible pour ce fournisseur. */
    override fun hasApiKey(providerId: String): Boolean = getApiKey(providerId) != null

    /** Supprime la clé stockée d'un fournisseur. */
    override fun clearApiKey(providerId: String) = removeEncrypted(providerId)

    /**
     * Clé du fournisseur : d'abord le stockage chiffré, sinon le fichier local
     * non versionné (gemini.api_key=..., groq.api_key=..., xai.api_key=...,
     * openai.api_key=..., etc. — un bloc par moteur).
     * Retourne null si absent.
     *
     * Limite connue : tant que le fichier local est présent dans les assets de
     * l'application, il fait repli et peut donc faire réapparaître une clé que
     * l'utilisateur vient d'effacer. Supprimer ce fichier (après l'import
     * automatique vers le stockage chiffré) lève cette ambiguïté et retire la
     * clé de l'APK.
     */
    override fun getApiKey(providerId: String): String? {
        readEncrypted(providerId)?.let { stored ->
            return runCatching { decrypt(stored) }.getOrNull()
        }
        // Repli dev : fichier local non commité (ai-secrets.properties).
        return localProperties?.getProperty("$providerId.api_key")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    // --- Chiffrement AES-GCM via Android Keystore ---------------------------

    private fun keystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance("AES")
        generator.init(256)
        return generator.generateKey().also {
            keyStore.setEntry(
                KEY_ALIAS,
                KeyStore.SecretKeyEntry(it),
                null,
            )
        }
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val data = Base64.decode(stored, Base64.NO_WRAP)
        val iv = data.copyOfRange(0, IV_SIZE)
        val payload = data.copyOfRange(IV_SIZE, data.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(payload), Charsets.UTF_8)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "nexus_ai_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_SIZE = 12
        private const val TAG_BITS = 128

        /** Suffixe d'un secret local : `<moteur>.api_key=...`. */
        internal const val SUFFIX = ".api_key"

        /**
         * Usine Android : clés chiffrées dans les préférences privées de l'app.
         *
         * Si un ai-secrets.properties local (non versionné) est présent, ses
         * clés sont reprises UNE FOIS dans le stockage chiffré. Sans cet
         * import, supprimer ce fichier — seul moyen de ne plus embarquer la
         * clé dans l'APK — couperait l'IA de l'utilisateur. Une clé déjà
         * enregistrée via les réglages n'est jamais écrasée.
         */
        fun create(context: Context): SecureApiKeyStore {
            val prefs = context.getSharedPreferences("nexus_ai_keys", Context.MODE_PRIVATE)
            val localProps = runCatching {
                context.assets.open("ai-secrets.properties").use { Properties().apply { load(it) } }
            }.getOrNull()

            val store = SecureApiKeyStore(
                readEncrypted = { id -> prefs.getString(prefKey(id), null) },
                writeEncrypted = { id, value -> prefs.edit().putString(prefKey(id), value).apply() },
                removeEncrypted = { id -> prefs.edit().remove(prefKey(id)).apply() },
                localProperties = localProps,
            )

            localProps?.let { props ->
                // « déjà chiffrée » (et non « clé disponible ») : le repli sur
                // le fichier ferait croire à tort qu'une clé est enregistrée.
                val stored = { id: String -> prefs.getString(prefKey(id), null) != null }
                localKeysToImport(props, stored).forEach { (id, value) ->
                    runCatching { store.saveApiKey(id, value) }
                }
            }
            return store
        }

        /**
         * Clés à reprendre d'un fichier de secrets local, filtrées et triées :
         * entrée `<moteur>.api_key`, valeur non vide, et aucune clé déjà
         * chiffrée (on n'écrase jamais un réglage de l'utilisateur).
         *
         * Fonction pure, testée en JVM : aucun chiffrement, aucun Android.
         */
        internal fun localKeysToImport(
            props: Properties,
            alreadyStored: (String) -> Boolean,
        ): List<Pair<String, String>> = props.stringPropertyNames()
            .filter { it.endsWith(SUFFIX) }
            .sorted()
            .mapNotNull { name ->
                val id = name.removeSuffix(SUFFIX).trim()
                val value = props.getProperty(name)?.trim().orEmpty()
                if (id.isEmpty() || value.isEmpty() || alreadyStored(id)) null else id to value
            }

        private fun prefKey(providerId: String) = "key_$providerId"
    }
}
