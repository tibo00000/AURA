# Architecture du Client Bureau AURA Tauri 2 (Online-Only)

## Objectif
`desktop-tauri/` implemente le client Bureau AURA leger, natif **Windows 11 ARM64** (et compatible **Windows x64**), reposant sur **Tauri 2** (backend **Rust**) et **React 19 + TypeScript + Vite 6**. Il consomme exclusivement l'API backend FastAPI (`server/`) sans bibliotheque locale ni base SQLite persistante de pistes.

## Couches applicatives
1. **Frontend WebView2 (`desktop-tauri/src/`)**
   - `styles/aura.css` : design system sombre aligne sur AURA (`#050505` DeepBlack, `#101010` OffBlack, `#FF6B00` BlazeOrange, police `Outfit`).
   - `state/queueManager.ts` : file d'attente deterministe appliqueant la regle d'invariance (`Rule 4` de `docs/architecture/engineering-rules.md`) avec piste active a l'index `0` lors du shuffle et reordonnancement/suppression par `internalId` stable.
   - `api/tauriBridge.ts` : couche d'appels IPC strictement types (`invoke`) ; aucun secret ou JWT n'y transite.
   - `components/` : `TitleBar` (fenetre sans bordure), `Sidebar` (260 px), `HomeScreen`, `LibraryScreen`, `SearchScreen`, `FavoritesScreen`, `SettingsScreen`, `QueuePanel` (300 px), `PlayerBar` (barre 96 px pilotant `<audio>` HTML5 et synchronisation snapshot 1500 ms + flush fermeture), `ServerStatusBanner`.
2. **Backend natif Rust (`desktop-tauri/src-tauri/src/`)**
   - `security.rs` : coffre-fort chiffre par **Windows DPAPI** (`%LOCALAPPDATA%\com.aura.music.desktop.tauri\secure\vault.dpapi`), stockage des jetons Supabase et masquage systematique des secrets dans les erreurs/journaux (`redact_secrets`).
   - `api.rs` : client HTTPS `reqwest` (redirections desactivees par securite) pour Supabase GoTrue (`login`, `refresh_token`) et le backend FastAPI (`/health`, `/me/sync/files`, `/me/likes`, `/me/playlists`, `/me/playback-snapshot`, `/search`, like/unlike) avec renouvellement automatique de session sur `401`.
   - `stream_proxy.rs` : protocole personnalise `aurastream` (`http://aurastream.localhost/...` sous Windows) adosse a un registre de tickets UUIDv4 ephemeres revoques a la deconnexion, verification de signature MIME par octets magiques (rejet explicite HTML/JSON), prise en charge HTTP `200`, `206 Partial Content` et `416`, et cache disque temporaire dans `%LOCALAPPDATA%\com.aura.music.desktop.tauri\cache\streams` cloisonne par compte (`sha256(api_base_url|user_id)`) plafonne a `250 Mio` avec eviction LRU.
   - `main.rs` & `lib.rs` : commandes Tauri, icone de zone de notification (System Tray `aura-tauri-tray` : `Ouvrir AURA Tauri (Preview)`, `Lecture / Pause`, `Quitter AURA Tauri (Preview)`), masquage a la fermeture (`CloseRequested`) et emission de `aura://visibility-changed` pour suspension des compteurs UI en arriere-plan.
   - `tauri.conf.json` : identite dediee `productName = "AURA Tauri (Preview)"` et `identifier = "com.aura.music.desktop.tauri"` assurant une cohabitation etanche avec l'ancienne application JVM `AURA` (`%LOCALAPPDATA%\AURA`, `%USERPROFILE%\.aura\`).

## Gestion d'erreurs et mode hors-ligne
- Toute indisponibilite serveur ou erreur reseau produit un `AuraUiError` structure et affiche un bandeau explicite (`ServerStatusBanner`) sans bloquer l'interface ni corrompre les preferences utilisateur.
- En cas d'expiration definitive de session (`refresh_token` invalide ou revoque), la session et les tickets de streaming sont immediatement revoques et l'utilisateur est invite a se reconnecter dans `Parametres`.
