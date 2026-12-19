package com.nexus.assistant.core.skill

import com.nexus.assistant.core.Words

/**
 * Catalogue des compétences embarquées dans Nexus.
 *
 * Origine : transcriptions **adaptées** d'Everything Claude Code (ECC, MIT) —
 * voir `ECC-NOTICE.md`. Rien n'est copié depuis le harnais Claude Code : les
 * commandes, hooks et serveurs MCP d'ECC sont inutilisables sur Android, seules
 * les démarches (analyse d'impact, vérification, revue, TDD…) sont reprises,
 * réécrites en consignes courtes et bornées.
 *
 * Catalogue compilé en Kotlin, pas en `assets/` : pas de parseur YAML ajouté,
 * tout est testable en JVM et rien ne peut être chargé depuis un fichier
 * modifiable à chaud.
 */
object SkillCatalog {

    /**
     * Toutes les compétences connues, dans l'ordre du catalogue.
     * `lazy` : les fiches sont déclarées plus bas dans l'objet, une simple
     * initialisation de propriété lirait des `val` pas encore affectées.
     */
    val all: List<NexusSkill> by lazy {
        listOf(
            analyseAvantAction,
            verification,
            securite,
            tdd,
            autoEvaluation,
            kotlinAndroid,
            androidArchitecture,
            erreursSilencieuses,
            rechercheDoc,
            planification,
        )
    }

    private val byId: Map<String, NexusSkill> by lazy { all.associateBy { it.id } }

    fun byId(id: String): NexusSkill? = byId[id]

    /**
     * Compétences dont un mot-clé apparaît comme **mot entier** dans [input],
     * dans l'ordre du catalogue (déterministe : pas de hasard, pas de score
     * flottant). Frontières de mots, casse et accents gérés par [Words].
     */
    fun triggeredBy(input: String): List<NexusSkill> {
        if (input.isBlank()) return emptyList()
        return all.filter { skill -> Words.containsAny(input, skill.keywords) }
    }

    // --- Analyse ---------------------------------------------------------------

    private val analyseAvantAction = NexusSkill(
        id = "analyse-avant-action",
        titleFr = "Analyse avant action",
        titleEn = "Analyse before acting",
        summaryFr = "Cartographier l'impact réel avant de modifier quoi que ce soit.",
        summaryEn = "Map the real impact before changing anything.",
        sourceEcc = "skills/change-impact",
        keywords = listOf(
            "modifie", "modifier", "refactor", "refactorer", "impact", "migration",
            "remplace", "remplacer",
            "renomme", "renommer", "architecture", "effet de bord", "risque",
        ),
        instructions = """
            Avant de proposer une modification, établis le périmètre avec les éléments FOURNIS (code collé, écran lu, extrait) :
            1. point d'entrée touché et appelants probables ;
            2. données et formats qui changent (champs, sérialisation, préférences) ;
            3. interface publique (signature, contrat, commande) et ses consommateurs ;
            4. tests existants qui couvrent la zone, et ceux à ajouter ;
            5. risque (faible/moyen/élevé), effet irréversible, retour arrière possible.
            Ne déduis jamais une dépendance d'un nom de dossier : sans preuve, écris « non vérifié ».
            Reste en lecture seule : aucune action Android, aucun fichier modifié.
            Termine par une liste courte « À vérifier : … ».
        """.trimIndent(),
        successCriteria = listOf(
            "périmètre et fichiers cités explicitement",
            "dépendances appuyées sur une preuve, ou marquées non vérifiées",
            "risque et retour arrière indiqués",
        ),
    )

    // --- Vérification ----------------------------------------------------------

    private val verification = NexusSkill(
        id = "verification",
        titleFr = "Vérification",
        titleEn = "Verification",
        summaryFr = "Six contrôles, chacun avec un verdict honnête : OK, ÉCHEC ou NON EXÉCUTÉ.",
        summaryEn = "Six checks, each with an honest verdict: OK, FAIL or NOT RUN.",
        sourceEcc = "skills/verification-loop",
        keywords = listOf(
            "vérifie", "verifie", "vérifier", "verifier", "test", "tests", "test unitaire",
            "compile", "compiler",
            "build", "gradle", "régression", "regression", "lint",
        ),
        instructions = """
            Vérifie ce qui est réellement vérifiable, et dis le reste.
            Pour chaque ligne, un verdict explicite : OK / ÉCHEC / NON EXÉCUTÉ.
            1. compilation ou analyse de types (si une sortie t'est fournie) ;
            2. tests exécutés : lesquels, combien, résultats ;
            3. lint et avertissements connus ;
            4. secrets en clair, journaux de données personnelles ;
            5. diff relu : effets de bord, cas limites, gestion d'erreur.
            Interdit : affirmer qu'un test, un build ou un lint a tourné si tu ne l'as pas vu. Nexus ne lance rien sur Android : si la preuve manque, écris NON EXÉCUTÉ et la commande exacte à lancer (par exemple ./gradlew testDebugUnitTest).
            Termine par un tableau court Build / Tests / Sécurité / Diff, puis « Reste à faire ».
        """.trimIndent(),
        successCriteria = listOf(
            "chaque contrôle a un verdict explicite",
            "aucune exécution inventée",
            "commandes à lancer fournies quand la preuve manque",
        ),
    )

    // --- Sécurité --------------------------------------------------------------

    private val securite = NexusSkill(
        id = "securite",
        titleFr = "Revue de sécurité",
        titleEn = "Security review",
        summaryFr = "Chercher les failles réelles, classées par gravité, avec un correctif minimal.",
        summaryEn = "Find real flaws, ranked by severity, with a minimal fix.",
        sourceEcc = "skills/security-review, skills/safety-guard",
        keywords = listOf(
            "sécurité", "securite", "fuite", "clé", "cle", "secret", "injection",
            "permission", "auth", "authentification", "sécuriser", "securiser",
            "chiffre", "chiffrer", "chiffrement",
            "confidentialité", "arnaque",
        ),
        instructions = """
            Passe le code fourni au crible, du plus grave au moins grave :
            - secrets en clair (clé, jeton, mot de passe) et journaux qui les exposent ;
            - entrées non validées (intents, deep links, WebView, chemins, SQL, shell) ;
            - permissions Android trop larges, composants exportés sans garde, données en clair ;
            - chiffrement maison ou mal utilisé, aléa non cryptographique ;
            - actions destructrices (suppression, envoi, paiement) sans confirmation.
            Pour chaque constat : gravité (critique/élevée/moyenne/faible), emplacement, correctif minimal, et ce qui reste à vérifier.
            N'invente aucune faille : sans preuve dans le code fourni, classe en « à vérifier ».
            Ne demande jamais une clé API et ne la répète jamais dans la réponse.
        """.trimIndent(),
        successCriteria = listOf(
            "constats classés par gravité avec emplacement",
            "correctif minimal par constat",
            "aucun secret répété dans la réponse",
        ),
    )

    // --- Tests -----------------------------------------------------------------

    private val tdd = NexusSkill(
        id = "tdd",
        titleFr = "Test d'abord",
        titleEn = "Test first",
        summaryFr = "Rouge → vert → refactor, sans jamais affaiblir une assertion.",
        summaryEn = "Red → green → refactor, never weakening an assertion.",
        sourceEcc = "skills/tdd-workflow, rules/kotlin/testing",
        // « rouge » / « vert » retirés (0.1.7) : jargon TDD qui se déclenchait
        // dans n'importe quelle phrase de couleur (« la peinture est rouge »).
        keywords = listOf("tdd", "test unitaire", "test qui échoue", "couverture"),
        instructions = """
            Applique le cycle rouge → vert → refactor sur le code fourni :
            1. choisis UN comportement observable, écris le test qui échoue (rouge) et explique pourquoi il échoue aujourd'hui ;
            2. écris le plus petit changement qui le fait passer (vert) ;
            3. nettoie sans changer le comportement, puis relance mentalement les tests.
            Règles : un test = une assertion de comportement, structure Given/When/Then, pas de mock d'une logique interne, jamais affaiblir une assertion pour faire passer un test.
            Si l'environnement de test n'est pas fourni, dis-le et donne le test complet à exécuter, avec la commande Gradle.
            Termine par : tests ajoutés, tests non couverts, prochaine étape.
        """.trimIndent(),
        successCriteria = listOf(
            "test rouge décrit avant le correctif",
            "plus petit changement possible",
            "aucune assertion affaiblie",
        ),
    )

    private val autoEvaluation = NexusSkill(
        id = "auto-evaluation",
        titleFr = "Auto-évaluation",
        titleEn = "Self-evaluation",
        summaryFr = "Noter sa propre réponse sur 5 axes, avec une preuve par note.",
        summaryEn = "Score your own answer on 5 axes, with evidence per score.",
        sourceEcc = "skills/agent-self-evaluation",
        keywords = listOf("auto-évalue", "auto-evalue", "note ta réponse", "qualité de ta réponse"),
        instructions = """
            Évalue ta propre réponse sur 5 axes, chacun noté de 1 à 5 :
            - exactitude (faits et API corrects) ;
            - complétude (tout ce qui était demandé) ;
            - clarté ;
            - actionnabilité (on peut agir tout de suite) ;
            - concision.
            Règle de preuve : toute note inférieure à 5 cite l'élément manquant ou faux, en une phrase. Pas de note 5 sans preuve.
            N'invente pas de reproche pour paraître modeste, et ne félicite pas : montre l'écart.
            Termine par la seule amélioration qui change le résultat.
        """.trimIndent(),
        successCriteria = listOf(
            "cinq axes notés",
            "preuve citée pour chaque note inférieure à 5",
            "une amélioration concrète proposée",
        ),
    )

    // --- Kotlin / Android ------------------------------------------------------

    private val kotlinAndroid = NexusSkill(
        id = "kotlin-android",
        titleFr = "Kotlin et Android",
        titleEn = "Kotlin and Android",
        summaryFr = "Kotlin idiomatique, coroutines structurées, Compose sans piège de recomposition.",
        summaryEn = "Idiomatic Kotlin, structured concurrency, Compose without recomposition traps.",
        sourceEcc = "skills/kotlin-patterns, skills/kotlin-coroutines-flows, rules/kotlin",
        keywords = listOf("kotlin", "compose", "coroutine", "flow", "suspend", "viewmodel"),
        instructions = """
            Code Kotlin/Android idiomatique et sûr :
            - immuabilité par défaut (val, data class, copy) ; null-safety sans !! ;
            - scellés (sealed interface) pour les états et les erreurs, when exhaustif ;
            - coroutines structurées : pas de GlobalScope, annulation relayée (rethrow CancellationException), IO sur Dispatchers.IO ;
            - Flow : stateIn avec le scope du cycle de vie, pas de collecte dans un composable sans LaunchedEffect ;
            - Compose : état remonté, clés stables, pas de calcul lourd en recomposition, effets dans LaunchedEffect/DisposableEffect ;
            - pas de blocage du thread principal, pas de Context fuité dans un singleton.
            Signale la version de Kotlin/Compose supposée et ce qui dépend de la plateforme.
        """.trimIndent(),
        successCriteria = listOf(
            "aucune annulation avalée",
            "état et erreurs modélisés sans exception nue",
            "version supposée annoncée",
        ),
    )

    private val androidArchitecture = NexusSkill(
        id = "android-architecture",
        titleFr = "Architecture Android",
        titleEn = "Android architecture",
        summaryFr = "Séparer présentation, domaine et données avant d'ajouter du code.",
        summaryEn = "Separate presentation, domain and data before adding code.",
        sourceEcc = "skills/android-clean-architecture",
        // « couche » / « module » conservés : en mots entiers ils ne se
        // déclenchent plus dans une phrase quelconque contenant ces lettres.
        keywords = listOf("couche", "module", "clean", "repository", "use case", "domaine"),
        instructions = """
            Sépare les responsabilités avant de proposer du code :
            - présentation (Compose/ViewModel) : état et intention, aucune règle métier ;
            - domaine : modèles purs, cas d'usage, aucune classe Android ;
            - données : implémentations (stockage, réseau) derrière une interface.
            Vérifie : dépendances dans un seul sens, pas d'Android dans le domaine, pas d'accès direct au stockage depuis l'UI, erreurs modélisées (succès/échec typés) plutôt qu'exceptions non gérées.
            Signale toute violation observée dans le code fourni, avec le plus petit correctif.
            Ne propose pas de nouvelle couche sans besoin démontré : préfère étendre l'existant.
        """.trimIndent(),
        successCriteria = listOf(
            "sens des dépendances vérifié",
            "violations citées avec un correctif minimal",
            "aucune couche ajoutée sans besoin",
        ),
    )

    // --- Erreurs ---------------------------------------------------------------

    private val erreursSilencieuses = NexusSkill(
        id = "erreurs-silencieuses",
        titleFr = "Erreurs silencieuses",
        titleEn = "Silent failures",
        summaryFr = "Repérer les échecs masqués : catch vide, repli qui invente, résultat ignoré.",
        summaryEn = "Spot hidden failures: empty catch, inventing fallbacks, ignored results.",
        sourceEcc = "agents/silent-failure-hunter, skills/error-handling",
        keywords = listOf("catch", "exception", "erreur silencieuse", "fallback", "avale", "avaler", "ignore l'erreur"),
        instructions = """
            Traque les échecs qui ne se voient pas :
            - catch vide, catch qui renvoie une valeur par défaut sans le dire ;
            - repli (fallback) qui masque une panne (réponse inventée, écran vide, zéro) ;
            - résultat ignoré (Boolean non lu, Result non traité) ;
            - erreur technique affichée brute à l'utilisateur, ou message optimiste avant le résultat réel ;
            - nouvelle tentative sans limite, ou sans délai progressif.
            Pour chaque cas : où, quel symptôme pour l'utilisateur, correctif (message honnête, statut typé, remontée de l'erreur, limite d'essais).
            Ne remplace pas une erreur par un succès supposé : signale, ne masque pas.
        """.trimIndent(),
        successCriteria = listOf(
            "chaque cas localisé",
            "symptôme utilisateur décrit",
            "correctif qui remonte l'erreur au lieu de la masquer",
        ),
    )

    // --- Documentation ---------------------------------------------------------

    private val rechercheDoc = NexusSkill(
        id = "recherche-doc",
        titleFr = "Recherche et documentation",
        titleEn = "Research and documentation",
        summaryFr = "Répondre sur une API avec des faits vérifiables, jamais inventés.",
        summaryEn = "Answer API questions with verifiable facts, never invented.",
        sourceEcc = "agents/docs-lookup, skills/codebase-onboarding",
        keywords = listOf("documentation", "doc", "api", "version", "librairie", "bibliothèque", "référence", "lien"),
        instructions = """
            Réponds sur une bibliothèque ou une API avec des faits vérifiables :
            1. si un lien est fourni, appuie-toi sur son contenu réel (Nexus l'a téléchargé) et cite la section ;
            2. sinon, dis clairement que tu réponds de mémoire, avec la version supposée ;
            3. n'invente ni nom de fonction, ni paramètre, ni numéro de version ;
            4. distingue ce qui est vérifié, ce qui est probable, ce qui reste à vérifier ;
            5. termine par la commande ou la page exacte à consulter pour confirmer.
            Pour du code, donne un exemple minimal compilable et signale les imports.
        """.trimIndent(),
        successCriteria = listOf(
            "source citée ou réponse déclarée de mémoire",
            "aucune API inventée",
            "moyen de vérification indiqué",
        ),
    )

    // --- Planification ---------------------------------------------------------

    private val planification = NexusSkill(
        id = "planification",
        titleFr = "Planification",
        titleEn = "Planning",
        summaryFr = "Découper en étapes vérifiables, avec dépendances, risques et retour arrière.",
        summaryEn = "Split into verifiable steps with dependencies, risks and rollback.",
        sourceEcc = "agents/planner, skills/plan-orchestrate, skills/blueprint",
        keywords = listOf("plan", "planifie", "planifier", "étape", "etape", "découpe", "découper", "feuille de route", "par où commencer"),
        instructions = """
            Transforme la demande en plan exécutable :
            1. reformule l'objectif et les critères de réussite observables ;
            2. liste les fichiers/modules touchés, avec la raison ;
            3. découpe en étapes ordonnées (max 8), chacune avec sa dépendance et son risque ;
            4. place les tests au bon endroit (avant ou juste après l'étape concernée) ;
            5. prévois le retour arrière pour toute étape irréversible.
            Une étape n'existe que si elle est vérifiable : si une information manque, marque-la « à confirmer » au lieu de l'inventer.
            N'écris pas de code dans le plan, sauf une signature indispensable.
        """.trimIndent(),
        successCriteria = listOf(
            "objectif et critères observables",
            "étapes ordonnées avec dépendance et risque",
            "tests et retour arrière prévus",
        ),
    )
}
