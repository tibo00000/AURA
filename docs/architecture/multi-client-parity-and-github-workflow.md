# Gouvernance Multi-Clients, Parite Fonctionnelle et Workflow GitHub

## Principes directeurs
AURA est un monorepo hebergeant des clients nativement distincts autour d'un contrat backend commun (`server/`) :
- **Android** (`androidApp/` + `shared/`) : offline-first avec Room, Outbox, Media3 et scanner Scoped Storage.
- **Desktop Tauri** (`desktop-tauri/`) : online-only sous Windows 11 ARM64 et x64, Rust + WebView2.
- **Desktop JVM historique** (`desktopApp/`) : conserve en maintenance transitoire sans perturbation ni nouvelle dette.
- **Backend FastAPI** (`server/`) : source de verite pour l'authentification JWT, les metadonnees, la recherche, la synchronisation et le streaming.

Les clients ne partagent pas de code applicatif entre Kotlin et Rust : la coherence fonctionnelle repose sur les contrats API et une specification commune par fonctionnalite.

## Repartition des responsabilites documentaires

| Support | Role normatif | Ce qui n'y va pas |
| :--- | :--- | :--- |
| **GitHub Issues** | Coordination multi-plateformes, specification fonctionnelle d'une evolution, suivi des sous-taches (`Backend`, `Android`, `Desktop`, `Docs`), exceptions de plateforme | Details d'implementation bas niveau ou journal de commits |
| **GitHub Pull Requests** | Revue de code ciblee par module, verification CI, declaration explicite d'impact sur les autres clients | Cahier des charges complet non archive |
| **Documentation canonique (`docs/`)** | Contrats API, ADR, regles d'ingenierie normatives, architecture par client, matrice de parite | Taches ephemere ou checklists de sprint |
| **`BUILD.md`** | Historique technique chronologique des lots livres par ID (`INF`, `AND`, `TAU`, `SRV`), journal ISO 8601 et balises `[RELEASE vX.Y.Z]` pour les notes de version utilisateur | Duplication des fils de discussion ou planification produit long terme |

## Cycle d'une fonctionnalite multi-plateformes
1. **Creation de l'Issue fonctionnelle** (template `Feature Cross-Platform`) decrivant le besoin utilisateur unique, le contrat API requis et les cases par plateforme (`Backend`, `Android`, `Desktop Tauri`).
2. **Decision sur les ecarts** : si une plateforme ne doit pas recevoir la fonctionnalite (ex. scanner local sur Desktop, integration System Tray sur Android), ouvrir ou lier une exception explicite (`Platform Exception`) etiquetee `platform-only:android`, `platform-only:desktop` ou `platform-only:backend`.
3. **Livraison incrementale par PR** : chaque client peut etre implemente a des dates differentes via sa propre PR referencant l'Issue parente (`Refs #...`) et cochage de la section d'impact croise dans `.github/PULL_REQUEST_TEMPLATE.md`.
4. **Cloture** : l'Issue parente n'est fermee que lorsque toutes les plateformes non exemptees sont livrees et documentees.

## Matrice de parite et exceptions documentees

| Capacite | Backend (`server/`) | Android (`androidApp/`) | Desktop Tauri (`desktop-tauri/`) | Statut / Exception |
| :--- | :--- | :--- | :--- | :--- |
| Authentification Supabase + stockage chiffre | Verification JWT / JWKS | EncryptedSharedPreferences | Windows DPAPI (`vault.dpapi`) | Parite active |
| Lecture audio Cloud authentifiee | `GET /me/sync/files/{id}` (Range 206) | Telechargement + Media3 | Proxy Rust `aurastream://` + cache LRU borne | Parite active |
| Bibliotheque Cloud, recherche et favoris | `/me/sync/files`, `/search`, `/me/likes` | Room + Sync Outbox | Lecture directe API sans SQLite locale | Parite active (Tranche 1) |
| Snapshot de lecture (position, shuffle, repeat) | `/me/playback-snapshot` | Debounce 1500 ms + flush service | Debounce 1500 ms + flush fermeture | Parite active (Tranche 1) |
| Playlists CRUD & reordonnancement | `/me/playlists` | Complet | Planifie (Lot 2) | Parite cible |
| Scanner audio local & Outbox SQLite | N/A | Complet (offline-first) | Exclu par conception | Exception `platform-only:android` (ADR 008) |
| Fenetre sans bordure, System Tray & faible empreinte | N/A | N/A | Tranche 1 (Tray) / Lot 4 (raccourcis, SMTC) | Exception `platform-only:desktop` (ADR 008) |

## Backlog initial pret pour GitHub Issues

Les 5 Issues ci-dessous amorcent le suivi multi-plateformes sur `tibo00000/AURA` :

1. **EPIC - AURA Desktop Tauri 2 Online-Only (Tranche 1 / Windows ARM64)**
   - Plateformes : `Desktop Tauri` (livrable initial), `Backend` (verification contrat), `Android` (aucun impact).
   - Portee : Authentification DPAPI, proxy streaming `aurastream://`, bibliotheque Cloud, recherche, favoris, queue invariante, snapshot 1500 ms, CI ARM64/x64 NSIS.
2. **Playlists : Creation, edition et gestion des titres sur Desktop Tauri**
   - Plateformes : `Desktop Tauri`, `Backend` (deja disponible via `/me/playlists`), `Android` (parite existante).
   - Portee : Creation, renommage, epinglage, ajout/suppression/reordonnancement de pistes sur `desktop-tauri/`.
3. **Vues detaillees Artiste / Album et telechargements ponctuels sans bibliotheque locale**
   - Plateformes : `Desktop Tauri`, `Backend` (`/artists/{id}`, `/albums/{id}`).
   - Exception : pas d'import local ni SQLite sur Desktop ; exploration uniquement en ligne.
4. **Historique d'ecoute, statistiques et top titres cross-plateformes**
   - Plateformes : `Desktop Tauri`, `Android`, `Backend`.
   - Portee : Unification du suivi d'ecoute via `POST /me/playback-events` et affichage de reprise rapide.
5. **Integration systeme Windows (SMTC Media Controls, raccourcis globaux et mini-lecteur Tray)**
   - Label : `platform-only:desktop` (exception documentee, Android gere Media3 Notification / Android Auto separement).
