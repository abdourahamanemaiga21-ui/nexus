package com.nexus.assistant.ai

/**
 * Source abstraite de la clé API d'un fournisseur. L'implémentation réelle
 * (SecureApiKeyStore) chiffre la clé avec Android Keystore ; les tests
 * injectent leur propre source en mémoire. Aucune clé ne transite dans le
 * code, Git, gradle.properties versionné, les logs ou les tests.
 */
fun interface ApiKeyProvider {
    /** Retourne la clé du fournisseur, ou null si absente/non configurée. */
    fun getApiKey(providerId: String): String?
}

/**
 * Écriture des clés API depuis les réglages. L'implémentation Android
 * (SecureApiKeyStore) chiffre la clé avec Android Keystore ; les tests
 * injectent une source en mémoire. Aucune clé ne transite en clair ailleurs.
 */
interface ApiKeyAdmin : ApiKeyProvider {
    /** Enregistre (chiffrée) la clé d'un fournisseur. */
    fun saveApiKey(providerId: String, apiKey: String)

    /** Supprime la clé enregistrée d'un fournisseur. */
    fun clearApiKey(providerId: String)

    /** Une clé est-elle disponible pour ce fournisseur ? */
    fun hasApiKey(providerId: String): Boolean
}
