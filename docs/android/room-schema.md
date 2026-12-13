# Room Schema

## Objectif
Definir le schema detaille de `Room` pour AURA, avec les cles, les relations et les contraintes qui doivent permettre une utilisation hors ligne robuste.

## Principes generaux
- `Room` est la source de verite de l'etat applicatif AURA.
- Chaque piste connue par AURA recoit un `id` interne stable.
- Les fichiers locaux observes via `MediaStore` sont relies a ces pistes, mais ne remplacent pas les tables metier.
- La `priority queue` n'est pas persistee en base.
- Un seul snapshot de lecture actif est conserve.
- Les statistiques sont stockees a la fois en evenements fins et en agregats.

## Quand une piste online entre dans Room
- Une piste online n'entre pas dans `Room` pour un simple resultat de recherche transitoire.
- Une piste online est inseree ou mise a jour dans `Room` des qu'au moins une des actions suivantes survient :
  - lancement de lecture
  - ajout a une playlist
  - like
  - ouverture d'une page album ou artiste necessitant un cache detaille
  - lancement ou preparation d'un telechargement
- Les resultats de recherche online non actionnes restent ephemeres tant qu'ils ne deviennent pas utiles a l'etat metier.

## Convention des identifiants AURA

Toutes les PK des tables d'entites metier sont des `TEXT` avec un format prefixe deterministe.

| Entite | Format PK | Exemple |
|---|---|---|
| Track (local) | `track:local:{mediaStoreId}` | `track:local:42` |
| Artist | `artist:{slug}` | `artist:daft-punk` |
| Album | `album:{slug_artiste}:{slug_album}` | `album:daft-punk:discovery` |

Le slug est produit par la fonction `normalize` : lowercase, remplacement des caracteres non-lettre/non-chiffre Unicode (`\p{L}\p{N}`) par des tirets, trim. Si le resultat est vide (nom compose uniquement de ponctuation), un hash SHA-256 tronque a 16 caracteres hexadecimaux sert de fallback deterministe.

Les FK (`primary_artist_id`, `album_id`, `track_id`, etc.) referencent directement ces PK.

Regles importantes :
- ces conventions s'appliquent au catalogue local stocke dans `Room` a partir de `MediaStore` et des actions locales utilisateur ;
- elles garantissent une stabilite locale raisonnable sur un appareil, mais ne definissent pas a elles seules l'identite cloud d'une entite online ;
- le client ne doit jamais supposer qu'un `track:local:*`, `artist:*` ou `album:*` local correspond directement a un identifiant backend ;
- la reconciliation local <-> online se fait par matching sur les metadonnees puis par persistance de mappings dedies, en priorite via `track_source_links`.

## Migration ISRC 10 → 11

Migration additive : `tracks.isrc TEXT NULL`, index non unique `index_tracks_isrc`,
`playlist_items.source_isrc TEXT NULL` pour la cible de l’occurrence lorsque son
Track lié fournit un autre audio. Aucun changement de FK, favori, position, fichier
ou occurrence. Valeurs existantes initialisées à null, aucun backfill ni réseau.
Les upserts de Track conservent les codes valides existants et retournent les
conflits ; voir le [contrat ISRC](../architecture/isrc-track-contract.md).

## Tables

La migration 5 → 6 ajoute l’identité de compte de l’outbox et du curseur
batch, ainsi que `playlist_sync_state` (dernière révision appliquée à chaque
playlist) et `playlist_snapshot_state` (dernière révision observée par compte).
Un curseur hérité sans compte provoque une nouvelle hydratation.
La migration 6 → 7 conserve la référence Spotify/Deezer et sa révision dans
l’état de synchronisation de la playlist. Les playlists sans association
commencent à la révision 0.
La migration 7 → 8 ajoute le dernier bilan d’actualisation confirmé à cet
état. Les métadonnées d’une nouvelle occurrence alimentent les champs
manquants de `tracks`. Les liens média restent locaux.
La même migration garde temporairement la demande d’actualisation préparée.
Un accusé perdu est rejoué avec le même identifiant et le même inventaire.
La migration 8 → 9 conserve l’identifiant de l’occurrence active et le
compte Aura du snapshot de lecture. Les anciens snapshots restent
restaurables localement selon le propriétaire connu de la playlist.
Seuls les nouveaux snapshots attribués au compte actif remontent au serveur.

### `artists`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant AURA |
| `name` | `TEXT` | no | INDEX | nom affiche |
| `normalized_name` | `TEXT` | no | INDEX | nom normalise pour recherche |
| `picture_uri` | `TEXT` | yes |  | image locale ou distante |
| `artwork_origin` | `TEXT` | yes |  | `mediastore`, `backend_remote`, `provider_remote`, `unknown` |
| `artwork_last_resolved_at` | `INTEGER` | yes |  | dernier enrichissement image |
| `summary` | `TEXT` | yes |  | resume enrichi |
| `created_at` | `INTEGER` | no |  | epoch ms |
| `updated_at` | `INTEGER` | no |  | epoch ms |

Constraints:
- `UNIQUE(normalized_name)` seulement si la fusion canonique d'artistes est jugee fiable. Sinon, simple index.

### `albums`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant AURA |
| `primary_artist_id` | `TEXT` | yes | FK -> `artists.id` | artiste principal |
| `title` | `TEXT` | no | INDEX | titre album |
| `normalized_title` | `TEXT` | no | INDEX | titre normalise |
| `cover_uri` | `TEXT` | yes |  | cover locale ou distante |
| `artwork_origin` | `TEXT` | yes |  | `mediastore`, `backend_remote`, `provider_remote`, `unknown` |
| `artwork_last_resolved_at` | `INTEGER` | yes |  | dernier enrichissement image |
| `release_date` | `TEXT` | yes |  | ISO date ou annee |
| `track_count` | `INTEGER` | yes |  | nombre de pistes |
| `created_at` | `INTEGER` | no |  | epoch ms |
| `updated_at` | `INTEGER` | no |  | epoch ms |

Indexes:
- `INDEX(primary_artist_id, normalized_title)`

### `tracks`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant AURA |
| `isrc` | `TEXT` | yes | INDEX non unique | code cible normalisé, jamais PK |
| `primary_artist_id` | `TEXT` | yes | FK -> `artists.id` | artiste principal |
| `album_id` | `TEXT` | yes | FK -> `albums.id` | album principal |
| `title` | `TEXT` | no | INDEX | titre |
| `normalized_title` | `TEXT` | no | INDEX | titre normalise |
| `display_artist_name` | `TEXT` | no |  | chaine affichee |
| `display_album_title` | `TEXT` | yes |  | chaine affichee |
| `duration_ms` | `INTEGER` | yes |  | duree connue |
| `cover_uri` | `TEXT` | yes |  | image locale ou distante |
| `artwork_origin` | `TEXT` | yes |  | `mediastore`, `backend_remote`, `provider_remote`, `unknown` |
| `artwork_last_resolved_at` | `INTEGER` | yes |  | dernier enrichissement image |
| `canonical_audio_source_type` | `TEXT` | no |  | `local`, `downloaded`, `stream`, `cloud_only` |
| `is_liked` | `INTEGER` | no |  | booleen denormalise |
| `is_downloaded_by_aura` | `INTEGER` | no |  | booleen denormalise |
| `is_explicit` | `INTEGER` | yes |  | booleen |
| `popularity` | `INTEGER` | yes |  | metadata provider |
| `genres_json` | `TEXT` | yes |  | liste json si connue |
| `created_at` | `INTEGER` | no |  | epoch ms |
| `updated_at` | `INTEGER` | no |  | epoch ms |

Indexes:
- `INDEX(primary_artist_id)`
- `INDEX(album_id)`
- `INDEX(normalized_title, primary_artist_id)`

### `track_media_links`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant local |
| `track_id` | `TEXT` | no | UNIQUE FK -> `tracks.id` | un seul fichier local par piste AURA dans ce schema |
| `media_store_id` | `INTEGER` | no | UNIQUE | identifiant MediaStore |
| `content_uri` | `TEXT` | no |  | URI Android |
| `file_size_bytes` | `INTEGER` | yes |  | taille |
| `mime_type` | `TEXT` | yes |  | type MIME |
| `date_modified_epoch_ms` | `INTEGER` | yes |  | date systeme |
| `availability_status` | `TEXT` | no |  | `present`, `missing`, `stale` |
| `last_scanned_at` | `INTEGER` | no |  | dernier passage d'indexation |

### `track_source_links`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant local |
| `track_id` | `TEXT` | no | FK -> `tracks.id` | piste AURA |
| `usage_type` | `TEXT` | no | INDEX | `search`, `stream`, `download`, `metadata` |
| `provider_name` | `TEXT` | no | INDEX | `deezer`, `tidal_bridge`, autre |
| `provider_track_id` | `TEXT` | no |  | id externe |
| `provider_album_id` | `TEXT` | yes |  | id album externe |
| `provider_artist_id` | `TEXT` | yes |  | id artiste externe |
| `match_score` | `REAL` | yes |  | score de correspondance |
| `is_active_for_usage` | `INTEGER` | no |  | booleen |
| `metadata_json` | `TEXT` | yes |  | payload source utile |
| `created_at` | `INTEGER` | no |  | epoch ms |
| `updated_at` | `INTEGER` | no |  | epoch ms |

Constraints:
- `UNIQUE(track_id, usage_type, provider_name, provider_track_id)`

### `artist_source_links`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant local |
| `artist_id` | `TEXT` | no | FK -> `artists.id` | artiste local AURA |
| `usage_type` | `TEXT` | no | INDEX | `search`, `metadata`, `detail` |
| `provider_name` | `TEXT` | no | INDEX | `aura_backend`, `deezer`, autre |
| `provider_artist_id` | `TEXT` | no |  | id externe ou backend |
| `match_score` | `REAL` | yes |  | score de correspondance |
| `is_active_for_usage` | `INTEGER` | no |  | booleen |
| `metadata_json` | `TEXT` | yes |  | payload de resolution utile |
| `created_at` | `INTEGER` | no |  | epoch ms |
| `updated_at` | `INTEGER` | no |  | epoch ms |

Constraints:
- `UNIQUE(artist_id, usage_type, provider_name, provider_artist_id)`

### `album_source_links`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant local |
| `album_id` | `TEXT` | no | FK -> `albums.id` | album local AURA |
| `usage_type` | `TEXT` | no | INDEX | `search`, `metadata`, `detail` |
| `provider_name` | `TEXT` | no | INDEX | `aura_backend`, `deezer`, autre |
| `provider_album_id` | `TEXT` | no |  | id externe ou backend |
| `provider_artist_id` | `TEXT` | yes |  | artiste externe associe |
| `match_score` | `REAL` | yes |  | score de correspondance |
| `is_active_for_usage` | `INTEGER` | no |  | booleen |
| `metadata_json` | `TEXT` | yes |  | payload de resolution utile |
| `created_at` | `INTEGER` | no |  | epoch ms |
| `updated_at` | `INTEGER` | no |  | epoch ms |

Constraints:
- `UNIQUE(album_id, usage_type, provider_name, provider_album_id)`

### `track_likes`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `track_id` | `TEXT` | no | PK FK -> `tracks.id` | piste likee |
| `liked_at` | `INTEGER` | no |  | epoch ms |
| `source_context_type` | `TEXT` | yes |  | contexte du like |
| `source_context_id` | `TEXT` | yes |  | identifiant source |

Rule:
- `tracks.is_liked` doit refleter l'existence ou non d'une ligne dans `track_likes`.

### `playlists`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant AURA |
| `name` | `TEXT` | no | INDEX | nom playlist |
| `cover_uri` | `TEXT` | yes |  | cover ou mosaique calculee |
| `is_pinned` | `INTEGER` | no |  | booleen |
| `created_at` | `INTEGER` | no |  | epoch ms |
| `updated_at` | `INTEGER` | no |  | epoch ms |

### `playlist_items`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant item |
| `playlist_id` | `TEXT` | no | FK -> `playlists.id` | playlist |
| `track_id` | `TEXT` | no | FK -> `tracks.id` | piste |
| `position` | `INTEGER` | no | INDEX | ordre explicite |
| `added_at` | `INTEGER` | no |  | secours en cas de reordonnancement |
| `added_from_context_type` | `TEXT` | yes |  | origine d'ajout |
| `added_from_context_id` | `TEXT` | yes |  | origine d'ajout |

Constraints:
- `UNIQUE(playlist_id, position)`
- un meme `track_id` peut apparaitre plusieurs fois dans une playlist.
- La synchronisation met à jour les playlists et les occurrences par leur clé primaire. Une collision sur `(playlist_id, position)` doit échouer ou être résolue dans la transaction de réconciliation. Un remplacement SQLite ne doit jamais supprimer une occurrence ou un parent pour résoudre cette collision.

### `playlist_sync_state`

La migration 5 vers 6 ajoute un état local pour chaque playlist confirmée
par le serveur. La ligne garde l'identifiant de playlist, le propriétaire,
l'horodatage serveur, le jeton d'ordre opaque et la révision appliquée.
Une attribution obtenue avant résolution d'une opération historique ne
constitue pas à elle seule une confirmation d'application. Une playlist
locale sans révision appliquée reste conservée si elle est absente. La
suppression de la playlist supprime uniquement son état et ses occurrences.
Les nouvelles opérations de playlist dans `sync_outbox` portent le compte
qui les a créées lorsque la session est connue. Le dépilement conserve les
opérations des autres comptes. Une opération historique dépourvue de
propriétaire reste protégée tant que sa cible ne peut pas être attribuée.

### `playback_snapshots`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | valeur fixe recommandee : `active` |
| `current_track_id` | `TEXT` | yes | FK -> `tracks.id` | piste courante |
| `playback_context_type` | `TEXT` | yes |  | `playlist`, `album`, `artist_mix`, `search_result`, `library`, `single_track` |
| `playback_context_id` | `TEXT` | yes |  | identifiant contexte |
| `playback_context_index` | `INTEGER` | yes |  | position actuelle dans le contexte |
| `position_ms` | `INTEGER` | no |  | progression courante |
| `shuffle_enabled` | `INTEGER` | no |  | booleen |
| `repeat_mode` | `TEXT` | no |  | `off`, `one`, `all` |
| `updated_at` | `INTEGER` | no |  | epoch ms |

Rule:
- une seule ligne active doit exister.

### `history_items`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant item |
| `track_id` | `TEXT` | no | FK -> `tracks.id` | piste |
| `listening_session_id` | `TEXT` | yes | FK -> `listening_sessions.id` | session source |
| `played_at` | `INTEGER` | no | INDEX | date d'ecoute |
| `completion_percent` | `REAL` | yes |  | progression finale |
| `was_skipped` | `INTEGER` | no |  | booleen |
| `source_context_type` | `TEXT` | yes |  | contexte source |
| `source_context_id` | `TEXT` | yes |  | id contexte |

Retention:
- historique long local
- eligible a la sync cloud

### `download_jobs`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant job |
| `track_id` | `TEXT` | no | FK -> `tracks.id` | piste cible |
| `provider_name` | `TEXT` | no |  | source ou backend |
| `status` | `TEXT` | no | INDEX | `queued`, `running`, `succeeded`, `failed`, `cancelled` |
| `progress_percent` | `REAL` | yes |  | progression |
| `error_code` | `TEXT` | yes |  | code erreur |
| `error_message` | `TEXT` | yes |  | message erreur |
| `attempt_count` | `INTEGER` | no |  | nombre de tentatives |
| `created_at` | `INTEGER` | no |  | epoch ms |
| `updated_at` | `INTEGER` | no |  | epoch ms |
| `archived_in_cloud_at` | `INTEGER` | yes |  | archive cloud |
| `purge_after_at` | `INTEGER` | yes |  | date de purge locale |

Retention:
- conserver les jobs actifs localement
- autoriser la purge locale des jobs termines apres archivage cloud

### `recent_searches`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant local |
| `query` | `TEXT` | no | UNIQUE | texte cherche |
| `searched_at` | `INTEGER` | no | INDEX | date de derniere utilisation |

Retention:
- liste glissante limitee aux 10 recherches les plus recentes

### `listening_sessions`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant session |
| `started_at` | `INTEGER` | no | INDEX | debut |
| `ended_at` | `INTEGER` | yes |  | fin |
| `source_type` | `TEXT` | yes |  | `playlist`, `album`, `search`, `library`, `single_track` |
| `source_id` | `TEXT` | yes |  | id source |
| `network_type` | `TEXT` | yes |  | `offline`, `wifi`, `cellular`, autre |
| `total_listening_ms` | `INTEGER` | no |  | temps cumule |

### `playback_events`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant evenement |
| `session_id` | `TEXT` | no | FK -> `listening_sessions.id` | session parente |
| `track_id` | `TEXT` | no | FK -> `tracks.id` | piste |
| `event_type` | `TEXT` | no | INDEX | `play`, `pause`, `resume`, `seek`, `complete`, `skip`, `like` |
| `occurred_at` | `INTEGER` | no | INDEX | date evenement |
| `position_start_ms` | `INTEGER` | yes |  | position initiale |
| `position_end_ms` | `INTEGER` | yes |  | position finale |
| `completion_percent` | `REAL` | yes |  | completion finale si pertinente |
| `skip_reason` | `TEXT` | yes |  | `manual`, `next`, `error`, `autoplay` |
| `liked_during_playback` | `INTEGER` | no |  | booleen |

### `user_track_stats`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant agrege |
| `track_id` | `TEXT` | no | FK -> `tracks.id` | piste |
| `period_type` | `TEXT` | no | INDEX | `day`, `week`, `month`, `all_time` |
| `period_start` | `TEXT` | no | INDEX | debut de periode ISO |
| `play_count` | `INTEGER` | no |  | nombre de lectures |
| `skip_count` | `INTEGER` | no |  | nombre de skips |
| `complete_play_count` | `INTEGER` | no |  | lectures completes |
| `last_played_at` | `INTEGER` | yes |  | derniere ecoute |
| `total_listening_ms` | `INTEGER` | no |  | temps cumule |
| `average_completion_percent` | `REAL` | yes |  | moyenne |
| `queue_add_count` | `INTEGER` | no |  | ajouts en queue |
| `playlist_add_count` | `INTEGER` | no |  | ajouts en playlist |

Constraints:
- `UNIQUE(track_id, period_type, period_start)`

### `user_settings`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | valeur fixe recommandee : `default` |
| `sync_enabled` | `INTEGER` | no |  | booleen |
| `online_search_enabled` | `INTEGER` | no |  | booleen |
| `online_search_network_policy` | `TEXT` | no |  | `wifi_only`, `any_network`, `disabled` |
| `stats_sync_network_policy` | `TEXT` | no |  | `wifi_only` par defaut |
| `last_sync_at` | `INTEGER` | yes |  | date de sync |

Rules:
- `online_search_enabled = false` bloque tous les appels backend optionnels initiees par Android pour la recherche, la resolution metadata et l'enrichissement d'images
- `online_search_network_policy` s'applique a `Search`, `Artist`, `Album` et a tout enrichissement metadata lance depuis une surface Android

### `sync_outbox`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | identifiant item |
| `entity_type` | `TEXT` | no | INDEX | `playlist`, `playlist_item`, `track_like`, `snapshot`, `stats`, autre |
| `entity_id` | `TEXT` | no | INDEX | identifiant local |
| `operation_type` | `TEXT` | no |  | `insert`, `update`, `delete`, `archive` |
| `payload_json` | `TEXT` | yes |  | charge utile |
| `status` | `TEXT` | no | INDEX | `pending`, `running`, `failed`, `done` |
| `attempt_count` | `INTEGER` | no |  | tentatives |
| `created_at` | `INTEGER` | no |  | epoch ms |
| `updated_at` | `INTEGER` | no |  | epoch ms |

## Tables explicitement absentes
- aucune table de `priority_queue_items`
- aucune table de pile de navigation
- aucune table de niveau de scroll

## Regles de retention

### Historique des choix ISRC (Room 13)

Migration additive 12→13 : `metadata_transition_state.choice_json TEXT NULL` et
`decided_at INTEGER NULL`. Aucune table ni identité musicale nouvelle. Les états,
ISRC, favoris, occurrences et choix existants sont conservés sans réinterprétation.
Un ancien choix sans snapshot reste présenté comme non mémorisé. Le snapshot
facultatif est décodé de façon tolérante ; un JSON endommagé n'empêche pas la liste.

- toutes les donnees metier durables sont conservees localement
- `recent_searches` est limitee a 10 entrees
- `download_jobs` termines sont purgeables localement apres archivage cloud

## Code Mapping
- `android/app/src/main/java/com/aura/music/data/local/LocalEntities.kt` : entities Room correspondant aux tables ci-dessus
- `android/app/src/main/java/com/aura/music/data/local/AuraDaos.kt` : DAOs Room pour les queries et upserts
- `android/app/src/main/java/com/aura/music/data/local/AuraDatabase.kt` : declaration de la base Room avec liste des entities et des DAOs

## Crédits multi-artistes (Room 10)

La migration additive 9→10 crée `track_artists` (clé titre/artiste, ordre unique par titre, index inverse artiste), ainsi que `metadata_transition_state` et `metadata_transition_runs`. Elle reprend uniquement le principal existant, sans découper un nom composé. Aucun identifiant, fichier, favori, occurrence ou outbox n'est remplacé. Les champs singuliers restent disponibles ; les pages artiste incluent les collaborations avec déduplication par ID. Le retour vers un APK Room 9 exige une correction vers l'avant, pas une désinstallation. Voir [transition multi-artistes](../architecture/multi-artist-transition.md).

## Réparation ciblée des références historiques manquantes

Des bases Room 9 peuvent contenir des pistes dont `primary_artist_id` ou `album_id` désigne une fiche absente. Le nouveau traitement des crédits, qui met à jour la piste entière, expose alors une contrainte étrangère locale. La correction reconstitue uniquement les parents absents, sous la transaction immédiate déjà utilisée par le snapshot, la réconciliation cloud et le rattrapage différé. Elle conserve les IDs existants et choisit les libellés déjà présents sur les pistes, sans découpage de noms ni écrasement d'une fiche existante. Aucun titre, fichier, favori, outbox ou occurrence n'est supprimé. Deux lectures ciblées détectent les références manquantes ; aucune écriture lorsque la base est cohérente. Pas de nouveau schéma, migration distante ou changement d'authentification.


Validation SYNC-PARENTS-001 : le test natif reproduit l'erreur 787 dans `ArtistCreditsPlan.apply` avant correction. Après correction, il vérifie le snapshot, les occurrences répétées, les fichiers locaux, les favoris, les éditions, l'outbox et l'idempotence ; un changement de session annule toute création partielle de parent. Simulation uniquement sur copie privée VPS : 70 violations → 0 par création de 24 fiches artiste et 42 fiches album ; empreintes des titres, liens audio, favoris, playlists/occurrences, outbox, états de transition et snapshot de lecture inchangées, anciennes fiches artiste/album inchangées. 234 tests Android, 12 partagés Desktop et lint sans erreur validés. La base réelle du téléphone n'a pas été modifiée par le diagnostic ; la réparation s'exécutera via l'APK candidat au prochain snapshot ou rattrapage. Room reste en version 10 ; aucune migration distante ni redéploiement backend requis.

## Visibilité de découverte — Room 12

Migration additive 11→12 : `tracks.library_visible INTEGER NOT NULL DEFAULT 1`.
Les ISRC, index non unique et références ajoutés en Room 11 sont conservés. Une
piste masquée reste consultable par ID pour la lecture et les ressources ; les
projections de bibliothèque, artistes/albums et compteurs excluent cette piste.
La réconciliation cloud transporte `library_visible` sans changer les identités.
Favori et ajout à une playlist rendent la piste visible dans la transaction locale
existante avec Outbox. Aucun SQL Supabase nouveau.

## Journal d'écoute réelle — Room 14

La migration 13→14 crée seulement `listening_attempts` et son index propriétaire /
piste. Chaque ligne conserve l'identifiant de tentative et de piste cible, le
propriétaire, les dates, durée connue, temps joué, couverture en pourcentage,
qualification, résultat, pauses/seeks et snapshot JSON typé versionné. Les séquences
monotones protègent les checkpoints des changements d'horloge civile.
Une clôture et ses opérations `sync_outbox` sont atomiques. Les opérations portent
explicitement le propriétaire capturé ; `stats_pending` attend la politique réseau,
puis `pending` conserve l'ordre `rowid ASC`. Les buffers actifs ne sont pas exportés.
Le rattrapage clôt les buffers laissés ouverts sans ajouter de temps d'écoute.
Aucune table de pistes, aucun ISRC ni lien audio n'est modifié. Pas de SQL distant.
Voir [statistiques d'écoute](../architecture/listening-statistics.md).
