# Installation, Lancement et Validation — AURA Desktop Tauri (Windows ARM64 et x64)

## Prerequis systeme
- **Windows 11 ARM64** (cible prioritaire, binaire natif `aarch64-pc-windows-msvc`) ou **Windows 10/11 x64** (`x86_64-pc-windows-msvc`).
- **Microsoft Edge WebView2 Runtime** (preinstalle sous Windows 11).
- Un acces reseau au backend FastAPI AURA (`https://...`) et a l'instance Supabase Auth associee.

## Recuperer l'artefact depuis GitHub Actions (sans release automatique)
1. Ouvrir l'onglet **Actions** du depot `tibo00000/AURA` et selectionner le workflow **AURA Desktop Tauri CI** (`.github/workflows/desktop-tauri-ci.yml`).
2. Ouvrir le dernier run reussi sur la branche cible (`feat/desktop-tauri` ou `main`).
3. Dans la section **Artifacts**, telecharger :
   - `aura-desktop-windows-arm64-nsis` pour un PC Windows 11 ARM64 ;
   - `aura-desktop-windows-x64-nsis` pour un PC Windows x64.
4. Extraire l'archive ZIP telechargee : elle contient l'installeur NSIS (`AURA Tauri (Preview)_*_arm64-setup.exe` ou `x64-setup.exe`) ainsi que l'executable autonome `aura-desktop-tauri.exe`.

## Cohabitation garantie avec l'ancienne application AURA JVM
`AURA Tauri (Preview)` utilise un nom produit, un `identifier`, un binaire, des raccourcis et des dossiers utilisateurs strictement separes de l'ancien client JVM (`desktopApp/`) :

| Element Windows | Ancienne app AURA JVM | Nouvelle app AURA Tauri (Preview) |
| :--- | :--- | :--- |
| Nom affiche & desinstallation (`HKCU\...\Uninstall`) | `AURA` (`upgradeUuid` MSI) | `AURA Tauri (Preview)` (`HKCU\...\Uninstall\AURA Tauri (Preview)`) |
| Identifiant applicatif (`BundleId` / `AppUserModelId`) | `AURA` (`com.aura.music.desktop.MainKt`) | `com.aura.music.desktop.tauri` |
| Dossier d'installation (`currentUser`) | `%LOCALAPPDATA%\AURA` | `%LOCALAPPDATA%\AURA Tauri (Preview)` |
| Executable principal | `AURA.exe` | `aura-desktop-tauri.exe` |
| Raccourcis Bureau & Menu Demarrer | `AURA.lnk` | `AURA Tauri (Preview).lnk` |
| Donnees applicatives & cache WebView2 | `%USERPROFILE%\.aura\` (`aura.db`, `tokens.dpapi`, `instance.lock`) & `%LOCALAPPDATA%\AURA\updates` | `%LOCALAPPDATA%\com.aura.music.desktop.tauri\` (`secure\vault.dpapi`, `cache\streams`, `EBWebView`) |

## Installation et lancement
1. Executer l'installeur NSIS `AURA Tauri (Preview)_0.1.0_arm64-setup.exe` (mode `currentUser`, aucune elevation administrateur requise ; n'ecrase ni `%LOCALAPPDATA%\AURA` ni `%USERPROFILE%\.aura\`).
2. Lancer **AURA Tauri (Preview)** depuis le menu Demarrer ou directement via `aura-desktop-tauri.exe`.
3. Au premier demarrage :
   - Ouvrir **Parametres** si l'URL backend FastAPI, l'URL Supabase ou la cle anon ne sont pas deja preconfigurees.
   - Cliquer sur **Tester `/health`** pour confirmer la joignabilite du backend (temps de reponse en ms).
   - Se connecter avec votre email et mot de passe Supabase sur l'ecran d'accueil ou dans **Parametres**.

## Distinction stricte : tests automatises vs validation manuelle Windows ARM64

| Type de verification | Portee couverte | Preuve apportee |
| :--- | :--- | :--- |
| **Tests automatises** (`npm test`, `cargo test`, `pytest`) | Invariants de file d'attente (`queueManager`), chiffrement DPAPI (`vault.dpapi`), masquage des secrets, renouvellement JWT sur `401` (serveur TCP mock), proxy `aurastream` (Range `200`/`206`/`416`, octets magiques, eviction LRU 250 Mio, revocation tickets), sante API backend | Validite logique sans dependance reseau externe ni UI reelle |
| **Compilation CI / locale** (`tauri build`) | Generation du binaire PE natif `ARM64` / `x64` et du package NSIS | Ne prouve **jamais** a elle seule la lecture audio WebView2, les certificats TLS reels ni l'ergonomie |
| **Validation manuelle sur machine ARM64** | Demarrage reel sous Windows 11 ARM64, authentification contre le backend FastAPI reel, chargement de `/me/sync/files`, `/me/likes`, `/me/playlists`, streaming `<audio>` avec seek/pause, debranchement reseau (bandeau explicite), masquage System Tray | Validation bout-en-bout sur cible materielle et environnement reel |

## Protocole de test fonctionnel et de mesure d'empreinte (ARM64)
1. **Verification PE natif** : dans le Gestionnaire des taches Windows (`Details` -> colonne `Architecture`), verifier que `aura-desktop-tauri.exe` affiche `ARM64` (et non `x64` emule).
2. **Authentification & DPAPI** : fermer puis relancer AURA Tauri (Preview) ; la session doit rester active sans re-saisir le mot de passe et `%LOCALAPPDATA%\com.aura.music.desktop.tauri\secure\vault.dpapi` ne doit contenir aucun texte en clair.
3. **Lecture audio & navigation temporelle** : lancer un morceau Cloud, verifier l'absence de jeton dans les URL, deplacer le curseur de position a plusieurs endroits (`Range 206`) et enchainer avec un saut dans la file d'attente.
4. **Resilience hors-ligne** : couper temporairement le reseau ou renseigner une URL invalide ; l'application doit afficher le bandeau **Serveur indisponible** avec le bouton **Reessayer** sans figer l'interface.
5. **Mesure d'empreinte en arriere-plan (session de jeu)** :
   - Criteres cibles sur Windows 11 ARM64 (processus `aura-desktop-tauri.exe` + processus WebView2 associes) :
     - Fenetre ouverte en lecture inactive / navigation : RAM totale < 220 Mio, CPU moyen < 2 %.
     - Application reduite dans la barre systeme (clic sur `X`) pendant la lecture ou en pause : CPU moyen < 1 % (compteurs JS suspendus sur `aura://visibility-changed = false`), GPU WebView2 quasi nul, pas d'augmentation continue du Working Set sur 15 minutes.
   - Relevé reproductible sous PowerShell :
     ```powershell
     Get-Process aura-desktop-tauri, msedgewebview2 -ErrorAction SilentlyContinue |
       Measure-Object WorkingSet64, CPU -Sum
     ```
