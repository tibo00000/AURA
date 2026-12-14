# AURA Desktop — Design System (`desktop/DESIGN.md`)

> Document normatif de la direction artistique validée pour le client Bureau Tauri 2 (`desktop-tauri/`), en conformité avec [`.agents/rules/aura-desktop-ui.md`](../.agents/rules/aura-desktop-ui.md).

## 1. Principe directeur (Règle 95 / 5)

L'interface d'AURA Desktop repose sur une architecture **à 3 îlots arrondis** encadrés par une barre supérieure globale et une barre de lecture inférieure sur fond noir pur.  
**95 % de l'interface est strictement achromatique** (noirs profonds, gris neutres, blanc pur) pour laisser la place aux pochettes et à la lisibilité musicale ; l'orange signature **`#FF6B00`** intervient de manière **chirurgicale (5 %)** sur 5 signaux précis uniquement.

---

## 2. Palette et rôles des couleurs

### Surfaces & Fonds
| Token CSS | Valeur | Rôle |
| :--- | :--- | :--- |
| `--aura-bg-void` | `#000000` | Fond de la fenêtre, barre supérieure globale, barre de lecture inférieure, gouttières inter-îlots |
| `--aura-bg-island` | `#121212` | Fond des 3 îlots (`Bibliothèque`, `Contenu central`, `File d'attente`) |
| `--aura-bg-card` | `#181818` | Cartes médias (`Albums`, `Artistes`, `Paramètres`, `AuthWelcomeCard`) |
| `--aura-bg-surface` | `#1F1F1F` | Champs de saisie, pilule de recherche globale, bouton Accueil, survol de ligne |
| `--aura-bg-chip` | `#232323` | Boutons pilules secondaires discrets (`Paramètres`, `Bandeau hors-ligne`, `Recherches récentes`) ; aucune puce de filtre dans la barre latérale ni sur l'Accueil |
| `--aura-bg-selected` | `#282828` | Élément ouvert dans la bibliothèque, menu contextuel, survol de carte |
| `--aura-track-rail` | `#4D4D4D` | Piste inactive des barres de progression (timeline et volume) |

### Textes (contrastes vérifiés WCAG AA sur `#121212`)
| Token CSS | Valeur | Contraste sur `#121212` | Rôle |
| :--- | :--- | :--- | :--- |
| `--aura-text-primary` | `#FFFFFF` | `18.7 : 1` | Titres d'écrans, titres de pistes, bouton pilule actif (`#000000` sur `#FFFFFF`) |
| `--aura-text-secondary` | `#B3B3B3` | `8.7 : 1` | Artistes, albums, en-têtes de table, icônes inactives (dont cœur non liké) |
| `--aura-text-muted` | `#949494` | `5.8 : 1` | Dates d'ajout, états secondaires, mentions discrètes |

### Accent signature (`#FF6B00` — Usage chirurgical 5 %)
| Token CSS | Valeur | Usages autorisés (liste exhaustive) |
| :--- | :--- | :--- |
| `--aura-accent` | `#FF6B00` | 1. Bouton `Play` principal (Hero et cartes au survol, icône `#000000`)<br>2. Nom et icône du contexte en cours de lecture dans la bibliothèque + petites épingles (`📌`)<br>3. Titre du seul morceau en cours de lecture (dans la table et dans la file)<br>4. Icône Cœur (`♥`) pleine d'une piste aimée<br>5. États activés de lecture/panneau (`File d'attente`, `Shuffle`, `Repeat`) avec point indicateur `4 px`, et remplissage des sliders au survol/drag |
| `--aura-accent-hover` | `#FF7F1F` | Survol du bouton `Play` principal `#FF6B00` |
| `--aura-on-accent` | `#000000` | Triangle `Play` sur fond `#FF6B00` |

### Couleurs sémantiques & Hero
| Token CSS | Valeur | Rôle |
| :--- | :--- | :--- |
| `--aura-semantic-success` | `#00E676` | Retour positif ponctuel du test `/health` dans `Paramètres` (aucune pastille permanente dans la barre supérieure) |
| `--aura-semantic-error` | `#FF5252` | Bandeau hors-ligne (`ServerStatusBanner` lorsque la connexion au Cloud échoue), bouton fermeture fenêtre au survol (`#E81123`) |
| `--aura-hero-tint` | Dynamique / `rgba(184, 76, 12, 0.42)` | Dégradé vertical subtil orange chaud en tête d'écran (`0 px` à `240 px`) fondant vers `#121212` |

---

## 3. Typographie

* **Famille principale** : `"Outfit", "Segoe UI", system-ui, -apple-system, sans-serif` (chargée localement depuis `/fonts/outfit.ttf`, aucun CDN externe).
* **Règles transverses** :
  * `font-variant-numeric: tabular-nums` obligatoire sur toutes les durées, numéros `#`, compteurs de pistes et tailles de cache.
  * `text-wrap: balance` sur les titres Hero.
  * Troncature systématique (`white-space: nowrap; overflow: hidden; text-overflow: ellipsis`) sur les titres, artistes et albums.

| Rôle | Taille | Poids | Line-height | Tracking |
| :--- | :--- | :--- | :--- | :--- |
| Hero Title (Playlist / Album / Artiste) | `36 px` (`28 px` sous `1080 px`) | `800–900` | `1.08` | `-0.03em` |
| Page Title (Accueil / Paramètres) | `22–24 px` | `700–800` | `1.2` | `-0.02em` |
| Section Heading | `18 px` | `700` | `1.25` | `-0.01em` |
| Panel Title (`Bibliothèque`, `File d'attente`) | `14 px` | `700` | `1.3` | `0` |
| Track Title / Body | `13 px` | `500` (`600` si carte) | `1.35` | `0` |
| Metadata (`Artiste`, `Album`, `Chips`) | `12 px` | `400–500` | `1.35` | `0` |
| Micro-labels / En-têtes de colonnes | `11 px` | `500–600` | `1.2` | `+0.04em` |

---

## 4. Espacements et dimensions (Grille `4 px`)

* **Unité de base** : `4 px` (`4`, `8`, `12`, `16`, `20`, `24`, `32`).
* **Dimensions de la fenêtre (`tauri.conf.json`)** : nominale `1280×820`, minimale `1000×680`.

| Zone / Composant | Dimension nominale (`≥ 1080 px`) | Compact (`1000–1079 px`) | Rayon |
| :--- | :--- | :--- | :--- |
| Barre supérieure globale (`TopBar`) | Hauteur `48 px` | Hauteur `48 px` | `0` (`36 px` pilule/boutons `999 px`) |
| Gouttière inter-îlots | `8 px` | `8 px` | `—` |
| Îlots (`Left`, `Center`, `Right`) | `8 px` de rayon | `8 px` de rayon | `8 px` |
| Îlot gauche (`Bibliothèque`) | Largeur `248 px` | Largeur `200 px` | `8 px` |
| Îlot droit (`File d'attente`) | Largeur `264 px` (repliable) | Largeur `224 px` (repliable) | `8 px` |
| Barre de lecture (`PlayerBar`) | Hauteur `80 px` | Hauteur `80 px` | `0` |
| Ligne de bibliothèque / piste | Hauteur min `52 px` (pochette `42 px` / `36 px`) | Hauteur min `52 px` | `5–6 px` |
| Pochette Hero | `132×132 px` | `112×112 px` | `6 px` (`50 %` si Artiste) |
| Bouton `Play` Hero | `52×52 px` | `48×48 px` | `50 %` |
| Bouton `Play/Pause` PlayerBar | `32×32 px` | `32×32 px` | `50 %` |

---

## 5. Composants réutilisables

1. **`TopBar`** : logo AURA blanc, historique `<` / `>`, bouton rond Accueil (`36 px`), barre de recherche globale pilule (`Que souhaitez-vous écouter ?`, max `400 px`), avatar profil `28 px` (accès Paramètres), contrôles fenêtre (`36×44 px`, fermeture `#E81123` au survol). Aucun indicateur `. Cloud` permanent dans la barre supérieure.
2. **`LibrarySidebar`** : navigation directe `Accueil` et `Recherche`, puis en-tête `Bibliothèque` avec `Titres likés` (Favoris) et les playlists uniquement (sans puces de filtrage ni liste d'artistes/albums/tous les titres encombrant le panneau).
3. **`HeroHeader`** : dégradé vertical subtil orange chaud vers `#121212`, pochette `132 px`, tag type, titre `36 px`, ligne propriétaire/durée, puis barre d'actions épurée (`Play #FF6B00`, `Aléatoire`, discret `•••`).
4. **`TrackTable` & `TrackContextMenu`** : colonnes triables `#`, `Titre`, `Album`, `Ajouté le` (optionnel), `Favori ♥`, `Durée` (`tabular-nums`), action `•••` (et clic droit) révélant un menu contextuel adaptatif à 2 niveaux (aligné sur le mobile) selon le contexte du titre (file d'attente, ajout/retrait playlist, navigation artiste/album, ajout au Cloud, modification des métadonnées, changement de version audio, suppression du Cloud). Sur la ligne active : égaliseur `#FF6B00` et titre `#FF6B00` ; au survol d'une ligne : `#` remplacé par le triangle `Play`. Aucun badge explicite `E` n'est affiché.
5. **`Accueil` (`HomeScreen`) & Découverte (`DiscoveryIndicator`)** : une seule section supérieure **« Écoutés récemment »** sur **une seule ligne horizontale** regroupant exclusivement les contextes réellement écoutés (`Playlists`, `Albums`, `Artistes`, `Titres likés` — sans jamais déduire un album depuis un titre isolé ni compléter avec des albums/artistes non lus ; cartes strictement bornées `176 px` en nominal / `154 px` en compact avec pochette `1:1` contrainte et boutons `<` `>`), suivie des cartes **« Découvertes »** (`112 px` min, mosaïque `88×88 px` avec badge `DiscoveryIndicator` deux étoiles `#FF6B00`), puis de la table **« Ajouts récents »**. L'écran `MixScreen` reste sobre (aucune étoile, aucun badge textuel `Hors bibliothèque`, icône `Shuffle` sur « Mélanger aux favoris ») ; dans `PlayerBar` et `QueuePanel`, seuls l'emblème `DiscoveryIndicator` deux étoiles `#FF6B00` (sans bordure orange ni étiquette textuelle) signalent les découvertes encore hors bibliothèque.
6. **`QueuePanel`** : exclusivement dédié à la lecture active : `Titre en cours de lecture` (titre `#FF6B00`, sans badge `E`) + `À suivre` (uniquement les titres à venir après l'index courant ; aucun historique passé) avec poignée de réorganisation directe par glisser-déposer (*grab* via Pointer Events et indicateur d'insertion `#FF6B00`, sans boutons flèches).
7. **`PlayerBar`** : gauche (pochette `48 px`, titre/artiste, Cœur `♥` favori `#FF6B00` plein / `#B3B3B3` contour), centre (`Shuffle`, `Prev`, bouton `Play/Pause` blanc `#FFFFFF`, `Next`, `Repeat` + barre de progression blanche au repos / `#FF6B00` au survol), droite (`File d'attente` `#FF6B00` + point si ouverte, `Mute`, slider volume blanc / `#FF6B00` au survol).
8. **`SettingsView`, `AuthWelcomeCard`, `UpdateModal`, `ServerStatusBanner`** : configuration Backend/Supabase embarquée au build (aucun formulaire manuel URL/clé), paramètres alignés sur le mobile (Compte DPAPI + Synchronisation, Mises à jour à distance `/app/version?platform=desktop` avec modale de téléchargement et vérification SHA-256, Accès YouTube cookies Netscape, Cache LRU `250 Mio`, Raccourcis clavier, et Diagnostic serveur replié). `ServerStatusBanner` n'apparaît que lorsqu'il n'y a pas de connexion au Cloud ou en cas d'erreur bloquante de flux/session.
9. **`SearchView`** : au repos, affiche la section **« Recherches récentes »** persistée (grille 2 colonnes, cliquable et supprimable) suivie de la grille visuelle **« Parcourir votre Cloud »** (artistes et albums).
10. **Squelettes de chargement (`Skeletons.tsx`)** : chaque écran en attente reproduit sa silhouette réelle avec shimmer sobre (`aura-shimmer`, désactivé sous `prefers-reduced-motion: reduce`) : `HomeSkeleton` (rail horizontal `176 px`/`154 px`, 2 cartes `Découvertes`, table `Ajouts récents`), `SidebarPlaylistsSkeleton`, `SearchResultsSkeleton`, `TrackRowsSkeleton`, `CatalogCardsSkeleton`, `CandidateRowsSkeleton` et `ProcedureCardsSkeleton`.

---

## 6. Iconographie

* **Bibliothèque** : `lucide-react` (trait `2 px`, tailles `14 px` à `18 px`).
* **Alignement optique** : tout triangle `Play` contenu dans un cercle (`32 px`, `38 px`, `52 px`) reçoit un décalage optique vers la droite (`+1.5 px` à `+2 px`).
* **Tooltips & Accessibilité** : chaque bouton purement icône porte un `title` explicite et un `aria-label`.

---

## 7. Interactions et animations

* **Temps de transition** : `90–140 ms ease` uniquement (survol de ligne, transition de carte, apparition de bouton `Play` flottant). Aucune animation lourde ou décorative.
* **Sliders (Timeline & Volume)** : remplissage linéaire dynamique (`#FFFFFF` au repos, `#FF6B00` au survol/drag) ; curseur circulaire `12 px` révélé uniquement au survol/drag.
* **Navigation clavier** : `:focus-visible` blanc `2 px` (`offset: 2 px`) sur tous les contrôles ; `Espace` (Play/Pause), `Ctrl+K` (focus recherche globale), `Échap` (fermeture menu contextuel / effacement filtre), `Flèches` (navigation).

---

## 8. Comportement lors du redimensionnement

* **Nominal (`1280×820` et plus)** : 3 îlots visibles (`248 px` / `1fr` / `264 px`), table complète avec colonne `Ajouté le`, grille d'accueil à 3 colonnes et étagères à 4 colonnes.
* **Compact (`1000×680` à `1079 px`)** : réduction des îlots latéraux (`200 px` / `1fr` / `224 px`), réduction des marges Hero (`112 px` pochette, titre `28 px`), masquage de la colonne `Ajouté le` si l'îlot droit est ouvert, étagères à 3 colonnes.
* **File d'attente repliable** : le clic sur l'icône `File d'attente` ou `×` libère immédiatement toute la largeur pour le panneau central.

---

## 9. États de chargement, d'erreur et d'absence de contenu

* **Chargement** : squelettes calmes animés par balayage sobre (`#1F1F1F` -> `#282828`) respectant exactement la hauteur des lignes (`52 px`) et cartes, sans spinner central bloquant.
* **Erreur serveur / réseau** : affichage exclusif du bandeau `ServerStatusBanner` en haut du panneau central (`rgba(255, 82, 82, 0.16)`, message explicite « Pas de connexion au Cloud — ... » + boutons `Réessayer`, `Paramètres`, `Fermer`) uniquement en cas d'indisponibilité réseau/serveur ou d'erreur critique, sans effacer les vues ou contrôles locaux. Aucun indicateur permanent dans la `TopBar`.
* **Absence de contenu (Empty States)** : message calme et centré en `#B3B3B3` accompagné d'une action directe (ex. « Aucun titre liké pour le moment », « Aucun résultat pour « … » — Effacer la recherche », « Fin de la file d'attente »).
