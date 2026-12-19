package com.nexus.assistant.core.skill

/**
 * Une compétence Nexus : un savoir-faire réutilisable, **distinct d'un outil**.
 *
 * Un outil agit sur le téléphone ; une compétence dit *comment raisonner*
 * (analyse avant action, vérification, revue de sécurité…). Elle est
 * sélectionnée par un [com.nexus.assistant.core.agent.SpecialistSpec], jamais
 * par l'IA elle-même : le modèle ne peut donc pas s'inventer une compétence
 * ni élargir ses droits.
 *
 * Les [instructions] sont rédigées en français comme consignes internes : la
 * langue de la RÉPONSE reste fixée par `NexusPrompts.buildSystemPrompt`
 * (français ou anglais), donc une compétence ne casse pas le mode anglais.
 *
 * [allowedTools] est une liste blanche : vide = la compétence n'exige aucun
 * outil. Elle ne peut que RESTREINDRE les outils du rôle qui l'utilise, jamais
 * en ajouter (voir [com.nexus.assistant.core.agent.ToolGrant]).
 *
 * [sourceEcc] et [licence] conservent l'attribution du texte adapté
 * (Everything Claude Code, MIT) ; voir `ECC-NOTICE.md` à la racine du dépôt.
 */
data class NexusSkill(
    /** Identifiant stable, en minuscules avec tirets (référencé par les rôles). */
    val id: String,
    val titleFr: String,
    val titleEn: String,
    /** Une phrase, affichable dans les réglages. */
    val summaryFr: String,
    val summaryEn: String,
    /** Consignes internes (≤ [MAX_INSTRUCTIONS] caractères). */
    val instructions: String,
    /** Outils que cette compétence autorise en plus (liste blanche). */
    val allowedTools: Set<String> = emptySet(),
    /** Ce qui prouve que la compétence a été correctement appliquée. */
    val successCriteria: List<String>,
    /** Mots-clés d'activation automatique dans la demande de l'utilisateur. */
    val keywords: List<String> = emptyList(),
    /** Fichier source ECC dont les consignes sont adaptées. */
    val sourceEcc: String,
    /** Licence du texte source (MIT par héritage de la licence racine ECC). */
    val licence: String = "MIT",
) {
    init {
        require(id.matches(ID_PATTERN)) { "identifiant de compétence invalide : $id" }
        require(successCriteria.isNotEmpty()) { "compétence $id sans critère de réussite" }
    }

    fun title(fr: Boolean): String = if (fr) titleFr else titleEn

    fun summary(fr: Boolean): String = if (fr) summaryFr else summaryEn

    companion object {
        /** Plafond d'une compétence : une consigne courte tient dans le prompt. */
        const val MAX_INSTRUCTIONS = 900

        private val ID_PATTERN = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")
    }
}
