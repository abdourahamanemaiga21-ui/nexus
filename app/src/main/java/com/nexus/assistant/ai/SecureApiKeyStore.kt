package com.nexus.assistant.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.nexus.assistant.CrashLog
import java.io.File
import java.security.KeyStore
import java.util.Properties
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Chiffrement d'une clé API avant stockage.
 *
 * Isolé derrière cette interface pour deux raisons : le Keystore Android
 * n'existe pas en test JVM, et la vérification aller-retour (chiffrer puis
 * relire) doit être éprouvée sans appareil.
 */
internal interface KeyCipher {
    /** Chiffre une clé ; lève une exception si le Keystore refuse. */
    fun encrypt(plain: String): String

    /** Déchiffre une valeur stockée ; lève une exception si elle est illisible. */
    fun decrypt(sealed: String): String
}

/**
 * Stockage local sécurisé des clés API des moteurs IA (Gemini, Groq, xAI,
 * OpenAI, OpenRouter, Mistral, DeepSeek, Cerebras, Anthropic).
 *
 * - La clé est chiffrée (AES-GCM) par une clé Android Keystore non exportable
 *   et stockée chiffrée dans les préférences privées de l'app : rien en clair
 *   dans l'APK, ni dans Git, ni dans les logs.
 * - Une clé n'est déclarée enregistrée que si elle se RELIT à l'identique.
 *   Sans ce contrôle, un Keystore qui rend une clé différente à chaque appel
 *   donnait « Clé enregistrée » puis « aucune clé » : l'enregistrement
 *   semblait ne pas fonctionner, alors qu'il était silencieusement perdu.
 * - Un fichier PRIVÉ de l'application (filesDir/ai-secrets.properties, jamais
 *   empaqueté dans l'APK) peut fournir des clés à l'installation : elles sont
 *   importées UNE FOIS dans le stockage chiffré, puis ce fichier n'est plus
 *   consulté. Une clé effacée depuis les réglages reste donc effacée.
 *   Aucun secret n'est livré dans les assets de l'application.
 *
 * Aucune valeur de clé n'est jamais journalisée : seules des méta-informations
 * (présence, longueur) et la cause d'un échec sont exposées.
 */
internal class SecureApiKeyStore internal constructor(
    private val readEncrypted: (String) -> String?,
    private val writeEncrypted: (String, String) -> Boolean,
    private val removeEncrypted: (String) -> Unit,
    private val cipher: KeyCipher = KeystoreCipher(),
    /** Journal technique : jamais la clé, seulement la cause d'un échec. */
    private val log: (String) -> Unit = {},
) : ApiKeyAdmin {

    /** Fournisseurs dont l'échec de déchiffrement a déjà été journalisé. */
    private val reportedFailures = mutableSetOf<String>()

    /**
     * Importe une clé pour un fournisseur (chiffrement Keystore puis stockage).
     *
     * Écriture, puis relecture et déchiffrement : la clé n'est dite
     * enregistrée que si elle revient intacte. Un échec est levé, jamais
     * maquillé en succès.
     */
    override fun saveApiKey(providerId: String, apiKey: String) {
        require(apiKey.isNotBlank()) { "clé vide pour $providerId" }
        val sealed = try {
            cipher.encrypt(apiKey)
        } catch (e: Exception) {
            log("chiffrement impossible pour $providerId : ${describeKeyError(e)}")
            throw IllegalStateException("chiffrement impossible pour $providerId", e)
        }
        check(writeEncrypted(providerId, sealed)) {
            log("écriture refusée pour $providerId")
            "écriture refusée pour $providerId"
        }
        val reread = runCatching { readEncrypted(providerId)?.let { cipher.decrypt(it) } }
        if (reread.getOrNull() != apiKey) {
            val why = reread.exceptionOrNull()?.let { describeKeyError(it) } ?: "valeur relue différente"
            log("relecture impossible pour $providerId : $why")
            throw IllegalStateException("relecture impossible pour $providerId")
        }
        // Méta-information seulement : la longueur, jamais la clé.
        log("clé $providerId enregistrée (${apiKey.length} caractères)")
    }

    /** Indique si une clé est disponible pour ce fournisseur. */
    override fun hasApiKey(providerId: String): Boolean = getApiKey(providerId) != null

    /** Supprime la clé stockée d'un fournisseur. */
    override fun clearApiKey(providerId: String) = removeEncrypted(providerId)

    /**
     * Clé du fournisseur, lue UNIQUEMENT dans le stockage chiffré. Retourne
     * null si aucune clé n'est enregistrée ou si le déchiffrement échoue.
     *
     * Aucun repli sur ai-secrets.properties ici : ce fichier est importé une
     * seule fois dans [create]. Un repli ferait réapparaître une ancienne clé
     * après un effacement depuis les réglages.
     */
    override fun getApiKey(providerId: String): String? {
        val stored = readEncrypted(providerId) ?: return null
        return runCatching { cipher.decrypt(stored) }.onFailure { e ->
            // Une seule ligne par fournisseur : la cause exacte, sans la clé.
            if (reportedFailures.add(providerId)) {
                log("déchiffrement impossible pour $providerId : ${describeKeyError(e)}")
            }
        }.getOrNull()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"

        /** Ancienne entrée (clé importée, potentiellement inutilisable). */
        private const val LEGACY_KEY_ALIAS = "nexus_ai_key"

        /** Suffixe d'un secret local : `<moteur>.api_key=...`. */
        internal const val SUFFIX = ".api_key"

        /**
         * Usine Android : clés chiffrées dans les préférences privées de l'app.
         *
         * Un fichier ai-secrets.properties placé dans le dossier PRIVÉ de
         * l'application (jamais dans les assets, donc jamais dans l'APK) est
         * repris UNE FOIS dans le stockage chiffré. Une clé déjà enregistrée
         * via les réglages n'est jamais écrasée. Sans ce fichier — le cas
         * normal — l'utilisateur saisit sa clé dans les réglages.
         */
        fun create(context: Context): SecureApiKeyStore {
            val prefs = context.getSharedPreferences("nexus_ai_keys", Context.MODE_PRIVATE)
            val log: (String) -> Unit = { line -> CrashLog.event(context, line) }
            val localProps = runCatching {
                File(context.filesDir, "ai-secrets.properties")
                    .inputStream()
                    .use { Properties().apply { load(it) } }
            }.getOrNull()

            val store = SecureApiKeyStore(
                readEncrypted = { id -> prefs.getString(prefKey(id), null) },
                // commit() (et non apply()) : la clé doit être sur le disque
                // AVANT que l'écran des réglages se ferme ou que l'activité
                // soit tuée. apply() écrivait en tâche de fond, d'où des clés
                // qui semblaient enregistrées mais disparaissaient au
                // redémarrage. commit() est synchrone et renvoie le succès.
                writeEncrypted = { id, value ->
                    prefs.edit().putString(prefKey(id), value).commit()
                },
                removeEncrypted = { id -> prefs.edit().remove(prefKey(id)).commit() },
                cipher = KeystoreCipher(log),
                log = log,
            )
            // Ancienne clé Keystore : inutile désormais, et sa présence ne doit
            // pas laisser croire qu'un ancien chiffré est encore lisible.
            runCatching {
                KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                    .deleteEntry(LEGACY_KEY_ALIAS)
            }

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

/** Cause d'une erreur en une ligne, sans aucune donnée de la clé. */
internal fun describeKeyError(error: Throwable): String {
    val root = generateSequence(error) { it.cause }.last()
    val message = root.message?.take(160)?.replace("\n", " ").orEmpty()
    return "${root.javaClass.simpleName}${if (message.isEmpty()) "" else ": $message"}"
}

/**
 * Chiffrement AES-GCM par une clé Android Keystore non exportable.
 *
 * La clé est GÉNÉRÉE par le Keystore (`KeyGenParameterSpec`) et non importée :
 * une clé générée ailleurs puis rangée par `setEntry` n'est pas exploitable sur
 * tous les appareils — le Keystore la rend alors absente, une nouvelle clé est
 * créée à chaque appel, et les valeurs déjà chiffrées deviennent illisibles.
 */
internal class KeystoreCipher(
    private val log: (String) -> Unit = {},
) : KeyCipher {

    private val lock = Any()

    override fun encrypt(plain: String): String = synchronized(lock) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
    }

    override fun decrypt(sealed: String): String = synchronized(lock) {
        val data = Base64.decode(sealed, Base64.NO_WRAP)
        require(data.size > IV_SIZE) { "valeur chiffrée trop courte" }
        val iv = data.copyOfRange(0, IV_SIZE)
        val payload = data.copyOfRange(IV_SIZE, data.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(TAG_BITS, iv))
        String(cipher.doFinal(payload), Charsets.UTF_8)
    }

    /** Clé du Keystore, créée à la première utilisation (ou après réparation). */
    private fun keystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = runCatching { keyStore.getKey(KEY_ALIAS, null) as? SecretKey }
            .getOrElse { e ->
                log("Keystore illisible (${describeKeyError(e)}) : clé recréée")
                runCatching { keyStore.deleteEntry(KEY_ALIAS) }
                null
            }
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "nexus_ai_key_v2"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val TAG_BITS = 128
    }
}
