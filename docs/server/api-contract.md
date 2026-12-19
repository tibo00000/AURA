# API Contract

## Catalogue des imports cloud identifiés

`GET /me/catalogue/audio/imports` exige le JWT vérifié. Lecture SQL par client
Supabase lié à ce JWT, RLS propriétaire et filtre `user_id` explicite. Paramètres
`cursor` facultatif (identifiant personnel,1000 caractères maximum) et `limit`
(1..100,50 par défaut). Enveloppe `{data:{items,next_cursor}}`.
Chaque item expose `id`, `isrc`, `source=personal_cloud`, `title`, `artist_name`,
`album_title`, `artist_id`, `album_id`, `duration_ms`, `library_visible`.
Un résultat exige un ISRC stocké valide, un asset SQL disponible et le fichier
privé actuel non vide dont l'empreinte/ISRC correspondent encore à l'index.
Un fichier modifié ou absent est exclu immédiatement, avant la réconciliation.
Les chemins, empreintes et données d'autres propriétaires ne sont jamais projetés.
401 sans session,503 si le catalogue n'est pas accessible ; aucune acquisition
ni modification de bibliothèque déclenchée par la lecture. Le GET commun
`/me/catalogue/audio` conserve son contrat et son réservoir audio natif.

## Recherche de contrôle par ISRC — publiée en 0.12.0

`POST /me/metadata/resolve` accepte `lookup_isrc: false` par défaut. À `true`,
le code cible connu (stockage privé prioritaire, contradiction refusée) est
résolu par un unique GET catalogue `track/isrc:<code>`, sans recherche textuelle.
Le résultat ajoute `catalogue_track_id` nullable. Un code retourné différent
donne `needs_review/isrc_conflict`, une absence `unidentified`. Cette lecture
authentifiée n'écrit aucune métadonnée. Les anciens clients restent compatibles ;
un ancien serveur sans titre/référence retournés ne constitue pas un contrôle
réussi. Le mode historique `isrc_only` avec code connu reste sans appel catalogue.

## ISRC facultatif sur Track

Le [contrat ISRC](../architecture/isrc-track-contract.md) définit le champ cible
nullable et normalisé. Recherche et détails artistes/albums exposent `isrc` depuis
les réponses catalogue déjà reçues. Les fichiers synchronisés, les métadonnées de
jobs et les pistes du mix exposent la valeur disponible ; aucune requête catalogue
supplémentaire systématique n'est déclenchée et la sélection du mix reste inchangée.

Le JSON des fichiers/cache garde `recording_metadata.isrc`. Le champ racine `isrc` est une
projection ; une ancienne valeur racine est relue puis normalisée lors d'une
écriture existante. Les GET ne réécrivent pas les fichiers. Les imports/indications
et intentions d'acquisition conservent leur ISRC cible via les flux existants.

Omission, null ou valeur invalide ne suppriment pas un code valide connu. Un code
valide différent conserve l'existant : log de conflit, `isrc_conflict=true` dans la
réponse PUT de métadonnées, ou `needs_review` / `reason=isrc_conflict` dans une
transition contradictoire. Une demande de transition héritée reprend le code
déjà stocké pour ce Track et ce compte par lecture locale. Le code cible, y compris inconnu, reste stable lors du
remplacement audio dans le cache et les copies personnelles. Une valeur personnelle
n'est pas promue dans le cache global pour ce remplacement.

`PlaylistRefreshResult.isrc_conflicts` est une liste facultative (défaut vide) des
trackId cibles contradictoires. `source_metadata.isrc` reste propre à l'occurrence,
indépendamment du Track lié pour l'audio. Les clients ignorant ces champs restent
compatibles ; une requête qui les omet conserve le fonctionnement historique.

Les DTO Android/shared acceptent `isrc_conflict: boolean | null` (facultatif,
défaut null) sur les fichiers synchronisés et `reason: string | null` sur les
résultats de résolution. Une transition contradictoire reste `needs_review` ;
les anciens serveurs qui omettent ces champs restent lisibles. Un résultat
hérité sans ISRC conserve la cible locale, aussi dans le PUT existant.

## Dates d'ajout des playlists importées
Les titres de l'inventaire d'actualisation acceptent `source_added_at`, date ISO 8601
avec fuseau, optionnelle. Spotify fournit `added_at` par occurrence ; l'importeur
la conserve quand elle est valide. Une date manquante ou ambiguë reste inconnue.
Le bilan `PlaylistRefreshResult` expose `source_added_at_by_item` (ID d'occurrence
Aura → date source). Cette carte est conservée dans le résultat transactionnel et
le snapshot existants, sans nouvelle table ni migration Room. Le client peut trier
avec cette date, puis `playlist_items.added_at` en repli.
La migration `20261201141129_playlist_source_added_dates.sql` complète aussi les
occurrences existantes portant une référence fournisseur exacte lors du prochain
rafraîchissement. Elle conserve ID, positions, favoris, fichiers et date d'ajout à
Aura ; elle n'ajoute pas de demande audio pour ce complément de date.

## Métadonnées des jobs et relance des fichiers de playlist

`GET /downloads` fournit deux champs facultatifs : `metadata` (titre, artiste,
album, durée et pochette issus de l'intention privée de même identifiant) et
`audio_available` (présence actuelle du fichier pour un job de playlist terminé).
Un succès historique sans fichier ne prouve pas une disponibilité cloud.
Android répare uniquement ses libellés provisoires, sans toucher aux éditions
manuelles, favoris, identifiants ou liens audio locaux. Une réponse identique
ne déclenche pas de nouvelle écriture Room.

`POST /me/playlists/{id}/acquisitions?retry_failed=true` demande les fichiers
manquants et relance aussi les anciennes demandes terminales de cette playlist.
Les fichiers confirmés, jobs actifs et correspondances d'identité ambiguës
restent protégés. Chaque relance utilise la RPC existante et ses gardes de bail ;
une interruption peut laisser une partie des relances enregistrée, sans doublon
au rejeu. Le paramètre absent conserve le comportement antérieur.
Un résultat audio ambigu ne crée pas de job avant sélection explicite : le
bilan propose le sélecteur de version existant, qui crée ensuite un job manuel.

## Correction explicite d'un artiste cloud

Une entrée de `/me/sync/files` peut porter `artist_correction` avec
`previous_name` et `previous_id`. Ces valeurs décrivent exactement la valeur
antérieure d'une correction utilisateur autorisée ; `artist_name`/`artist_id`
portent sa destination. Un client applique cette correction uniquement si ses
deux anciennes valeurs correspondent encore, puis le rejeu est sans effet.
Un nom ou lien modifié depuis est conservé. Le champ est optionnel et les
anciens clients continuent de lire le reste des métadonnées. Aucun identifiant
de piste ni fichier audio n'est remplacé par cette correction.

## Confirmation de copies provenant de plusieurs éditions

`confirmed_links` reste une confirmation explicite par identifiants d'occurrence.
Si la copie visée est déjà liée à une autre référence catalogue, le commit crée
une nouvelle occurrence du même titre local avec la nouvelle référence, sans
modifier la première. Le rejeu et une autre demande pour cette même référence
n'ajoutent rien. Une copie supprimée ou appartenant à une autre playlist donne
409 avec `X-Aura-Conflict: playlist_link_changed` ; un conflit de révision source
conserve le 409 habituel. Les clients antérieurs restent compatibles.


## Objectif
Definir le contrat HTTP de reference du backend AURA pour les capacites online, la sync cloud optionnelle et les jobs asynchrones.

## Principe local-first
- L'application Android reste pleinement fonctionnelle sans backend pour la bibliotheque locale, les playlists locales, la lecture et l'historique local.
- Le backend enrichit l'experience avec la recherche online, les jobs et la sync cloud optionnelle.
- La fusion des resultats locaux et online reste du ressort du client Android.
- La recherche online v1 passe exclusivement par le backend AURA. Android ne doit pas appeler Deezer directement.

## Familles d'API

### API online publique
- Utilisee sans compte pour la recherche enrichie et les pages detail online.
- Aucune route publique ne doit etre necessaire pour lire une bibliotheque locale.
- Ces routes exigent un backend always-on du point de vue produit pour eviter une latence de reveil dans `Search`.

### API sync cloud optionnelle
- Utilisee seulement si l'utilisateur active un compte ou la synchronisation cloud.
- Toutes les routes `/me/...` portent des donnees durables utilisateur.
- Les routes resource-oriented de cette section coexistent avec une couche de transport batch de sync decrite dans `docs/server/sync-batch-api.md`.

### API jobs et downloads
- Utilisee quand le backend execute une tache asynchrone.
- Le contrat reste generique tant que la source finale de telechargement n'est pas figee.

## Enveloppe JSON canonique

Les routes privées exigent un access token Supabase vérifié selon
`docs/server/security-and-secrets.md`, par Bearer ou paramètre `token` pour la lecture audio.
Les erreurs d'authentification conservent le format FastAPI HTTP 401 `{"detail": "..."}`
et `WWW-Authenticate: Bearer`. Aucun identifiant propriétaire fixe n'est accepté.
Les routes historiques `/test` ne font pas partie de l'application principale (HTTP 404).

### Reponse de succes
```json
{
  "data": {},
  "error": null,
  "meta": {}
}
```

### Reponse d'erreur
```json
{
  "data": null,
  "error": {
    "code": "not_found",
    "message": "Requested resource was not found.",
    "retryable": false,
    "details": {}
  },
  "meta": {
    "request_id": "req_123"
  }
}
```

## Regles transverses

### Authentification
- Les routes publiques n'exigent pas d'authentification.
- Les routes `/me/...`, `/downloads` et `/jobs/{id}` exigent un bearer token valide.
- L'absence de compte ne doit jamais empecher le fonctionnement local de l'application.

### Identifiants
- Tous les identifiants exposes par l'API sont des chaines opaques.
- Un identifiant renvoye dans `data` doit pouvoir etre reutilise tel quel par le client.
- Les routes online publiques renvoient des identifiants AURA backend pour `tracks`, `albums` et `artists`, et non des identifiants provider natifs.
- Les identifiants derives de `MediaStore` (`track:local:*`) ou des slugs `Room` locaux ne doivent pas etre envoyes aux routes online publiques comme s'ils etaient canoniques cote backend.
- La fusion entre un resultat online et une entite deja presente localement se fait par matching de metadonnees et mappings persistants, pas par egalite d'ID.
- Les identifiants provider (`provider_track_id`, `provider_album_id`, `provider_artist_id`) restent encapsules derriere le backend ou les tables de mapping.
- Avant `SRV-004`, le backend peut utiliser un codec opaque stateless resolu cote serveur pour chaîner `/search` vers `/artists/{id}` et `/albums/{id}`, tant que le client traite toujours ces IDs comme opaques.

### Timestamps
- Tous les timestamps HTTP sont en ISO 8601 UTC.
- Les durees restent exprimees en millisecondes.

### Pagination
- Les collections paginees utilisent `limit` et `cursor`.
- La reponse renvoie `meta.next_cursor` quand une page suivante existe.
- Les valeurs par defaut et maximum sont precisees endpoint par endpoint.

### Erreurs
- Les codes d'erreur canoniques sont `invalid_request`, `unauthorized`, `forbidden`, `not_found`, `conflict`, `provider_unavailable`, `rate_limited`, `job_failed`, `internal_error`.
- Une erreur provider ne doit jamais etre decrite comme une erreur locale de bibliotheque.

### Fallback provider
- `GET /search` peut renvoyer un succes partiel avec `meta.partial_failure = true` si un provider externe echoue.
- Les details techniques provider restent encapsules dans `error.details` ou `meta.provider_status`.

## Objets de reponse canoniques

### `TrackSummary`
```json
{
  "id": "trk_aura_123",
  "title": "The Giver",
  "display_artist_name": "Chappell Roan",
  "display_album_title": "Single",
  "duration_ms": 202768,
  "cover_uri": "https://...",
  "is_explicit": false,
  "is_liked": false,
  "is_local_available": false,
  "is_downloaded_by_aura": false,
  "is_available_in_cloud": false
}
```

### `ArtistSummary`
```json
{
  "id": "art_aura_123",
  "name": "Chappell Roan",
  "picture_uri": "https://..."
}
```

### `AlbumSummary`
```json
{
  "id": "alb_aura_123",
  "title": "Single",
  "primary_artist_name": "Chappell Roan",
  "cover_uri": "https://...",
  "release_date": "2025-01-01",
  "track_count": 1,
  "release_type": "single"
}
```

### `PlaylistSummary`
```json
{
  "id": "pl_123",
  "name": "Driving",
  "cover_uri": "https://...",
  "item_count": 18,
  "is_pinned": false,
  "updated_at": "2026-04-02T10:00:00Z"
}
```

### `PlaybackSnapshot`
```json
{
  "current_track_id": "trk_aura_123",
  "playback_context_type": "playlist",
  "playback_context_id": "pl_123",
  "playback_context_index": 4,
  "position_ms": 81234,
  "shuffle_enabled": false,
  "repeat_mode": "all",
  "updated_at": "2026-04-02T10:00:00Z"
}
```

## API online publique

### `GET /health`
- Usage : verifier que le backend est joignable.
- Auth : non requise.
- Query params : aucun.
- Body : aucun.
- Reponse `data` :
```json
{
  "status": "ok",
  "service": "aura-api",
  "time": "2026-04-02T10:00:00Z"
}
```
- Erreurs attendues : aucune erreur metier.

### `GET /search`
- Usage : lancer une recherche online enrichie sur titres, artistes et albums.
- Auth : non requise.
- Query params :
  - `q` requis, longueur minimale 3
  - `limit_tracks` optionnel, defaut 10, max 25
  - `limit_artists` optionnel, defaut 8, max 20
  - `limit_albums` optionnel, defaut 8, max 20
- Body : aucun.
- Reponse `data` :
```json
{
  "query": "the giver",
  "best_match": {
    "kind": "track",
    "item": {
      "id": "trk_aura_123",
      "title": "The Giver",
      "display_artist_name": "Chappell Roan",
      "display_album_title": "Single",
      "duration_ms": 202768,
      "cover_uri": "https://...",
      "is_explicit": false,
      "is_liked": false,
      "is_local_available": false,
      "is_downloaded_by_aura": false
    }
  },
  "tracks": [],
  "artists": [],
  "albums": []
}
```
- Reponse `meta` :
```json
{
  "request_id": "req_123",
  "partial_failure": false,
  "provider_status": {
    "deezer": "ok"
  }
}
```
- Erreurs attendues :
  - `invalid_request` si `q` est absent ou trop court
  - `provider_unavailable` seulement si aucune reponse exploitable ne peut etre produite
- Regles :
  - `best_match` represente le meilleur candidat online connu du backend au moment de la reponse
  - le backend doit choisir `best_match` parmi `tracks`, `artists` et `albums` selon la meilleure correspondance textuelle avec `q`, sans favoriser systematiquement les pistes
  - Android reste libre de remplacer ce `best_match` par un hero local plus pertinent apres fusion avec la bibliotheque locale
  - cette route ne renvoie que la partie online ou enrichie
  - la fusion avec le local reste cote Android
  - les `id` renvoyes dans `best_match`, `tracks`, `artists` et `albums` sont des identifiants backend a reutiliser pour les routes online suivantes
  - cette route ne tente pas d'exposer ni de normaliser les identifiants `MediaStore` du device

### `GET /resolve/artist`
- Usage : resoudre un artiste local ou textuel vers un identifiant backend et des metadonnees minimales d'enrichissement.
- Auth : non requise.
- Query params :
  - `name` requis
- Body : aucun.
- Reponse `data` :
```json
{
  "resolved": true,
  "match_confidence": 0.93,
  "artist": {
    "id": "art_aura_123",
    "name": "Daft Punk",
    "picture_uri": "https://..."
  }
}
```
- Regles :
  - cette route sert a enrichir une entite locale sans supposer qu'elle possede deja un ID backend
  - Android persiste ensuite le resultat dans `Room` et peut ouvrir `/artists/{id}` si necessaire

### `GET /resolve/album`
- Usage : resoudre un album local ou textuel vers un identifiant backend et des metadonnees minimales d'enrichissement.
- Auth : non requise.
- Query params :
  - `title` requis
  - `artist_name` optionnel mais fortement recommande
- Body : aucun.
- Reponse `data` :
```json
{
  "resolved": true,
  "match_confidence": 0.91,
  "album": {
    "id": "alb_aura_123",
    "title": "Discovery",
    "primary_artist_name": "Daft Punk",
    "cover_uri": "https://...",
    "release_date": "2001-03-12",
    "track_count": 14,
    "release_type": "album"
  }
}
```
- Regles :
  - cette route sert a enrichir une entite locale sans supposer qu'elle possede deja un ID backend
  - Android persiste ensuite le resultat dans `Room` et peut ouvrir `/albums/{id}` si necessaire

### `GET /artists/{id}`
- Usage : recuperer la vue detail online d'un artiste deja resolu dans le modele AURA.
- Auth : non requise.
- Path params :
  - `id` identifiant AURA backend d'artiste, typiquement recu depuis `GET /search`
- Body : aucun.
- Reponse `data` :
```json
{
  "id": "art_aura_123",
  "name": "Chappell Roan",
  "picture_uri": "https://...",
  "summary": "Artist summary",
  "top_tracks": [],
  "albums": []
}
```
- Regles :
  - ce payload doit contenir au minimum les champs necessaires au hero online `Artist`
  - si une information hero critique n'est pas connue, la route renvoie `null` explicitement plutot qu'une structure implicite
- Erreurs attendues :
  - `not_found`
  - `provider_unavailable`
- Regle :
  - cette route n'accepte pas un identifiant `artist:{slug}` local Android comme preuve d'identite online sans mapping backend prealable

### `GET /albums/{id}`
- La tracklist est complète et ordonnée, y compris au-delà de 100 titres : pagination interne sur le fournisseur configuré, sans suivre ses URL `next`. Une page manquante ou répétée renvoie une indisponibilité, jamais un succès tronqué.
- Usage : recuperer la vue detail online d'un album deja resolu dans le modele AURA.
- Auth : non requise.
- Path params :
  - `id` identifiant AURA backend d'album, typiquement recu depuis `GET /search`
- Body : aucun.
- Reponse `data` :
```json
{
  "id": "alb_aura_123",
  "title": "Single",
  "primary_artist_name": "Chappell Roan",
  "cover_uri": "https://...",
  "release_date": "2025-01-01",
  "track_count": 1,
  "release_type": "single",
  "tracks": []
}
```
- Regles :
  - ce payload doit contenir au minimum les champs necessaires au hero online `Album`
  - si une information hero critique n'est pas connue, la route renvoie `null` explicitement plutot qu'une structure implicite
- Erreurs attendues :
  - `not_found`
  - `provider_unavailable`
- Regle :
  - cette route n'accepte pas un identifiant `album:{slug_artiste}:{slug_album}` local Android comme preuve d'identite online sans mapping backend prealable

## API sync cloud optionnelle

### `GET /me/settings`
- Usage : recuperer les preferences synchronisees utilisateur.
- Auth : requise.
- Query params : aucun.
- Body : aucun.
- Reponse `data` :
```json
{
  "sync_enabled": true,
  "online_search_enabled": true,
  "online_search_network_policy": "wifi_only",
  "stats_sync_network_policy": "wifi_only",
  "updated_at": "2026-04-02T10:00:00Z"
}
```
- Erreurs attendues :
  - `unauthorized`
  - `not_found`

### `PATCH /me/settings`
- Usage : modifier les preferences synchronisees utilisateur.
- Auth : requise.
- Body :
```json
{
  "sync_enabled": true,
  "online_search_enabled": true,
  "online_search_network_policy": "wifi_only",
  "stats_sync_network_policy": "wifi_only"
}
```
- Reponse `data` : meme shape que `GET /me/settings`.
- Erreurs attendues :
  - `invalid_request`
  - `unauthorized`

### Playlists — contrat REST réellement exposé (SEC-002.2)

Toutes ces routes exigent le JWT vérifié de l'utilisateur. L'enveloppe reste
~~~
{"data": ..., "error": null, "meta": null}
~~~
Succès 200 ; validation de schéma 422 ; authentification manquante/invalide 401.
Les mutations sur une playlist absente ou étrangère donnent 404. Une erreur SQL donne
500 avec message générique, sans détail privé.

| Route | Requête | Réponse data |
|---|---|---|
| GET /me/playlists | Aucun paramètre de pagination implémenté | Liste de PlaylistResponse, chacune avec ses items ordonnés par position |
| POST /me/playlists | id et name requis ; cover_uri optionnel ; is_pinned=false par défaut | PlaylistResponse avec items vides |
| PATCH /me/playlists/{id} | name, cover_uri, is_pinned optionnels | PlaylistResponse avec items |
| DELETE /me/playlists/{id} | Aucun body | PlaylistResponse supprimée et ses items |
| POST /me/playlists/{id}/tracks | id, track_id et position requis ; added_from_context_type/id optionnels | PlaylistItemResponse |
| DELETE /me/playlists/{id}/tracks/{trackId} | Aucun body ni sélecteur d'occurrence | Liste des PlaylistItemResponse supprimés, vide si aucune occurrence |

PlaylistResponse : id, user_id, name, cover_uri nullable, is_pinned, created_at, updated_at,
items. PlaylistItemResponse : id, playlist_id, track_id, position, added_at,
added_from_context_type/id nullables. Les dates sont des chaînes ISO 8601.

Il n'existe pas de GET /me/playlists/{id} (405 pour cette méthode). Lire la liste puis
chercher l'ID propre. Aucun PATCH REST /items/reorder n'est implémenté ; le réordonnancement
utilise le transport batch existant décrit dans docs/server/sync-batch-api.md.

SEC-002.2 préserve les sémantiques implémentées : ajout REST sans décalage des positions
(une position occupée échoue en 500, sans mutation), suppression de **toutes** les occurrences
d'une piste sans compacter les positions, PATCH ignorant les null et conservant false.
Ces trois mutations passent par une seule transaction RPC SECURITY INVOKER sous verrou du
parent propriétaire, y compris son updated_at calculé dans PostgreSQL après verrou et
strictement supérieur à sa valeur précédente. Les contrats batch et marqueurs restent inchangés.
Une erreur SQL intermédiaire annule la mutation ; une perte de réponse réseau après COMMIT
reste une issue inconnue pour le client. Migration et backend correspondants doivent être
activés ensemble après les validations du runbook SEC-002.1/SEC-002.2, sans changement client.

### `PUT /me/tracks/{trackId}/like`
- Usage : creer ou confirmer le like cloud d'une piste.
- Auth : requise.
- Body :
```json
{
  "source_context_type": "search",
  "source_context_id": "search_req_123"
}
```
- Reponse `data` :
```json
{
  "track_id": "trk_aura_123",
  "is_liked": true,
  "liked_at": "2026-04-02T10:00:00Z"
}
```
- Erreurs attendues :
  - `unauthorized`
  - `not_found`

### `DELETE /me/tracks/{trackId}/like`
- Usage : retirer le like cloud d'une piste.
- Auth : requise.
- Body : aucun.
- Reponse `data` :
```json
{
  "track_id": "trk_aura_123",
  "is_liked": false
}
```
- Erreurs attendues :
  - `unauthorized`
  - `not_found`

### `GET /me/history`
- Usage : recuperer l'historique d'ecoute synchronise.
- Auth : requise.
- Query params :
  - `limit` optionnel, defaut 50, max 200
  - `cursor` optionnel
- Reponse `data` :
```json
{
  "items": [
    {
      "id": "hist_1",
      "track_id": "trk_aura_123",
      "played_at": "2026-04-02T10:00:00Z",
      "completion_percent": 92.4,
      "was_skipped": false,
      "source_context_type": "playlist",
      "source_context_id": "pl_123"
    }
  ]
}
```
- Reponse `meta` :
```json
{
  "next_cursor": null
}
```
- Erreurs attendues :
  - `unauthorized`

### `GET /me/playlists/{id}/acquisitions`

Renvoie la disponibilité vérifiée des pistes et l’état des intentions du
compte. `POST` sur la même route inscrit les intentions manquantes.
`POST ?retry_track_id=…` demande une reprise pour une piste de la playlist.
La présence du fichier est vérifiée par le même résolveur que le streaming.
`track_id` reste l’identifiant de la piste dans Aura. Quand l’audio
disponible provient d’un rattachement fournisseur confirmé, le champ
facultatif `audio_track_id` donne l’identifiant à utiliser pour le flux.
Le client utilise cet identifiant seulement avec `availability=available`.
Avec une copie cloud déjà présente sous `track_id`, la réponse privilégie
cette copie. `source_identity_ambiguous` signale des rattachements
contradictoires qui empêchent l’acquisition automatique.
Une erreur de vérification rend l’appel indisponible et n’établit pas
l’absence d’un fichier.

### `PUT /me/playback-snapshot`
- Usage : enregistrer l'etat de reprise cloud du player.
- Auth : requise.
- Body :
```json
{
  "current_track_id": "trk_aura_123",
  "playback_context_type": "playlist",
  "playback_context_id": "pl_123",
  "playback_context_index": 4,
  "position_ms": 81234,
  "shuffle_enabled": false,
  "repeat_mode": "all"
}
```
- Reponse `data` : `PlaybackSnapshot`
- Erreurs attendues :
  - `invalid_request`
  - `unauthorized`

### `GET /me/playback-snapshot`
- Usage : recuperer l'etat de reprise cloud du player.
- Auth : requise.
- Query params : aucun.
- Body : aucun.
- Reponse `data` : `PlaybackSnapshot` ou `null` si aucun snapshot n'existe encore.
- Erreurs attendues :
  - `unauthorized`

### `POST /me/stats/batch`
Ce contrat historique reste une trajectoire ; la collecte Android v1 utilise les
entités existantes de `/me/sync/push-batch`. Voir les
[statistiques d'écoute](../architecture/listening-statistics.md) pour les types
`listen_v1_*`, les pourcentages 0–100 et l'identification des données fiables.
- Usage : envoyer un lot de sessions, d'evenements et d'agregats d'ecoute.
- Auth : requise.
- Regle :
  - le client n'appelle cette route que si la politique reseau autorise la sync stats, typiquement en Wi-Fi
- Body :
```json
{
  "sessions": [
    {
      "id": "sess_1",
      "started_at": "2026-04-02T09:00:00Z",
      "ended_at": "2026-04-02T09:40:00Z",
      "source_type": "playlist",
      "source_id": "pl_123",
      "network_type": "wifi",
      "total_listening_ms": 2400000
    }
  ],
  "events": [
    {
      "id": "evt_1",
      "session_id": "sess_1",
      "track_id": "trk_aura_123",
      "event_type": "skip",
      "occurred_at": "2026-04-02T09:05:00Z",
      "position_start_ms": 0,
      "position_end_ms": 45000,
      "completion_percent": 22.1,
      "skip_reason": "next",
      "liked_during_playback": false
    }
  ],
  "track_stats": [
    {
      "track_id": "trk_aura_123",
      "period_type": "day",
      "period_start": "2026-04-02",
      "play_count": 3,
      "skip_count": 1,
      "complete_play_count": 2,
      "last_played_at": "2026-04-02T09:30:00Z",
      "total_listening_ms": 480000,
      "average_completion_percent": 81.4,
      "queue_add_count": 1,
      "playlist_add_count": 0,
      "is_liked": false
    }
  ]
}
```
- Reponse `data` :
```json
{
  "accepted": true,
  "received_sessions": 1,
  "received_events": 1,
  "received_track_stats": 1
}
```
- Erreurs attendues :
  - `invalid_request`
  - `unauthorized`

### Transport batch de sync
- Les ressources `/me/...` restent l'API lisible et actionnable manuellement.
- Le transport canonique pour un moteur de sync automatique est documente dans `docs/server/sync-batch-api.md`.
- Les endpoints batch permettent :
  - un bootstrap initial apres connexion ou reinstallation
  - l'envoi idempotent d'operations issues de `sync_outbox`
  - la recuperation des changements serveur depuis un token de sync

### Synchronisation des fichiers audio locaux

Les routes suivantes permettent aux utilisateurs de pousser (upload) et tirer (download) des fichiers audio locaux physiques pour assurer le transfert direct entre leurs différents appareils via le backend.

#### `POST /me/sync/files/{track_id}`
- Usage : Uploader un fichier audio local physique vers le stockage du backend.
- Auth : requise.
- Path params :
  - `track_id` requis.
- Body : `multipart/form-data` contenant la clé `file` (le fichier audio) et les champs optionnels de métadonnées (`title`, `artist`, `album`, `album_artist`, `track_number`, `disc_number`, `duration_ms`, `isrc`). Le champ `isrc` est normalisé et fusionné dans `recording_metadata.isrc` sans écraser un ISRC déjà enregistré.
- SEC-005 : 50Mio audio maximum, 51Mio avec enveloppe multipart, un seul fichier, huit champs de 64Kio ; authentification/admission avant spooling. Un upload reste personnel et ne remplace pas l'audio partagé global.
- Erreurs supplémentaires :413 dépassement effectif,429 troisième upload simultané
  du même compte (`Retry-After: 10`),507 réserve disque insuffisante. Le compteur
  ne se fonde pas sur Content-Length et les erreurs ne tronquent pas l'ancien audio.
- En-tête informatif `X-Aura-Upload-Warnings` : codes séparés par virgule
  `files_10m`, `bytes_24h` (>15 admissions/10min, >2Gio reçus/24h). Les avertissements
  n'altèrent pas le201 ni l'enveloppe existante. Compteurs mémoire, fenêtres octets
  par minute (approximation inférieure à60s), remis à zéro au redémarrage.
  Exposé par CORS ; aucun affichage client nouveau n'est implémenté dans ce lot.
- Reponse `data` :
```json
{
  "track_id": "track_local_123",
  "synced": true,
  "size_bytes": 10485760,
  "updated_at": "2026-06-10T20:25:00Z"
}
```

#### `GET /me/sync/files/{track_id}`
- Usage : Télécharger le fichier audio physique précédemment poussé sur le backend.
- Auth : requise.
- Path params :
  - `track_id` requis.
- Reponse : Le flux binaire du fichier audio (`audio/mpeg` ou `audio/mp4`).

#### `DELETE /me/sync/files/{track_id}`
- Usage : Supprimer le fichier audio physique stocké sur le backend.
- Auth : requise.
- Path params :
  - `track_id` requis.
- Reponse `data` :
```json
{
  "track_id": "track_local_123",
  "deleted": true
}
```

#### `GET /me/sync/files`
- Usage : Lister les fichiers audio locaux stockés et synchronisés sur le cloud pour cet utilisateur.
- Auth : requise.
- Reponse `data` :
```json
{
  "items": [
    {
      "track_id": "track_local_123",
      "size_bytes": 10485760,
      "uploaded_at": "2026-06-10T20:25:00Z"
    }
  ]
}
```

## API jobs et downloads

### `GET /downloads`
- Usage : lister les jobs de telechargement de l'utilisateur.
- Auth : requise.
- Query params :
  - `status` optionnel
  - `limit` optionnel, defaut 20, max 100
  - `cursor` optionnel
- Reponse `data` :
```json
{
  "items": [
    {
      "id": "job_1",
      "track_id": "trk_aura_123",
      "provider_name": "backend",
      "operation_type": "download",
      "status": "running",
      "progress_percent": 42.0,
      "error_code": null,
      "error_message": null,
      "attempt_count": 1,
      "created_at": "2026-04-02T10:00:00Z",
      "updated_at": "2026-04-02T10:03:00Z"
    }
  ]
}
```
- Reponse `meta` :
```json
{
  "next_cursor": null
}
```
- Erreurs attendues :
  - `unauthorized`

Le champ `operation_type` vaut `download` pour le flux standard et `manual_reassign` lorsqu'une
réassignation explicite de la source audio a été demandée. Seule cette dernière autorise le client
à invalider son cache de streaming ; elle ne constitue jamais une instruction de supprimer un
fichier hors-ligne privé.

### `POST /downloads`
- Usage : demander au backend de preparer ou lancer un telechargement pour une piste AURA.
- Auth : requise.
- Body :
```json
{
  "track_id": "trk_aura_123",
  "source_hint": {
    "provider_name": "deezer",
    "provider_track_id": "12345"
  }
}
```
- Regles :
  - `source_hint` est optionnel
  - le backend reste libre de choisir la meilleure strategie interne
  - aucun flow de selection de source n'est fige dans ce contrat
- Reponse `data` :
```json
{
  "job_id": "job_1",
  "track_id": "trk_aura_123",
  "status": "queued"
}
```
- Erreurs attendues :
  - `invalid_request`
  - `unauthorized`
  - `not_found`
  - `job_failed`

### `POST /downloads/{id}/retry`
- Usage : relancer un job de telechargement echoue ou annule.
- Auth : requise.
- SEC-005.1 : un job `manual_reassign` reçoit HTTP400 sans mutation, car le
  schéma ne conserve pas la vidéo choisie. Utiliser une nouvelle réassignation
  explicite ou `POST /downloads/{id}/resolve` avec un `video_id` non vide ; cette
  résolution conserve le remplacement global et son historique, sans ancien cache.
  Une source perdue ne déclenche jamais une recherche implicite de remplacement.
- Path params :
  - `id` identifiant job
- Body : aucun.
- Reponse `data` :
```json
{
  "job_id": "job_1",
  "status": "queued",
  "attempt_count": 2
}
```
- Erreurs attendues :
  - `unauthorized`
  - `not_found`
  - `conflict`

### `DELETE /downloads/{id}`
- Auth : JWT utilisateur vérifié, propriétaire obligatoire.
- Succès : HTTP 204, corps vide. Le job est supprimé logiquement et sa tentative ne
  peut plus publier. L'arrêt physique et le nettoyage privé peuvent se poursuivre
  en arrière-plan ; aucun suivi HTTP 202 n'est introduit.
- Un ID adverse et un ID absent produisent le même HTTP 404. Répéter DELETE après
  suppression peut donc produire 404 sans effet supplémentaire.
- ID dangereux : HTTP 400. Mutation concurrente incompatible : HTTP 409.
- Indisponibilité SQL ou suppression non démontrée : HTTP 503, sans faux succès.
- Les fichiers de travail sont ciblés exactement ; la bibliothèque personnelle et
  le cache partagé ne sont pas supprimés.

Pour create/retry/resolve/reassign, une représentation SQL non vérifiable donne
503, même si son commit est ensuite confirmé. Le service conserve la supervision
du travail confirmé ; le client peut relire la liste de jobs puis réessayer. Une
issue SQL inconnue interdit une nouvelle tentative concurrente pour la même paire
utilisateur/piste. Les formes des réponses de succès restent inchangées.

Le GET fichier relit le propriétaire et l'état sous la même garde que DELETE.
La sélection est sans backfill ni publication ; un flux autorisé avant DELETE
peut se terminer. Une réponse 204 ne révoque pas les fichiers déjà synchronisés.

### `GET /jobs/{id}`
- Usage : consulter l'etat d'un job asynchrone user-scoped.
- Auth : requise.
- Path params :
  - `id` identifiant job
- Reponse `data` :
```json
{
  "id": "job_1",
  "kind": "download",
  "status": "running",
  "progress_percent": 42.0,
  "result": null,
  "error": null,
  "created_at": "2026-04-02T10:00:00Z",
  "updated_at": "2026-04-02T10:03:00Z"
}
```
- Erreurs attendues :
  - `unauthorized`
  - `not_found`

## Historique collaboratif des remplacements audio — SEC-005

`POST /downloads/reassign` conserve son contrat201/job existant et accepte en
plus `reason` optionnel : `incorrect_audio`, `quality`, `wrong_version`, `other`.
Le `track_id` conserve exactement l'identité audio persistée, y compris les
formats historiques `track_…` et `track:…`, en plus de `trk_…`. Il est borné à
250 caractères ASCII alphanumériques, `_`, `-` et `:` après le préfixe ; aucun
décodage, renommage ou rapprochement par métadonnées n'est effectué. Une identité
invalide donne HTTP400 avant mutation. Le choix reste explicite, global et audité ;
la propagation ne remplace que les copies natives prouvées, jamais les uploads
privés d'autres membres. Les gardes JWT, propriétaire du job et tentative restent
obligatoires.
Le motif `reason` n'est pas du texte libre ; source_hint, tokens, URL source et email ne
sont pas recopiés dans l'historique. L'acteur vient du JWT vérifié, jamais du payload.

`GET /me/audio-replacements` exige un JWT valide. Cet historique des actions
**globales partagées** est consultable par les membres authentifiés, y compris
pour une action d'un autre membre ; il ne contient aucune bibliothèque privée.
Filtres optionnels `track_id` (512 caractères max), `before` (séquence exclusive)
et `limit` (1..100, défaut50). Enveloppe :

```json
{"data":{"items":[{"sequence":1,"event_id":"internal-attempt-id","job_id":"job_example","track_id":"trk_example","actor_id":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa","operation":"shared_audio_replace","reason":"incorrect_audio","created_at":"2026-10-22T18:00:00+00:00","updated_at":"2026-10-22T18:00:10+00:00","old_sha256":"empreinte-SHA256-ancienne","new_sha256":"empreinte-SHA256-nouvelle","status":"succeeded"}],"next_cursor":null}}
```

Les empreintes sont nulles avant disponibilité des audios. États : `pending`
(tentative engagée), `publishing` (intention durable avant effets), `succeeded`
(audio/propagation/statut job confirmés), `failed` (pas d'effet établi), `partial`
(effet incomplet), `cancelled`, `indeterminate` (interruption/confirmation manquante).
Le statut d'échec d'un job ne signifie donc pas toujours absence de tout effet
global : consulter l'événement partiel, ne pas réessayer aveuglément en supposant
un rollback global. Une panne du journal avant publication interdit celle-ci.
Une panne après effet ne produit jamais un faux événement de succès.
Erreur503 si le journal est indisponible. Aucun endpoint de suppression de
l'historique ou de restauration d'anciens fichiers n'est ajouté. Une interface
future peut lire cette API et afficher les en-têtes ; aucun client n'est modifié.

## Repli manuel SoundCloud (SND-FALLBACK-001)

YouTube Music reste la source automatique et par défaut. Aucune recherche SoundCloud n'est lancée sans demande explicite de l'utilisateur.

- `GET /downloads/soundcloud/candidates` (JWT requis, limite 15 requêtes/min par utilisateur) :
  - Paramètres optionnels : `artist`, `title`, `query`, `duration_ms` (`>= 1`), `limit` (`1..20`, défaut `10`).
  - Utilise `api-v2.soundcloud.com/search/tracks` avec extraction/rafraîchissement automatique du `client_id` public et cache mémoire 5 min.
  - Exclut les pistes bloquées ou extraits Go+ 30 s (`policy in (SNIP, BLOCK)`, transcodings tous `snipped`, ou `full_duration > 60 s` et `duration <= 35 s`).
  - Trie les pistes complètes par correspondance métadonnées (titre/artiste/version/durée Deezer si fournie) et bonus logarithmique sur `likes_count`.
  - Chaque élément de `data.items` ajoute `provider: "soundcloud"`, `likes_count` et `source_url` (en conservant la forme de `YtmCandidate`).
  - Erreurs : `401` sans JWT valide, `429` au-delà de la limite, `503` si SoundCloud est indisponible.
- `POST /downloads/{job_id}/resolve` et `POST /downloads/reassign` acceptent un champ optionnel `provider: "youtube" | "soundcloud"` (défaut `"youtube"`).
  - Pour `provider="soundcloud"`, `video_id` doit être un identifiant numérique SoundCloud (`1..20` chiffres), sinon HTTP `400`.
  - L'extraction audio utilise `https://api.soundcloud.com/tracks/{id}` avec le sélecteur `bestaudio[format_id!*=preview]/best[format_id!*=preview]` (sans `po_token` ni `ejs:github`). Si seul un extrait 30 s existe, le job échoue avec `error_code = "soundcloud_preview_only"`.

## Hors perimetre explicite de cette API
- la bibliotheque locale issue de `MediaStore`
- la fusion local + online dans `Search`
- la `priority queue`
- la pile de navigation
- le niveau de scroll

## Extension additive multi-artistes et rattrapage version 1

Les résumés catalogue, métadonnées source de playlist et fichiers cloud acceptent `artists[]` ordonné ; les champs singuliers sont conservés. Une absence de tableau dans un ancien client ne doit pas effacer les crédits connus. `POST /me/metadata/resolve`, authentifié, complète des métadonnées publiques à partir d'une référence exacte ou d'une correspondance unique (titre/version, principal, durée et album connu). `resolved`, `needs_review` et `unidentified` sont distincts d'une erreur temporaire HTTP 503. Aucun lien audio n'est créé.

Le PUT de métadonnées existant accepte `fill_missing_only`, `expected_updated_at` et `metadata_transition_version`. Il exige un vrai fichier cloud personnel et compare la révision sous le verrou existant (409 si édition concurrente). Les champs déjà renseignés et les crédits manuels sont conservés. Une transition non résolue peut être complétée ensuite depuis une référence fournisseur exacte. Les résultats contiennent `metadata_transition_version` et `metadata_transition_status`.

Dans la RPC d'actualisation existante, une confirmation de bibliothèque `confirmed_links[source] = "aura-track-link:" + targetTrackId` réutilise directement le pointeur audio sans occurrence intermédiaire. Pour un titre déjà importé, seules ses occurrences source changent de pointeur ; IDs, ordre et éditions sont conservés. Les exclusions manuelles priment, les baux actifs ne sont pas écrasés.

## Mix découverte hebdomadaire

JWT vérifié obligatoire pour `GET /me/weekly-mix`, `POST /me/weekly-mix` et
`POST /me/weekly-mix/refresh`. Le propriétaire est exclusivement le sujet authentifié.
GET ne crée aucune inscription ni acquisition. POST inscrit/actualise le profil ;
refresh demande explicitement une nouvelle génération. Corps :
`{"artists":[{"name":"Artiste","deezer_id":"123"}],"known_ids":["trk_..."],"known_titles":["Titre"],"known_tracks":[{"id":"trk_...","title":"Titre","isrc":"GBDUW0000059"}]}`.
`known_tracks` est facultatif (défaut liste vide, 50 000 entrées maximum) : ID requis
non vide de 250 caractères maximum, titre facultatif/null de 250 caractères maximum,
ISRC facultatif/null normalisé. Il associe les codes aux libellés sans lecture
fournisseur supplémentaire ; les profils hérités restent acceptés et un serveur
hérité ignore ce champ. Les codes égaux excluent une nouveauté ; des codes différents
peuvent passer malgré les mêmes libellés. Un code absent conserve le repli historique.
Le champ n'est pas une nouvelle clé de ressource et ne crée aucun favori.
Limites : vingt graines, cinquante mille références/titres, libellés de 250 caractères,
ID artiste Deezer numérique optionnel. Un profil de préparation est figé ; le suivant
est conservé séparément. Doublons de commande en cours coalescés ; 429 si renouvellement
rapproché dans les soixante secondes.

Enveloppe habituelle, data contient `status` (`uninitialized`, `pending`, `preparing`,
`ready`, `failed`), `ready_count`, `total=30`, `week` (date du lundi Europe/Paris),
`message` optionnel et `tracks`. Le tableau reste vide avant trente paires audio/JSON
personnelles valides et distinctes ; le statut des jobs ou le cache global seul ne
suffisent pas. Une piste prête expose seulement `id`, `title`, `artist_name`,
`album_title`, `duration_ms`, `cover_uri`, `isrc` facultatif/null. Aucun chemin local, source audio ou job
interne n'est exposé. L'accès audio garde les endpoints authentifiés existants.
Contrat complet : `docs/architecture/weekly-discovery.md`.

Les métadonnées cloud/cache conservent de façon additive `metadata_provenance` et
`recording_metadata` ; voir `docs/architecture/metadata-conservation.md`. Ces objets
ne modifient pas les tags physiques et sont ignorables par les anciens clients.

## Résolution ISRC ciblée — L5

Les durées de `TrackSummary` sont facultatives : les clients acceptent omission
et null comme inconnus. La projection `/search` renvoie 0 si le fournisseur n'a
pas de durée, pour les clients hérités qui exigeaient un entier. Les données
catalogue ne sont pas modifiées et 0 n'autorise aucun rapprochement strict.

Pour une correction explicite d'un choix utilisateur, l'endpoint de métadonnées
personnelles existant accepte `replace_isrc=true`, `expected_isrc` et
`expected_updated_at`, avec un nouvel `isrc` valide. Ce mode écrit seulement le
code personnel sous verrou, vérifie le code/révision attendus (409 en cas de
concurrence), et accepte une répétition déjà appliquée sans nouvelle écriture.
Sans ce mode, valeur connue/null/conflit gardent leur conservation antérieure.
Aucun SQL, privilège ou endpoint supplémentaire.
Le client encode ce mode sans champs de métadonnées null par défaut : un serveur
ancien ignorant le nouveau drapeau conserve ainsi aussi le titre, l'album et la
pochette. Les demandes ordinaires de métadonnées gardent leur contrat explicite-null.

POST /me/metadata/resolve accepte isrc_only: boolean facultatif, false par défaut.
L’authentification existante reste requise. Avec true : code cible déjà connu
renvoyé sans appel catalogue ; sinon référence Deezer exacte, détail via le
client/cache existant et vérification de l’ID retourné. Une référence inconnue
ou Spotify côté serveur ne déclenche pas de recherche par titre ; le client
Spotify peut lire sa référence exacte via sa session fournisseur existante.
Un code absent/invalide donne unidentified, une référence contradictoire
needs_review. La version serveur reste 1. Le détail déjà obtenu peut retourner
les champs facultatifs title/artists/album_title/duration_ms/cover_uri pour
contrôler un rapprochement local ; ce mode ne les écrit pas sur la cible.
Un code déjà connu reste renvoyé sans requête ni garantie de détail complet.
Les requêtes et clients hérités gardent leur fonctionnement.
Aucun endpoint, table ou privilège supplémentaire ; migration ISRC L2 seule.

## Catalogue SQL des audios disponibles

`GET /me/catalogue/audio` exige une session. Paramètres : `limit`1..100 (défaut50),
`cursor` facultatif, opaque,512 caractères au plus. Réponse enveloppée :
`items` et `next_cursor`. Chaque titre expose `id`, `title`, `artist_name`,
`album_title`, `artist_id`, `album_id`, `duration_ms`, `artists`, `isrc`, `cover_uri`.
Un champ inconnu reste nul. Seuls les Tracks reliés à un asset SQL disponible
et encore vérifiable dans le cache audio natif sont retournés. Une ligne SQL
stale ou une fiche Deezer sans audio ne constitue pas un candidat.

Catalogue commun uniquement ; les fichiers privés restent dans `/me/sync/files`
du compte. Le GET ne crée ni fichier ni acquisition ni appartenance à la bibliothèque.
Pas de chemin, empreinte, reçu ou source audio dans la réponse.401 sans session,
422 pour paramètres invalides,503 si le catalogue SQL est indisponible.
Les anciens audios à identifiant local sont recensés dans le registre serveur
avec `track_id=NULL` et ne sont pas exposés globalement sans rattachement fiable.
Contrat : `docs/architecture/audio-backed-catalogue.md`.

## Second mix : Exploration artistes — routes et réponses

Contrat : `docs/architecture/artist-exploration.md`. Les routes authentifiées
`GET/POST /me/artist-exploration`, `POST /me/artist-exploration/refresh`,
`GET /me/artist-exploration/procedure`, `GET/POST /me/artist-exploration/feedback`
et `POST /me/artist-exploration/library` ont leurs propres états et avis.
Le propriétaire vient uniquement du JWT vérifié ; les champs owner/user_id
du corps ne constituent jamais une autorité. Les routes weekly-mix sont conservées.

Le profil reprend artists/known_ids/known_titles/known_tracks. Chaque graine accepte
`weight` facultatif, fini, entre 0 et 1000000. Les réponses de mix ajoutent
`kind=artist_exploration`, `coverage` (id AURA artiste, name, known, total,
complete, fresh, updated_at epoch secondes), `quotas` et `target_quotas` (A/B/C).
Les trente pistes prêtes ajoutent `layer` et `reason` facultatifs. Avant disponibilité,
tracks reste vide ; couverture et progression peuvent être consultées.
La procédure reprend l'enveloppe existante avec événements de couverture/couches
et répartition réelle. Les GET ne déclenchent ni collecte ni acquisition.
Les avis -1/0/1 suivent la bibliothèque explicite et leur effet contextuel est
recalculé depuis les avis courants ; annuler +1 ne retire pas la bibliothèque.
Tout ancien client accepte les champs facultatifs ; aucun changement SQL/Room.

## Bibliothèque et avis du mix hebdomadaire existant

Les fichiers cloud peuvent exposer `library_visible=false` : ressources lisibles,
à exclure des vues de bibliothèque. Champ additif, true par défaut pour les anciens
fichiers/contrats. POST `/me/weekly-mix/library` reçoit `track_id`, exige une référence
proposée au compte authentifié et confirme son ajout sans job ni copie audio.
GET `/me/weekly-mix/feedback?track_id=...` et POST avec `track_id`, `value` (-1/0/1)
gèrent les pouces : haut ajoute à la bibliothèque, bas exclut des recommandations,
0 annule le vote. Le refus n’interdit pas une acquisition manuelle ultérieure.
Voir `docs/architecture/weekly-discovery.md` ; provenance, crédits et ISRC préservés.

GET `/me/weekly-mix/procedure` (JWT obligatoire) renvoie `available`, `week`,
`status`, `events` et `selected` du compte courant. Chaque événement comporte
`phase`, `title`, `items` ; une référence expose seulement `id`, `title`, `artist`,
`reason`, et la sélection finale expose `available`. Aucun appel fournisseur ou
téléchargement n'est déclenché. Les traces anciennes absentes sont signalées ;
aucune reconstitution. Budgets : 160 événements, 250 références par événement,
chaînes de trace limitées à 250 caractères. Pas de secrets, URL audio ou source_hint.

## Accueil : disponibilité des mix et acquisitions cloud

Les GET des deux mix ajoutent `generation_id`, `verified_at` et `valid_until`
(lundi06:00 Europe/Paris, décalage été/hiver compris). Le compteur contrôle les
fichiers personnels réels, une seule fois par identifiant. Un ancien mix passe
à `pending`, compteur0, sans titres ; un état enregistré prêt avec fichier absent
expose `incomplete`, son compteur réel et aucun titre. Le worker conserve sa
réparation/gestion d’échec. Ces ajouts sont tolérés par les clients précédents.

`GET /me/catalogue/audio/recent?limit=4` (1..20, JWT obligatoire) lit l’index privé
avec le client utilisateur, filtre la bibliothèque visible et une acquisition
datée. Réponse `data.items` : `id`, `title`, `artist_name`, `album_title`,
`artist_id`, `album_id`, `duration_ms`, `cover_uri`, `isrc` nullable et
`cloud_acquired_at` ISO8601. Ordre décroissant par acquisition puis ID stable.
Les fichiers manquants/modifiés, dates non prouvées et découvertes masquées sont
exclus. Lecture bornée à100 candidats SQL, aucune acquisition/synchronisation
complète. Échec503 local à la section ; aucun repli sur `tracks.updated_at`.
Contrat détaillé : `docs/architecture/home-state-and-cloud-recency.md`.
