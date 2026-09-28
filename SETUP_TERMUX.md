# Nexus — build et installation (mise à jour Phase B′)

## Ce qui a changé (Phase B′)

- Wrapper Gradle inclus (`./gradlew`, Gradle 8.9) — plus besoin d'installer Gradle
- AGP 8.7.3 / Kotlin 2.0.21 / compileSdk 35 / targetSdk 35
- Icônes launcher générées (`mipmap-*` : cercle violet néon sur fond noir)
- `.gitignore` ajouté (`local.properties`, `build/`, APK…)
- Build local vérifié : `./gradlew assembleDebug` produit `app/build/outputs/apk/debug/app-debug.apk`

## Prérequis

- JDK 17 (`pkg install openjdk-17`)
- SDK Android avec `platforms;android-35` + `build-tools;35.0.0`, licences acceptées
- `local.properties` à la racine du projet (non commité) :
  ```
  sdk.dir=/chemin/vers/android-sdk
  ```
- Sur machine aarch64 (Termux/Termux-proot) : l'aapt2 fourni par AGP est x86_64.
  Ajouter dans `~/.gradle/gradle.properties` (hors projet) :
  ```
  android.aapt2FromMavenOverride=/chemin/vers/android-sdk/build-tools/35.0.0/aapt2
  ```
  (le aapt2 du SDK 35 fonctionne ici via qemu-x86_64-static)

## Compiler

```
./gradlew assembleDebug --no-daemon
```

APK produit : `app/build/outputs/apk/debug/app-debug.apk`

## Installer sur le téléphone

```
adb install app/build/outputs/apk/debug/app-debug.apk
```

ou copier l'APK dans la mémoire du téléphone et l'ouvrir depuis le gestionnaire de fichiers.

## GitHub Actions

Le workflow `.github/workflows/build.yml` compile l'APK à chaque push sur `main`
et le publie en artefact téléchargeable (`nexus-debug-apk`). Le wrapper est
utilisé directement — aucune config supplémentaire requise sur le runner.

## État actuel (honnête)

- ✅ Compilé localement, APK vérifié (package `com.nexus.assistant`, MainActivity launchable)
- ✅ UI : Nexus Core + 5 états + conversation + saisie texte
- ⚠️ Réponse du chat **simulée** — la Phase D (NexusBrain) et la Phase E (IA réelle) viennent ensuite
