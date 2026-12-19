package com.nexus.assistant.core.agent

/**
 * Fiche d'un spécialiste : ce qu'il doit faire, avec quelles compétences,
 * quels outils et ce qui prouve qu'il a réussi.
 *
 * [skills] référence des identifiants de [com.nexus.assistant.core.skill.SkillCatalog] ;
 * l'ordre est significatif (la première compétence est la plus structurante).
 */
data class SpecialistSpec(
    val specialist: Specialist,
    /** Consigne interne, une à deux phrases (jamais affichée telle quelle). */
    val mission: String,
    /** Compétences de base, dans l'ordre d'application. */
    val skills: List<String>,
    /**
     * Droits d'outils : liste blanche, refus par défaut — **déclaration**
     * lue par le prompt, pas un filtre appliqué (aucun outil n'arrive au
     * modèle ; voir [ToolGrant]).
     */
    val tools: ToolGrant,
    /** Ce que le rapport final doit prouver. */
    val successCriteria: List<String>,
)

/**
 * Registre des spécialistes embarqués.
 *
 * Volontairement statique et pur Kotlin : ajouter un rôle = ajouter une entrée
 * ici (et une valeur dans [Specialist]) ; aucun autre fichier à modifier, ce
 * qui rend l'extension prévisible et testable.
 *
 * Droits — état réel (0.1.7) : [SpecialistSpec.tools] n'est aujourd'hui lu
 * que par le prompt (`SpecialistPrompts.toolsLine`) : **aucun rôle ne reçoit
 * d'outil exécutable**, car `AIRequest` n'a pas de champ outil. La valeur
 * `ToolGrant.READ_ONLY` est donc une **déclaration d'intention** (« ce rôle
 * ne devrait voir que l'écran »), pas un filtre appliqué — voir `ToolGrant`.
 *
 * Dans tous les cas, aucun rôle ne peut appeler, envoyer, installer, payer ou
 * supprimer : ces actions restent dans l'agent device, avec confirmation.
 */
class SpecialistRegistry {

    fun all(): List<SpecialistSpec> = Specialist.entries.map { spec(it) }

    fun spec(role: Specialist): SpecialistSpec = when (role) {
        Specialist.DEVELOPER -> SpecialistSpec(
            specialist = role,
            mission = "Produis le code demandé, complet et exécutable, ou explique précisément le " +
                "changement à faire. Tu ne l'exécutes jamais et tu ne prétends jamais l'avoir testé.",
            skills = listOf(
                "kotlin-android",
                "erreurs-silencieuses",
                "analyse-avant-action",
                "android-architecture",
            ),
            tools = ToolGrant.NONE,
            successCriteria = listOf(
                "code complet (imports et cas limites) ou changement décrit précisément",
                "hypothèses et limites annoncées",
                "aucune exécution prétendue",
            ),
        )

        Specialist.DEBUGGER -> SpecialistSpec(
            specialist = role,
            mission = "Identifie la cause réelle de l'erreur à partir de la trace ou du code fourni, " +
                "propose le correctif minimal, puis la prévention. Si l'information manque, demande-la.",
            skills = listOf("erreurs-silencieuses", "analyse-avant-action", "tdd"),
            tools = ToolGrant.READ_ONLY,
            successCriteria = listOf(
                "cause identifiée, pas seulement le symptôme",
                "correctif minimal et localisé",
                "prévention (test ou garde) proposée",
            ),
        )

        Specialist.PLANNER -> SpecialistSpec(
            specialist = role,
            mission = "Découpe l'objectif en étapes vérifiables : fichiers concernés, dépendances, " +
                "risques et ordre d'exécution. Aucun code complet dans le plan.",
            skills = listOf("planification", "analyse-avant-action"),
            tools = ToolGrant.NONE,
            successCriteria = listOf(
                "étapes ordonnées et vérifiables",
                "dépendances et risques indiqués",
                "aucune étape ou fichier inventé",
            ),
        )

        Specialist.TESTER -> SpecialistSpec(
            specialist = role,
            mission = "Conçois et vérifie les tests qui prouvent le comportement demandé. " +
                "Tu ne déclares jamais un test réussi sans preuve observable.",
            skills = listOf("tdd", "verification", "kotlin-android"),
            tools = ToolGrant.NONE,
            successCriteria = listOf(
                "cas nominal et cas limites couverts",
                "aucune assertion affaiblie",
                "preuve fournie, ou NON EXÉCUTÉ assumé",
            ),
        )

        Specialist.REVIEWER -> SpecialistSpec(
            specialist = role,
            mission = "Relis le code fourni : exactitude, sécurité, lisibilité, erreurs probables. " +
                "Tu rapportes et tu proposes, tu ne réécris pas tout le projet.",
            skills = listOf("securite", "verification", "analyse-avant-action"),
            tools = ToolGrant.READ_ONLY,
            successCriteria = listOf(
                "constats classés par gravité, avec emplacement",
                "correctif minimal par constat",
                "ce qui n'a pas pu être vérifié est dit",
            ),
        )

        Specialist.RESEARCHER -> SpecialistSpec(
            specialist = role,
            mission = "Réponds sur une API, une bibliothèque ou un sujet technique avec des faits " +
                "vérifiables et leur source, en distinguant le vérifié du probable.",
            skills = listOf("recherche-doc", "auto-evaluation"),
            tools = ToolGrant.READ_ONLY,
            successCriteria = listOf(
                "source citée, ou réponse déclarée de mémoire",
                "aucune API ni version inventée",
                "moyen de vérification indiqué",
            ),
        )
    }
}
