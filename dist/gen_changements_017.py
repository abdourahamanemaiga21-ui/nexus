#!/usr/bin/env python3
"""Construit dist/Nexus-0.1.7-CHANGEMENTS.txt (format identique à la 0.1.6)."""
import hashlib
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
DIST = ROOT / "dist"
SEP = "=" * 78
DASH = "-" * 78


def lines_of(text: str) -> int:
    return text.count("\n") if text.endswith("\n") else text.count("\n") + 1


def sha(path: pathlib.Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


HEADER = f"""NEXUS 0.1.7 - FICHIERS DU LOT (revue ECC)
{SEP}
Chantier de la 0.1.7 : les trois écarts relevés à la livraison 0.1.6 —
droits d'outils jamais appliqués, mots-clés cherchés en sous-chaîne, faux
positifs du détecteur d'arnaque.
{SEP}

CE QUI ÉTAIT CASSÉ
{DASH}
1) ToolGrant.filter() n'était appelé nulle part : la « table des droits » lue
   par le prompt et les réglages ne filtrait rien, et rien ne disait que c'était
   le cas. Un outil ajouté plus tard à un rôle serait passé tel quel.
2) SkillCatalog.triggeredBy() et SkillSelector.matches() cherchaient les
   mots-clés avec contains() insensible à la casse : « api » se déclenchait
   dans « rapide » et « capitale », « doc » dans « document », « plan » dans
   « planning ». Une phrase ordinaire partait avec un prompt de compétence
   qui n'avait rien à voir.
3) ScamDetector prenait tout quadruplet de forme IP pour une adresse IP
   (« 999.1.1.1 » déclenchait « adresse IP au lieu d'un domaine ») et cherchait
   ses drapeaux rouges en sous-chaîne (« crypto » dans « cryptographie »,
   « urgent » dans « urgentiste ») : des faux positifs sur du texte normal.

CE QUI A CHANGÉ
{DASH}
Nouveau module core/Words.kt : une seule détection « mot entier », partagée
par les trois endroits (ils ne peuvent plus diverger). Frontières Unicode,
casse et accents ignorés, pluriel français toléré (+s / +x), expressions
multi-mots (« test unitaire »), motifs mis en cache :

  Regex(\"\"\"(?<![\\p{{L}}\\p{{N}}])${{Regex.escape(mot)}}(?:s|x)?(?![\\p{{L}}\\p{{N}}])\"\"\")
      .containsMatchIn(motSansAccents)

SkillCatalog.triggeredBy() et SkillSelector.matches() passent par
Words.containsAny() ; ScamDetector passe par Words.contains() pour ses
drapeaux rouges, et son isIpv4() exige maintenant chaque octet dans [0, 255].

ToolGrant : doc « ÉTAT RÉEL (0.1.7) » qui dit noir sur blanc que filter()
n'est appelé nulle part en production et que la protection vient de l'absence
de chemin d'exécution, pas d'un filtre jamais exécuté. ToolGrantTest verrouille
le plafond : aucun outil autre que read_screen dans une fiche de rôle, aucun
champ outil ajouté à AIRequest sans filtre à l'entrée. ECC-NOTICE.md reprend le
même constat en clair. Seul changement dans app/build.gradle.kts : versionCode
8 / versionName 0.1.7 (un APK de même version est refusé par l'installateur).

PREUVE
{DASH}
Anciens comportements remis à la main dans les 3 fichiers de production, mêmes
tests exécutés (puis fichiers restaurés à l'identique, sha256 vérifié) :

./gradlew testDebugUnitTest --tests '*SkillCatalogTest' --tests '*SkillSelectorTest' \\
    --tests '*NexusGuardsTest' --tests '*WordsTest' --tests '*ToolGrantTest'
  BUILD FAILED in 2m 12s — 49 tests completed, 5 failed — code de sortie 1
    SkillCatalogTest > catalogue - sous chaine ne declenche aucune competence FAILED
    SkillSelectorTest > selection - une sous chaine n ajoute aucune competence FAILED
    NexusGuardsTest > un quadruplet hors bornes n est pas une adresse ip FAILED
    NexusGuardsTest > urgentiste n est pas une urgence FAILED
    NexusGuardsTest > crypto dans cryptographie ne declenche pas FAILED

Code rétabli (sha256 des 3 fichiers identiques aux fichiers livrés), mêmes 5
classes de tests :
  BUILD SUCCESSFUL in 1m 12s — code de sortie 0.

Gardes ajoutées ou élargies : WordsTest 6 tests, ToolGrantTest 9 tests,
NexusGuardsTest 16 tests, SkillSelectorTest 10 tests, SkillCatalogTest 8 tests.

ÉTAT GLOBAL APRÈS LA DERNIÈRE ÉDITION
{DASH}
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest
  code de sortie 0
  742 tests, 77 classes, 0 échec, 0 erreur, 0 ignoré (comptés dans les XML JUnit)
  (0.1.6 : 722 tests, 76 classes — soit +20 tests et +1 classe)
APK : archive de 176 entrées, signature debug validée par apksigner
  (build-tools 34.0.0, certificat Android Debug)
  versionName 0.1.7, versionCode 8
  sha256 8ea1ba59642dff4c9cb384d3af39a4d4e329d2f856f599d6401423f875de89a2

NON VÉRIFIÉ
{DASH}
- Aucun appareil adb sur cet hôte : le test instrumenté de navigation compile
  (assembleDebugAndroidTest OK) mais ne s'exécute pas. L'installation sur le
  téléphone est faite par l'installateur système : /data/app/.../base.apk
  (écrit le 25/10 à 21:11:53) a pour empreinte celle de l'APK livré, donc
  l'app tourne bien en 0.1.7 — mais les parcours visuels (chat, voix,
  « agent revue : ») restent à dérouler à la main.
- Le déclenchement reste à mot entier : une faute de frappe (« rapidement »)
  ne déclenche rien. C'est voulu — un déclenchement à tort coûte un appel IA.
- L'archive source reconstruit un APK qui n'est pas bit-à-bit identique (aucun
  APK ne l'est) : mêmes 176 entrées, même taille décompressée 56 337 153
  octets, empreinte différente. Vérifié ici : unzip + ./gradlew :app:assembleDebug
  sur /tmp/nexus-zip → BUILD SUCCESSFUL in 7m 28s (sdk.dir à renseigner dans
  local.properties, absent de l'archive à dessein).
{SEP}
"""

FILES = [
    "ECC-NOTICE.md",
    "app/build.gradle.kts",
    "app/src/main/java/com/nexus/assistant/core/Words.kt",
    "app/src/main/java/com/nexus/assistant/core/agent/ToolGrant.kt",
    "app/src/main/java/com/nexus/assistant/core/skill/SkillCatalog.kt",
    "app/src/main/java/com/nexus/assistant/core/skill/SkillSelector.kt",
    "app/src/main/java/com/nexus/assistant/core/tools/NexusGuards.kt",
    "app/src/test/java/com/nexus/assistant/core/WordsTest.kt",
    "app/src/test/java/com/nexus/assistant/core/agent/ToolGrantTest.kt",
    "app/src/test/java/com/nexus/assistant/core/skill/SkillCatalogTest.kt",
    "app/src/test/java/com/nexus/assistant/core/skill/SkillSelectorTest.kt",
    "app/src/test/java/com/nexus/assistant/core/tools/NexusGuardsTest.kt",
]

parts = [HEADER]

for rel in FILES:
    text = (ROOT / rel).read_text(encoding="utf-8")
    parts.append(
        f"\n{SEP}\nFICHIER: {rel}\n({lines_of(text)} lignes)\n{SEP}\n{text}"
    )

apk = DIST / "Nexus-0.1.7-debug.apk"
zipf = DIST / "Nexus-0.1.7-source.zip"
code = DIST / "Nexus-0.1.7-TOUT-LE-CODE.txt"

livrables = f"""
{SEP}
LIVRABLES
{SEP}
Tous les fichiers sont aussi copiés dans /sdcard/Download/ (partage facile).

dist/Nexus-0.1.7-debug.apk
  {apk.stat().st_size} octets
  sha256 {sha(apk)}
dist/Nexus-0.1.7-source.zip
  {zipf.stat().st_size} octets
  sha256 {sha(zipf)}
dist/Nexus-0.1.7-TOUT-LE-CODE.txt
  {code.stat().st_size} octets
  sha256 {sha(code)}
dist/Nexus-0.1.7-CHANGEMENTS.txt
  (ce fichier — son empreinte change dès qu'on le modifie)

L'archive source se reconstruit sans le dépôt :
  unzip Nexus-0.1.7-source.zip -d nexus && cd nexus
  echo "sdk.dir=..." > local.properties     (SDK Android requis)
  ./gradlew :app:assembleDebug
Vérifié ici : l'archive extraite produit un APK aux 176 mêmes entrées que celui
livré et la même taille décompressée (56 333 569 octets pour la 0.1.6,
56 337 153 octets pour la 0.1.7).
{SEP}
"""

parts.append(livrables)

out = DIST / "Nexus-0.1.7-CHANGEMENTS.txt"
out.write_text("".join(parts), encoding="utf-8")
print(f"{out} — {out.stat().st_size} octets, {lines_of(out.read_text(encoding='utf-8'))} lignes")
print(f"sha256 {sha(out)}")
