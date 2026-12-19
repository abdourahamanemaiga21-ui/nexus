#!/usr/bin/env bash
# Installe et lance Nexus sur un appareil connecté en ADB.
#
# Usage :
#   ./install.sh                 # construit puis installe l'APK debug
#   ./install.sh --no-build      # installe l'APK déjà construit
#
# Débogage sans fil : active « Débogage sans fil » sur le téléphone, puis
#   adb pair <IP>:<PORT> <code>
#   adb connect <IP>:<PORT>
set -euo pipefail

cd "$(dirname "$0")"
APK="app/build/outputs/apk/debug/app-debug.apk"
PACKAGE="com.nexus.assistant"
ACTIVITY="$PACKAGE/.MainActivity"

if [[ "${1:-}" != "--no-build" ]]; then
  ./gradlew :app:assembleDebug
fi

if [[ ! -f "$APK" ]]; then
  echo "APK introuvable : $APK" >&2
  echo "Lance ./gradlew :app:assembleDebug" >&2
  exit 1
fi

adb start-server >/dev/null 2>&1 || true

if ! adb get-state >/dev/null 2>&1; then
  # Pas d'ADB : sur le téléphone lui-même (Termux), l'installation passe par
  # l'installateur système, qui demande une confirmation à l'écran. On copie
  # l'APK dans Téléchargements et on ouvre cette fenêtre.
  if command -v termux-open >/dev/null 2>&1; then
    VERSION=$(grep -o 'versionName *= *"[^"]*"' app/build.gradle.kts | cut -d'"' -f2)
    DEST="/sdcard/Download/Nexus-${VERSION:-dev}-debug.apk"
    if [ -w /sdcard/Download ]; then
      cp "$APK" "$DEST"
      echo "APK copié dans $DEST"
    fi
    termux-open --content-type application/vnd.android.package-archive "$(realpath "$APK")"
    echo "Fenêtre d'installation ouverte : confirme « Installer » sur le téléphone."
    echo "Vérification ensuite :"
    echo "  pm path $PACKAGE && stat -c %s \$(pm path $PACKAGE | cut -d: -f2)"
    exit 0
  fi
  echo "Aucun appareil ADB connecté." >&2
  echo "Active le débogage USB (ou sans fil), puis :" >&2
  echo "  adb connect <IP>:<PORT>" >&2
  echo "Vérifie avec : adb devices" >&2
  exit 2
fi

echo "Installation de $APK…"
adb install -r "$APK"

echo "Lancement de Nexus…"
adb shell am start -n "$ACTIVITY" >/dev/null

echo "OK : $PACKAGE installé et lancé."
