# Nexus — document de conception (Phase 2)

> Version 0.1.7 · octobre 2026 · ce document décrit l'état **réel** du code,
> pas l'état souhaité. Ce qui n'est pas vérifié est dit tel quel (voir §11).

## 1. Objectif et contraintes

Nexus est un assistant Android **francophone**, utilisable à la voix et au
clavier, qui doit rester utile **sans réseau** et ne jamais faire une action
dangereuse sans que l'utilisateur le sache.

Contraintes qui structurent tout le reste :

| Contrainte | Conséquence dans le code |
|---|---|
| Téléphone seul, pas de serveur | tout le raisonnement local est en Kotlin pur, testable en JVM |
| Pas de shell, pas de fichiers projet sur l'appareil | pas de hooks, pas de MCP, pas d'écriture de fichiers : les « compétences » sont des prompts bornés |
| Réseau parfois absent | chemins locaux d'abord, IA en secours, messages explicites quand rien n'est disponible |
| Action physique (appel, SMS, réglage) = risque | `SecurityPolicy` + confirmation utilisateur, jamais d'action muette |
| Prompt mobile (budget mémoire) | ≤ 900 caractères par compétence, plafond de compétences par appel |

## 2. Vue d'ensemble

141 fichiers Kotlin principaux, répartis en cinq couches plus la racine.

```
ui/        (29)  Compose : écran chat, écran voix, orbe, réglages, math
  modern/        NexusScreen, NexusViewModel (état + file d'attente), panneaux
  vocal/         VocalScreen, barres, onglets, surcouches, diagnostic
  orb/           moteur de l'orbe, styles, palette, sélecteur
  math/          rendu des formules
core/      (56)  le cerveau, sans Android
  local/         intents hors-ligne, réponse nettoyée, stockage, modèle local
  agent/         rôles spécialistes, plan, exécution, droits d'outils
  skill/         catalogue de compétences (adaptées d'ECC), sélection
  tools/         commandes rapides, garde-fous, agenda, contacts, appareil
  security/      SecurityPolicy : ce qui est interdit sans confirmation
  math/ vision/ web/ messages/   LaTeX→Unicode, scan de code, texte web, Gmail
ai/        (14)  fournisseurs IA, itérations de retry, clés chiffrées, prompts
voice/     (17)  session vocale, TTS/STT, barge-in, appel, mot de veille
android/   (21)  tout ce qui touche au système : exécution, notifications,
                 écoute d'écran, batterie, réseau, exécuteur de tâches
racine/     (4)  MainActivity, NexusApp, CrashLog, point d'entrée
```

Règle de dépendance : `core` ne connaît ni Compose ni Android (il compile en
JVM pure, d'où les 742 tests). `ai` et `voice` dépendent de `core` et du
système. `android` est la **seule** couche qui exécute des gestes réels.
`ui` ne fait que demander : elle appelle le ViewModel, qui appelle `core`.

## 3. Chemin d'une demande

```
texte ou parole
   │
   ├─ ResponseText.nettoyage des artefacts (marqueurs, préfixes de rôle, LaTeX)
   ├─ NexusGuards / ScamDetector  (un lien piégé est signalé avant tout)
   ├─ LocalIntentEngine + QuickCommands   ← chemin local prioritaire
   │      heure, alarme, rappel, calcul, météo locale, appareil, traduction…
   │      une réponse locale nette ne déclenche AUCUN appel IA
   ├─ SpecialistRouter  (« agent revue : … », « mission : … »)
   │      → SkillSelector choisit ≤ 2 compétences pour le rôle
   │      → SpecialistPrompts construit le prompt (rôle + compétences)
   │      → SpecialistRunner envoie à l'IA (aucun outil transmis)
   ├─ sinon : chemin historique (NexusPrompts + AIManager)
   │
   └─ réponse → ResponseText.clean() → affichage / synthèse vocale
```

Deux arbres de décision, une seule source de vérité pour la compréhension :
`AiTaskKind` (produit par le parseur de commandes) sert à la fois au routage
des rôles et aux réponses locales — il n'existe pas de second détecteur
parallèle.

## 4. Couche locale (hors-ligne)

- `core/local/LocalIntentEngine.kt` : gros moteur d'intents (≈ 1 200 lignes),
  pur, qui couvre le vocabulaire réel d'un téléphone : temps, calculs,
  agenda, appareil, secours, traduction de base.
- `core/tools/QuickCommands.kt` : parseur de commandes et d'`AiTaskKind`.
- `core/local/NexusStore.kt` : historique, préférences et mémoire de travail,
  sérialisés (kotlinx.serialization) — pas de base de données, un seul fichier.
- `core/local/ResponseText.kt` : nettoyeur de réponse qui **n'invente jamais**
  : marqueurs internes, préfixes de rôle, HTML, phrases répétées, espaces.
  Renvoie la version d'origine si le nettoyage viderait tout.

## 5. Couche IA

- `AIManager` (façade) → `AiEngines` (choix du moteur) → `GeminiProvider` ou
  `OpenAiCompatProvider` (un seul format de requête pour tous les compatibles).
- `AiRetry` : politesses d'erreur (429/5xx avec backoff, timeout), testé.
- `SecureApiKeyStore` : clés chiffrées (Android Keystore), jamais en clair.
- `prompts/NexusPrompts.kt` et `prompts/SpecialistPrompts.kt` : prompts
  versionnés et testés (longueur, langue, absence de consignes parasites).
- Tout appel IA est ** borné ** : pas de boucle ouverte, une réponse par
  demande, échec visible par l'utilisateur.

## 6. Rôles et compétences (apport ECC)

`core/agent` = les six rôles (`DEVELOPER`, `DEBUGGER`, `PLANNER`, `TESTER`,
`REVIEWER`, `RESEARCHER`) et leur sélection (`SpecialistRegistry`,
`SpecialistRouter`, `SpecialistRunner`).

`core/skill` = dix compétences adaptées d'Everything Claude Code (MIT, voir
`ECC-NOTICE.md`) : analyse avant action, vérification, sécurité, TDD,
auto-évaluation, Kotlin, architecture Android, échecs silencieux,
recherche de doc, planification. Aucun fichier ECC n'est copié : les
démarches sont réécrites en français, bornées à 900 caractères, sans shell,
sans hooks, sans MCP.

Sélection déterministe (`SkillSelector`) : socle du rôle, puis compétences
déclenchées par **mot entier** (`Words` : frontières Unicode, casse et
accents ignorés, pluriel toléré), plafond de 2. Deux appels identiques
donnent le même résultat — testable.

État réel des droits d'outils (`ToolGrant`) : `filter()` **n'est appelé nulle
part en production**. La protection vient de l'absence de chemin d'exécution
(`AIRequest` n'a aucun champ outil). Le plafond est verrouillé par tests :
aucun outil autre que `read_screen` dans une fiche, aucun champ outil ajouté
sans filtre à l'entrée.

## 7. Sécurité

- `core/security/SecurityPolicy.kt` : liste blanche de ce qui est interdit
  sans confirmation explicite (appel, SMS, suppression, réglage système).
- `core/tools/NexusGuards.kt` : `ScamDetector` (raccourcisseur, IP réelle
  bornée à [0,255], tirets, extension trompeuse, drapeaux à mot entier) et
  rapports d'espace/historique — verdict prudent, jamais « antivirus ».
- `ConfirmationAnswer` : la confirmation est explicite ou elle n'existe pas.
- `CrashLog` : une erreur ne tue pas l'application, elle est racontée.

## 8. Voix

`voice/` : `VoiceSession` pilote l'écoute, la fin de parole
(`SpeechEndDetector`), le barge-in (on peut couper la parole de l'assistant),
le mode appel (`CallModePolicy`, `VoiceCallService`), le mot de veille
(`WakeWordService`), la détection d'activité (`VoiceActivityDetector`) et la
synthèse (`TTSManager` / `AndroidTTSManager`, `SpokenText` pour ce qui se
dit vraiment à voix haute).

## 9. Android

`android/` est la seule couche qui agit : `AndroidActionExecutor` (exécution
des gestes), `AndroidGatewaysImpl` (passerelles système), notification,
réponse rapide (`NexusReplyReceiver`), écoute de notifications, économiseur
de batterie, moniteur réseau, exécuteur de tâches de fond. Chaque passerelle
a une interface dans `core` et une implémentation ici — c'est ce qui rend le
cœur testable.

## 10. Tests

- **742 tests JVM, 77 classes, 0 échec** (`./gradlew testDebugUnitTest`).
- 1 test instrumenté (navigation Compose) : compile, **non exécuté** ici
  (aucun appareil adb sur l'hôte de build).
- Style : noms de tests ASCII, assertions sur le comportement observable,
  tests de non-régression des échecs corrigés (les corrections 0.1.6 et
  0.1.7 ont chacune leurs tests qui échouaient avant et passent après).
- Ce qui n'est jamais testé en JVM : le rendu Compose, la voix réelle, le
  matériel — dit explicitement dans chaque livrable (`NON VÉRIFIÉ`).

## 11. Limites connues

1. Instrumenté non exécuté : parcours visuels à dérouler à la main.
2. Les rôles spécialistes n'ont **aucun outil** : ils conseillent, ils
   n'exécutent pas (volontaire, cf. §6).
3. Requêtes IA sans streaming (affichage d'un bloc) : le texte arrive d'un
   coup, l'orbe annonce l'attente.
4. Pas de base de données : l'historique grossit dans un fichier, à surveiller
   au-delà de quelques milliers d'entrées.
5. APK de debug (signature debug), à signer proprement avant toute
   distribution.

## 12. Pistes (au-delà de la Phase 2)

- Exécuter réellement l'instrumenté sur un appareil (navigation + voix).
- Brancher `ToolGrant.filter()` sur le premier outil réellement donné à un
  rôle, exactement à ce point d'entrée.
- Streaming des réponses IA et affichage progressif.
- Signer la 0.1.8 en release et publier un axe de mises à jour.
- Faire tourner la page de tests du voix (`VoiceSessionTest`) contre un
  vrai flux microphone, pas seulement des horodatages simulés.
