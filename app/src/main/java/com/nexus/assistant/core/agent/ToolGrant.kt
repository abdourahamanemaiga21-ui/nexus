package com.nexus.assistant.core.agent

/**
 * Droits d'outils d'un agent : liste blanche, **refus par défaut**.
 *
 * ÉTAT RÉEL (0.1.7) — à lire avant d'y toucher :
 *  - [filter] n'est appelé **nulle part en production** ; il n'existe aucun
 *    chemin par lequel un rôle spécialiste recevrait un outil (`AIRequest`
 *    n'a aucun champ outil, `SpecialistRunner.run()` n'en transmet aucun) ;
 *  - la protection vient donc de l'absence de chemin d'exécution, **pas** de
 *    ce filtre — un filtre jamais appelé ne protège rien de lui-même ;
 *  - [ToolGrant] est aujourd'hui une **déclaration d'intention** lue par le
 *    prompt (`SpecialistPrompts.toolsLine`) et par l'utilisateur (réglages),
 *    pas un mécanisme actif. Les tests de garde de `ToolGrantTest` échouent si
 *    un outil autre que `read_screen` apparaît dans une fiche, ou si un champ
 *    outil est ajouté à `AIRequest` sans filtre.
 *
 * Si un outil est un jour branché sur un rôle, [filter] devra être appliqué
 * **exactement à ce point d'entrée** : un outil absent de [allowed] n'est pas
 * seulement ignoré, il est retiré de la table fournie à [AgentRunner], donc
 * une étape qui le demande échoue proprement (« Outil inconnu ») au lieu de
 * s'exécuter avec des droits qu'elle n'a pas.
 *
 * Même alors, un rôle spécialiste ne reçoit au plus que des outils de
 * LECTURE ([READ_ONLY] = `read_screen`). Aucune action Android, aucun envoi,
 * aucun paiement, aucune suppression : ces gestes restent dans l'agent device
 * existant, derrière [SecurityPolicy] et la confirmation utilisateur.
 */
class ToolGrant(val allowed: Set<String>) {

    /** Vrai si [tool] est explicitement autorisé (casse et espaces ignorés). */
    fun allows(tool: String): Boolean = tool.trim().lowercase() in allowed

    /**
     * Table d'outils réduite aux seuls droits accordés.
     * Fonction **inutilisée en production** aujourd'hui (voir la doc de la
     * classe) ; les tests de garde en prouvent le comportement.
     */
    fun <T> filter(tools: Map<String, T>): Map<String, T> = tools.filterKeys { allows(it) }

    /** Aucun outil : le cas par défaut des rôles purement conseil. */
    val isEmpty: Boolean get() = allowed.isEmpty()

    /** Noms autorisés, triés (diagnostic et tests). */
    fun names(): List<String> = allowed.sorted()

    override fun toString(): String = "ToolGrant(${names()})"

    companion object {
        /** Aucun outil : le rôle ne peut rien déclencher. */
        val NONE = ToolGrant(emptySet())

        /** Lecture seule : regarder l'écran, jamais agir dessus. */
        val READ_ONLY = ToolGrant(setOf("read_screen"))

        /** Table vide de droits : utile pour les tests et les démonstrations. */
        fun of(vararg tools: String): ToolGrant = ToolGrant(tools.map { it.trim().lowercase() }.toSet())
    }
}
