# ADR 008 - Client Bureau AURA Tauri 2 Online-Only (Windows ARM64 et x64)

## Statut
Accepte

## Contexte
Le client Bureau historique base sur Kotlin/JVM et Compose Multiplatform (`desktopApp/`, voir ADR 007) presentait une complexite elevee sur la machine cible Windows 11 ARM64 : runtime JVM lourd, base locale SQLite embarquee, logique de synchronisation de fichiers et consommation memoire importante en arriere-plan.

L'usage reel du client Bureau est celui d'un poste connecte s'appuyant sur le backend FastAPI comme source de verite unique.

## Decision
1. **Stack technique** : Construire le nouveau client Bureau dans `desktop-tauri/` avec **Tauri 2**, un backend natif **Rust**, et un frontend **React 19 + TypeScript + Vite 6**.
   - **Justification frontend** : React 19 + TypeScript sans framework metaserveur ni CSS-in-JS lourd minimise le bundle WebView2, offre une reactivite predictive sur les listes de bibliotheque et s'appuie sur une interface typage strict avec Vitest pour la logique de file d'attente.
2. **Modele exclusivement en ligne (Online-Only)** :
   - Suppression totale de l'indexation de fichiers locaux, de la base SQLite persistante de bibliotheque et de la synchronisation bidirectionnelle de fichiers audio sur Bureau.
   - Le backend FastAPI reste la source de verite pour la bibliotheque Cloud (`/me/sync/files`), les favoris (`/me/likes`), les playlists (`/me/playlists`), la recherche (`/search`) et le snapshot de lecture (`/me/playback-snapshot`).
3. **Architecture audio et securite zero-fuite** :
   - Authentification Supabase GoTrue executee cote Rust.
   - Stockage chiffre des jetons JWT et de la configuration via Windows DPAPI (`CryptProtectData` / `CryptUnprotectData`) dans `%LOCALAPPDATA%\com.aura.music.desktop.tauri\secure\vault.dpapi` (isole de `%USERPROFILE%\.aura\` et `%LOCALAPPDATA%\AURA\`). Aucun secret ni JWT ne transite vers l'etat JavaScript du frontend, les URL audio ou les journaux.
   - Proxy audio local Rust sur protocole personnalise `aurastream` (`http://aurastream.localhost/...` sous Windows WebView2) utilisant des tickets ephemeres UUIDv4 revoques a la deconnexion, la verification de type MIME par octets magiques, des plages HTTP 200/206/416 et un cache temporaire borne (250 Mio LRU) dans `%LOCALAPPDATA%\com.aura.music.desktop.tauri\cache\streams` strictement cloisonne par utilisateur (`sha256(api_base_url|user_id)`).
4. **Cibles, cohabitation et empreinte systeme** :
   - Priorite **Windows 11 ARM64** (`aarch64-pc-windows-msvc`, installeur NSIS), avec support **Windows x64** (`x86_64-pc-windows-msvc`).
   - Identifiants de phase de transition distincts (`productName = "AURA Tauri (Preview)"`, `identifier = "com.aura.music.desktop.tauri"`) permettant l'installation et l'execution paralleles a cote de l'ancienne application JVM (`packageName = "AURA"`, `%LOCALAPPDATA%\AURA`, `%USERPROFILE%\.aura\`) sans collision de dossier, de raccourcis, de registre de desinstallation ni de verrouillage d'instance.
   - Reduction de la consommation en arriere-plan via masquage dans la barre systeme (System Tray) et pause des compteurs UI hors visibilite.
5. **Coexistence dans le monorepo** :
   - `desktopApp/` reste present a titre transitoire sans regression ni perturbation d'Android (`androidApp/`), de `shared/` et de `server/`.

## Consequences
- Empreinte disque et memoire fortement reduite par rapport a la JVM tout en utilisant Edge WebView2 natif.
- Coherence contractuelle assuree par les schemas JSON du backend FastAPI et les regles d'ingenierie (`docs/architecture/engineering-rules.md`), sans partage de code Kotlin/Rust.
- Suivi de parite fonctionnelle inter-clients gere par GitHub Issues et Pull Requests selon `docs/architecture/multi-client-parity-and-github-workflow.md`.
