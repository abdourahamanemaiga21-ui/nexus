# Nexus — Compilation via GitHub Actions

## 1. Créer le dépôt

Sur github.com (depuis le navigateur du téléphone) : crée un nouveau dépôt vide, par exemple `nexus`. Ne coche rien (pas de README, pas de .gitignore) pour éviter les conflits.

## 2. Configurer Git dans Termux

```
pkg install -y git
git config --global user.name "Abdourahamane"
git config --global user.email "ton-email@exemple.com"
```

## 3. Créer un token d'accès GitHub

Sur GitHub : Settings → Developer settings → Personal access tokens → Generate new token (classic), coche la case "repo". Copie le token, tu ne le reverras plus.

## 4. Pousser le projet

Dézippe `nexus-phase-a-b.zip` dans Termux, puis :

```
cd ~/nexus
git init
git add .
git commit -m "Phase A/B : squelette Nexus + workflow GitHub Actions"
git branch -M main
git remote add origin https://github.com/<TON_PSEUDO>/nexus.git
git push -u origin main
```

Quand Git demande le mot de passe, colle le **token**, pas ton mot de passe GitHub.

## 5. Suivre la compilation

Va sur ton dépôt GitHub → onglet "Actions". Le workflow "Build Nexus APK" démarre automatiquement après le push. Ça prend 2 à 4 minutes.

## 6. Télécharger l'APK

Une fois le workflow terminé (coche verte) : clique dessus → en bas de la page, section "Artifacts" → télécharge `nexus-debug-apk`. C'est un zip contenant `app-debug.apk`.

## 7. Installer sur le Redmi

Télécharge le zip directement depuis le navigateur du téléphone, extrais-le, ouvre `app-debug.apk` avec le gestionnaire de fichiers pour l'installer (autorise "sources inconnues" si demandé).

## À chaque modification du code

```
git add .
git commit -m "description du changement"
git push
```
Le workflow relance automatiquement et régénère l'APK.
