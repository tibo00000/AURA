# Desktop Layout Specification - AURA

> [!NOTE]
> La direction artistique normative de référence pour le client Bureau Tauri 2 (`desktop-tauri/`) est définie dans [`desktop/DESIGN.md`](../../desktop/DESIGN.md) et appliquée sous le contrôle de [`.agents/rules/aura-desktop-ui.md`](../../.agents/rules/aura-desktop-ui.md) (sans bibliothèque locale ni scan disque dans `desktop-tauri/`, voir [`docs/desktop/tauri-architecture.md`](./tauri-architecture.md)).

This document defines the layout architecture and visual design system of the AURA Desktop application.

## Layout Structure (3-Island Architecture, Nominal `1280×820`, Minimum `1000×680`)
L'interface Tauri 2 (`desktop-tauri/`) adopte une architecture **à 3 îlots arrondis (`8px`, `#121212`) sur fond noir pur (`#000000`)**, encadrée par une barre supérieure globale (`48px`) et une barre de lecture inférieure (`80px`). **95 % de l'interface est strictement achromatique**, avec un usage chirurgical (5 %) de l'orange signature `#FF6B00`.

```
+---------------------------------------------------------------------------------------------------+
| TopBar (48px, #000000) : [Logo][<][>]     [Home][Que souhaitez-vous écouter ? Ctrl K]     [T][-][□][×] |
+--------------------+-----------------------------------------------------------+------------------+
|  Left Island       |  Center Island (flex: 1, container: center, #121212)      |  Right Island    |
|  Navigation/Biblio |  - Bandeau hors-ligne uniquement si erreur Cloud          |  File d'attente  |
|  (248px / 200px)   |  - Accueil (Grille 2x3 + Découvertes + Ajouts récents)    |  (264px / 224px) |
|  - Accueil         |  - Vues Hero (Playlist, Favoris, Album, Artiste, Tout)    |  - Titre actif   |
|  - Recherche       |  - Recherche globale (Meilleur résultat + Titres + ...)   |  - À suivre seul |
|  - Titres likés    |  - Paramètres (DPAPI, Serveur /health, Cache 250 Mio)     |    (repliable)   |
|  - Playlists       |                                                           |                  |
+--------------------+-----------------------------------------------------------+------------------+
| PlayerBar (80px, #000000) : [Cover+Titre+♥]   [Shuffle Prev Play(#FFF) Next Repeat + Seek] [Q Vol] |
+---------------------------------------------------------------------------------------------------+
```

---

## 1. Barre Supérieure Globale (`TopBar`, `48px`)
- **Gauche** : Logo AURA cliquable (retour Accueil) + flèches `<` / `>` d'historique de navigation.
- **Centre** : Bouton rond Accueil (`36px`, `#1F1F1F`) + pilule de recherche globale (`max 400px`, raccourci `Ctrl+K`, bouton `×` pour effacer).
- **Droite** : Aucune pastille permanente d'état serveur dans la `TopBar`. Bouton avatar profil (`28px`, accès `Paramètres & Sécurité`) et contrôles fenêtre Windows (`36×44px`, fermeture `#E81123` au survol).

---

## 2. Îlot Gauche (`Navigation & Bibliothèque`, `248px` / `200px` sous `1080px`)
- En tête : liens directs `Accueil` et `Recherche`.
- En-dessous : en-tête `Bibliothèque` + bouton discret d'actualisation Cloud, suivi uniquement de `Titres likés` (épinglé) et des playlists (mosaïque 2×2 et épingle `#FF6B00` si épinglée). Aucune liste d'artistes, d'albums, de `Tous les titres` ni puces de filtrage. Le contexte en cours de lecture est signalé par son titre `#FF6B00` et l'icône haut-parleur.

---

## 3. Îlot Central (`Contenu principal`, `flex: 1`)
- **Bandeau hors-ligne (`ServerStatusBanner`)** : affiché exclusivement en cas d'indisponibilité Cloud (`/health`) ou d'erreur réseau/flux, avec actions `Réessayer`, `Paramètres` et fermeture.
- **Accueil (`HomeScreen`)** : dégradé vertical subtil orange chaud vers `#121212`, grille rapide 2×3 (Favoris + playlists, sans puces de filtrage), section `Découvertes` à 2 cartes (`Ta découverte de la semaine` et `Exploration artistes`), et section épurée `Ajouts récents` (6 titres triés par date d'ajout stricte `uploaded_at` décroissante, jamais par `updated_at`, avec lien `Tout voir` vers le catalogue complet).
- **Mixes Découverte (`MixScreen` & `MixProcedureScreen`)** : vues dédiées au mix hebdomadaire et à l'Exploration artistes avec mosaïque 2×2, progression réelle (`ready_count/total`), lecture directe ou mélange 2:1 avec les favoris, avis par pouces (`+1` ajoute à la bibliothèque / `-1` exclut des prochains mix, sans colonne bibliothèque séparée), et écran de détail de préparation (graines, couverture catalogue, couches A/B/C et sélection finale) en lecture seule.
- **Vues Hero (`LibraryScreen` / `FavoritesScreen`)** : en-tête Hero (`132px` pochette ou `112px` sous `660px` conteneur, titre `36px` / `28px`), barre d'actions épurée (`Play #FF6B00` `52px`, `Aléatoire`, menu `•••`), et `TrackTable` triable avec permutation `#` / égaliseur `#FF6B00` / `Play` au survol, liens multi-artistes cliquables, icône Cœur (`♥` plein `#FF6B00` ou contour `#B3B3B3` au survol), durée `tabular-nums`, et bouton `+` file prioritaire. Les fiches Artiste et Album enrichissent les données en ligne (`/artists/{id}`, `/albums/{id}`) avec téléchargement Cloud explicite des titres manquants. **Aucun badge explicite `E`**.
- **Recherche (`SearchScreen`)** : pilotée en temps réel par la barre de recherche globale (autocorrection désactivée, filtrage local immédiat + `/search` debouncé dès 3 caractères) : recherches récentes à vide, sinon grille 2 colonnes `Meilleur résultat` + `Titres` unifiés (déduplication par ID ou ISRC unique, bouton explicite de téléchargement Cloud pour les résultats non synchronisés), suivie des étagères `Artistes` et `Albums` unifiées (local + catalogue).
- **Paramètres (`SettingsScreen`)** : session DPAPI, URLs FastAPI / Supabase + test `/health`, cache de streaming éphémère (`250 Mio`), et rappel des raccourcis clavier (`Espace`, `Ctrl+K`, `Ctrl+Shift+Q`, `Alt+Flèches`).

---

## 4. Îlot Droit (`File d'attente`, `264px` / `224px` sous `1080px`, repliable)
- Repliable via le bouton `×` en en-tête, l'icône `File d'attente` de la `PlayerBar` ou `Ctrl+Shift+Q`.
- **Titre en cours de lecture** (titre `#FF6B00`) + **À suivre** contenant exclusivement les pistes situées après l'index actif dans `QueueManager` (aucun historique passé), avec réordonnancement `↑/↓` et retrait `×` au survol.

---

## 5. Barre de Lecture Inférieure (`PlayerBar`, `80px`)
- **Gauche** : pochette `48px`, titre, artiste cliquable et Cœur (`♥`) favori (`#FF6B00` plein si liké, `#B3B3B3` contour sinon).
- **Centre** : `Shuffle`, `Prev`, bouton `Play/Pause` circulaire **`32px` blanc `#FFFFFF`** (icône `#000000`), `Next`, `Repeat` (points indicateurs `#FF6B00` de `4px`), et barre de progression à remplissage dynamique (`#FFFFFF` au repos, `#FF6B00` + curseur `12px` au survol/drag).
- **Droite** : bouton `File d'attente` (point `#FF6B00` lorsque ouverte), bouton `Mute` et slider de volume à remplissage dynamique (`#FFFFFF` au repos, `#FF6B00` + curseur `12px` au survol/drag).
