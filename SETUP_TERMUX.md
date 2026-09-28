# Nexus — Phase A/B : installation et première compilation sur le Redmi

## 1. Préparer Termux

Dans Termux :

```
pkg update && pkg upgrade -y
pkg install -y git openjdk-17 wget unzip
```

Vérifie Java :
```
java -version
```
Doit afficher une version 17.

## 2. Récupérer le SDK Android (ligne de commande uniquement)

```
pkg install -y android-tools
mkdir -p ~/android-sdk/cmdline-tools
cd ~/android-sdk/cmdline-tools
wget https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
unzip commandlinetools-linux-11076708_latest.zip
mv cmdline-tools latest
```

Ajoute au `~/.bashrc` :
```
export ANDROID_HOME=$HOME/android-sdk
export PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools
```
Puis :
```
source ~/.bashrc
```

Installe les paquets nécessaires :
```
sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-34" "build-tools;34.0.0"
```

## 3. Récupérer le projet Nexus

Crée un dépôt Git (GitHub) et pousse ce dossier `nexus/` dedans, ou copie-le directement dans Termux via `termux-setup-storage` puis `cp -r`.

```
cd ~
git clone <URL_DE_TON_DEPOT> nexus
cd nexus
```

## 4. Ajouter le Gradle Wrapper

Ce squelette ne contient pas encore `gradlew` (le wrapper). Dans le dossier `nexus/`, lance :
```
gradle wrapper --gradle-version 8.7
```
(si `gradle` n'est pas installé : `pkg install gradle`)

## 5. Première compilation

```
./gradlew assembleDebug
```

Si ça compile sans erreur, l'APK se trouve dans :
```
app/build/outputs/apk/debug/app-debug.apk
```

## 6. Installer sur le Redmi

```
adb install app/build/outputs/apk/debug/app-debug.apk
```
(nécessite le débogage USB activé, ou `pkg install termux-api` + installation locale du fichier APK directement depuis le gestionnaire de fichiers si pas d'ADB)

## Ce que contient ce premier squelette

- Projet Android Kotlin + Jetpack Compose, package `com.nexus.assistant`
- Écran unique avec le "Nexus Core" (cercle violet), les 5 états (IDLE/LISTENING/THINKING/SPEAKING/EXECUTING), une zone de conversation, et un champ de saisie texte
- Réponse simulée pour l'instant (pas encore branché à Gemini/Groq/xAI — c'est la Phase D/E suivante)
- Permissions déclarées dans le manifeste : internet, micro, démarrage auto, affichage par-dessus, foreground service (pas encore toutes utilisées, elles seront activées phase par phase)

## Prochaine étape (Phase D/E)

Brancher `NexusBrain` + `AI Manager` (Gemini en premier fournisseur) pour remplacer la réponse simulée par une vraie réponse IA.
