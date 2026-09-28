package com.nexus.assistant.ai

/**
 * Contrat unique de tout fournisseur IA de Nexus (Gemini aujourd'hui,
 * Groq / xAI demain). NexusBrain ne connaît jamais que cette interface :
 * ajouter un fournisseur ne modifie pas le cerveau.
 *
 * Un fournisseur non implémenté doit se déclarer [isAvailable] = false et
 * ne jamais prétendre fonctionner (même honnêteté que les NexusTool).
 */
interface AIProvider {
    /** Identifiant stable du fournisseur (ex: "gemini"). */
    val id: String

    /** false tant que le fournisseur n'est pas réellement implémenté. */
    val isAvailable: Boolean

    /**
     * Envoie la requête neutralisée et retourne un résultat typé.
     * Les implémentations gèrent leur propre HTTP, timeout et mapping d'erreurs.
     */
    suspend fun complete(request: AIRequest): AiResult
}
