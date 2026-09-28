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
