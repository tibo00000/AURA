# Postgres Schema

## Imports cloud avec ISRC — SRV-IMPORTED-CATALOGUE-001

Migration `20261212231853_personal_audio_catalogue.sql`, validée sur
PostgreSQL17.12 isolé puis appliquée après accord nominatif « Oui, appliquer,
remplir et activer » (historique distant20261212234040 / `personal_audio_catalogue`).
`user_audio_catalogue_assets` indexe les paires personnelles réellement lisibles :
PK `(user_id,track_id)`, FK propriétaire vers `auth.users`, ISRC obligatoire,
SHA-256, taille positive, disponibilité, date de vérification et métadonnées
personnelles limitées. Les IDs locaux restent personnels, sans FK vers `tracks`.

RLS activée, SELECT authenticated limité à `(SELECT auth.uid())=user_id`, aucune
écriture client/anon ; serveur service_role uniquement pour la RPC
`aura_sync_personal_audio_catalogue(uuid,jsonb,text[],timestamptz)` SECURITY INVOKER.
Lots atomiques bornés, reprise idempotente et refus des vérifications anciennes.
L'indisponibilité constatée ne touche que les lignes du propriétaire concerné.
Le catalogue partagé et les fichiers privés ne sont ni fusionnés ni supprimés.
Remplissage initial contrôlé :1172 assets d'un propriétaire,1050 bibliothèque et
122 découvertes. Test RLS réel : le propriétaire lit1172 lignes, un autre sujet0.
Backend actif (source `86a2ed61`,70 modules), première réconciliation confirmée.

## Catalogue alimenté par les audios — SRV-AUDIO-CATALOGUE-001

Migration appliquée après accord nominatif : `20261212224125_audio_backed_catalogue.sql`
(historique distant20261212230553 / `audio_backed_catalogue`).
`tracks.catalogue_metadata` reçoit les libellés et la pochette projetés depuis
les acquisitions. `tracks.artist_id`, `tracks.album_id` et `albums.artist_id`
acceptent l'inconnu sans générer d'identité à partir d'un libellé.

`audio_catalogue_assets` recense les reçus natifs vérifiés : `storage_key` PK,
`track_id` FK nullable, `storage_track_id`, `audio_sha256`, `size_bytes`,
`available`, `verified_at` et `metadata` pour les libellés des audios à rattacher.
Un index partiel couvre les Tracks disponibles. Table RLS, sans droit client.
RPC serveur `aura_sync_audio_catalogue(jsonb,text[],timestamptz)`, SECURITY INVOKER,
100 lignes au plus par lot, insertions atomiques des identités/liens/assets et
invalidations bornées à un inventaire complet. Une vérification plus ancienne
ne remplace pas un asset plus récent. Aucun fichier ni Track n'est supprimé.

Le remplissage initial a été validé dans PostgreSQL isolé avec les données communes
projetées :175 assets,172 Tracks,101 artistes,45 albums,3 assets à rattacher.
Remplissage de production contrôlé après l'accord utilisateur : mêmes compteurs,
172 liens fournisseur et aucun Track sans asset disponible. RLS et droits serveur
uniquement vérifiés. Worker et GET backend actifs, lecture réelle de172 titres
contrôlée après première activation (source `c0d53d06`,69 modules) puis après
l'extension privée (source `86a2ed61`,70 modules).
Contrat, reprise et éligibilité audio : `docs/architecture/audio-backed-catalogue.md`.

## Alimentation effective du catalogue — contrôle du12 décembre2026

`artists`, `albums`, `tracks` et `track_source_links` existent en production mais
contiennent chacune0 ligne lors du contrôle en lecture seule. Les consultations
actuelles de Deezer produisent des IDs AURA stables et conservent leurs données
dans le cache durable `_catalogue_v1`, sans remplir systématiquement ces tables.
Leur existence ne constitue donc pas un inventaire SQL des audios disponibles.
La disponibilité audio commune provient des reçus `_global_cache/_native_v1` ;
les bibliothèques et découvertes masquées sont personnelles. Détail et compteurs
réels : `docs/architecture/aura-track-inventory.md`. Aucun schéma ni donnée SQL
n'est modifié par ce contrôle.

## ISRC additif sur Track et les cibles de playlist

La migration `20261202212729_track_isrc_and_playlist_metadata.sql` ajoute
`public.tracks.isrc TEXT NULL`, l’index non unique `idx_tracks_isrc` et une
contrainte de format compact normalisé. Les lignes existantes restent inconnues,
sans fusion, suppression ou changement de clé. Le catalogue stateless ne devient
pas un service de persistance systématique.

Le RPC de refresh conserve `source_metadata.isrc` et le code des intentions
d’acquisition de même cible ; il ne transfère pas la cible vers un autre Track
utilisé pour l’audio. Une valeur manquante/invalide ne remplace pas un code connu.
Les contradictions sont listées dans le bilan `isrc_conflicts`. Les helpers purs
`aura_normalize_isrc`, `aura_merge_target_isrc` et `aura_playlist_music_relation`
sont immutables, SECURITY INVOKER, sans accès aux données et non exécutables par
PUBLIC/anon. La fonction de refresh conserve ses droits et son verrou propriétaire.

Le prédicat musical utilise les codes valides égaux/différents, signale une
contradiction avec une référence identique et reprend titre/artiste lorsque les
codes manquent. Les exclusions exactes et distinctions/liaisons utilisateur
conservent leur priorité. Les identifiants techniques ne changent pas.

La migration vérifie la définition du RPC avant remplacement. Elle est préparée
et testée localement ; son application distante exige un accord nominatif distinct.


## Dates d'ajout des playlists source
`playlist_items.source_metadata.source_added_at` conserve une date source connue,
séparée de `added_at` qui reste l'ajout à Aura. La fonction transactionnelle
`aura_commit_playlist_refresh` complète les occurrences exactes déjà importées et
retourne `source_added_at_by_item` dans le bilan conservé et synchronisé. Aucun
changement de table, d'ordre, d'identité audio ou de règle d'appartenance n'est requis.
Migration : `20261201141129_playlist_source_added_dates.sql`.

## Confirmation d'une copie déjà associée

La migration `20261119005133_playlist_confirmed_occurrence_reuse.sql` remplace
uniquement `aura_commit_playlist_refresh`. Sous le verrou existant de la playlist,
une réutilisation explicitement confirmée d'une occurrence déjà associée crée
une autre occurrence du même `track_id`, à la fin, avec la nouvelle référence.
La première occurrence, ses métadonnées, son ordre et les exclusions restent
intacts. La détection d'identité audio ambiguë conserve son refus d'acquisition
automatique. Aucun lien n'est inféré à partir du titre/artiste. Ni table ni
permission ni migration Room ne sont modifiées. La suppression manuelle et
l'idempotence gardent la priorité sur une confirmation concurrente.


## Objectif
Definir le schema detaille de `Supabase/Postgres` pour les donnees transactionnelles et synchronisables d'AURA.

## Relation avec le schema local
- Voir `docs/android/room-schema.md` pour le schema `Room`.
- Le cloud ne reproduit pas les tables purement locales ou l'etat UI.

## Principes generaux
- Postgres stocke les donnees durables synchronisables.
- `MediaStore` n'est pas replique tel quel dans le cloud.
- L'etat purement UI n'est pas synchronise.
- Les `download_jobs` termines peuvent etre archives cote cloud meme s'ils sont purges du telephone.
- Les statistiques sont synchronisees en Wi-Fi uniquement.

## Strategie d'identite canonique
- `profiles.id` reste un `UUID` car il suit l'identite d'authentification.
- Toutes les autres entites AURA exposees ou synchronisees utilisent des identifiants `TEXT` opaques.
- Les entites de catalogue online server-authoritative (`artists`, `albums`, `tracks`) recoivent des IDs backend et ne reutilisent pas les IDs locaux derives de `MediaStore`.
- Les identifiants locaux Android comme `track:local:*`, `artist:*` ou `album:*` ne deviennent pas des PK cloud du catalogue online.
- La correspondance local <-> online passe par les tables de mapping et par le matching de metadonnees, pas par un partage force de PK.
- Les entites user-scoped synchronisables (`playlists`, `playlist_items`, `history_items`, `listening_sessions`, `playback_events`, `download_jobs`) peuvent conserver un ID texte opaque deja genere cote client ou cote serveur.

## Acces au catalogue server-authoritative

- `artists`, `albums`, `tracks` et `track_source_links` ont RLS active.
- Aucun role client (`anon`, `authenticated`) ne recoit de privilege direct sur ces tables et aucune politique RLS publique n'est definie.
- Le catalogue reste accessible aux clients uniquement par les endpoints FastAPI. Le backend utilise sa cle `service_role` exclusivement cote serveur pour les traitements de catalogue.
- Toute evolution du schema Supabase est ajoutee dans `supabase/migrations/` sous forme de fichier SQL horodate. Son application distante est soumise a une autorisation explicite puis a une requete de controle.

## Tables

### Isolation des données personnelles — SEC-002

**Appliqué en production le2026-10-18 après autorisation nominative** :
`supabase/migrations/20261017200822_secure_user_data_isolation.sql`.
Historique Supabase `20261018203759 / secure_user_data_isolation`, wrapper d'intégrité et
postcheck conformes ; exécution dans `docs/ops/security-lot2-deployment.md`.
Architecture, matrice et limites : `docs/server/security-lot2-isolation.md`.

- Les routes privées REST/sync utilisent un client lié au JWT vérifié ; `authenticated`
  reçoit les droits CRUD avec RLS propriétaire et garde restrictive, `anon` aucun droit.
- `playlist_items` est autorisée par sa playlist possédée ; événements et historique
  vérifient également la session propriétaire. Les FK composites ci-dessous protègent
  aussi les écritures serveur privilégiées.
- `download_jobs` demeure serveur uniquement. `user_track_stats` et `recent_searches`,
  lorsqu'elles existent, ne sont accessibles directement qu'en lecture propriétaire.
- Le catalogue conserve ses privilèges serveur. Les anciens `FOR ALL USING` ne sont pas
  considérés dépourvus de contrôle INSERT : PostgreSQL réutilise USING comme WITH CHECK
  en l'absence de clause explicite. Le problème confirmé était son contournement par service_role.

### `profiles`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `UUID` | no | PK | meme identifiant que l'utilisateur auth si auth active |
| `display_name` | `TEXT` | yes |  | nom utilisateur |
| `avatar_uri` | `TEXT` | yes |  | avatar |
| `created_at` | `TIMESTAMPTZ` | no |  | creation |
| `updated_at` | `TIMESTAMPTZ` | no |  | maj |

### `user_settings`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `user_id` | `UUID` | no | PK FK -> `profiles.id` | utilisateur |
| `sync_enabled` | `BOOLEAN` | no |  | sync active |
| `online_search_enabled` | `BOOLEAN` | no |  | recherche online |
| `online_search_network_policy` | `TEXT` | no |  | `wifi_only`, `any_network`, `disabled` |
| `stats_sync_network_policy` | `TEXT` | no |  | `wifi_only` |
| `updated_at` | `TIMESTAMPTZ` | no |  | maj |

### `artists`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | id AURA opaque |
| `name` | `TEXT` | no | INDEX | nom |
| `normalized_name` | `TEXT` | no | INDEX | recherche |
| `picture_uri` | `TEXT` | yes |  | image |
| `summary` | `TEXT` | yes |  | resume |
| `created_at` | `TIMESTAMPTZ` | no |  | creation |
| `updated_at` | `TIMESTAMPTZ` | no |  | maj |

### `albums`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | id AURA opaque |
| `primary_artist_id` | `TEXT` | yes | FK -> `artists.id` | artiste principal |
| `title` | `TEXT` | no | INDEX | titre |
| `normalized_title` | `TEXT` | no | INDEX | recherche |
| `cover_uri` | `TEXT` | yes |  | cover |
| `release_date` | `DATE` | yes |  | date ou annee connue |
| `track_count` | `INTEGER` | yes |  | nombre de pistes |
| `created_at` | `TIMESTAMPTZ` | no |  | creation |
| `updated_at` | `TIMESTAMPTZ` | no |  | maj |

### `tracks`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | id AURA opaque |
| `primary_artist_id` | `TEXT` | yes | FK -> `artists.id` | artiste principal |
| `album_id` | `TEXT` | yes | FK -> `albums.id` | album principal |
| `title` | `TEXT` | no | INDEX | titre |
| `normalized_title` | `TEXT` | no | INDEX | recherche |
| `display_artist_name` | `TEXT` | no |  | affichage |
| `display_album_title` | `TEXT` | yes |  | affichage |
| `duration_ms` | `INTEGER` | yes |  | duree |
| `cover_uri` | `TEXT` | yes |  | cover |
| `is_explicit` | `BOOLEAN` | yes |  | explicite |
| `popularity` | `INTEGER` | yes |  | score metadata |
| `genres_json` | `JSONB` | yes |  | liste de genres |
| `created_at` | `TIMESTAMPTZ` | no |  | creation |
| `updated_at` | `TIMESTAMPTZ` | no |  | maj |

### `track_source_links`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | id mapping opaque |
| `track_id` | `TEXT` | no | FK -> `tracks.id` | piste AURA |
| `usage_type` | `TEXT` | no | INDEX | `search`, `stream`, `download`, `metadata` |
| `provider_name` | `TEXT` | no | INDEX | nom provider |
| `provider_track_id` | `TEXT` | no |  | id piste externe |
| `provider_album_id` | `TEXT` | yes |  | id album externe |
| `provider_artist_id` | `TEXT` | yes |  | id artiste externe |
| `match_score` | `NUMERIC` | yes |  | score |
| `is_active_for_usage` | `BOOLEAN` | no |  | actif |
| `metadata_json` | `JSONB` | yes |  | payload source |
| `created_at` | `TIMESTAMPTZ` | no |  | creation |
| `updated_at` | `TIMESTAMPTZ` | no |  | maj |

Constraints:
- `UNIQUE(track_id, usage_type, provider_name, provider_track_id)`

### `playlists`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | playlist |
| `user_id` | `UUID` | no | FK -> `profiles.id` | proprietaire |
| `name` | `TEXT` | no | INDEX | nom |
| `cover_uri` | `TEXT` | yes |  | cover |
| `is_pinned` | `BOOLEAN` | no |  | epingle |
| `created_at` | `TIMESTAMPTZ` | no |  | creation |
| `updated_at` | `TIMESTAMPTZ` | no |  | maj |

### `playlist_items`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | item |
| `playlist_id` | `TEXT` | no | FK -> `playlists.id` | playlist |
| `track_id` | `TEXT` | no | FK -> `tracks.id` | piste |
| `position` | `INTEGER` | no | INDEX | ordre |
| `added_at` | `TIMESTAMPTZ` | no |  | date ajout |
| `added_from_context_type` | `TEXT` | yes |  | contexte |
| `added_from_context_id` | `TEXT` | yes |  | contexte |

Constraints:
- `UNIQUE(playlist_id, position) DEFERRABLE INITIALLY IMMEDIATE` après SEC-002.
- La RPC `aura_mutate_playlist_items` est `SECURITY INVOKER`, verrouille la playlist
  possédée, valide tous les IDs puis insère/supprime/réordonne dans une transaction.
  La contrainte est rétablie avant retour ; une collision annule tous les déplacements.
  Plusieurs occurrences d'une même piste restent autorisées.
- SEC-002.2 ajoute `rest_insert` (sans décalage), `rest_delete_track` (toutes les occurrences,
  sans compaction) et `rest_patch` (métadonnées, null ignoré). Mutation et touch du parent
  partagent le verrou propriétaire et la transaction. Les actions REST et items batch calculent
  `greatest(clock_timestamp(), parent.updated_at + interval '1 microsecond')` après verrou.
  Une erreur SQL du touch annule aussi les écritures enfants. Migration et backend actifs en
  production depuis SEC-002.4-RUN ; preuves dans `docs/ops/security-lot2-deployment.md`.

### `likes`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `user_id` | `UUID` | no | PK FK -> `profiles.id` | utilisateur |
| `track_id` | `TEXT` | no | PK FK -> `tracks.id` | piste |
| `liked_at` | `TIMESTAMPTZ` | no |  | date |
| `source_context_type` | `TEXT` | yes |  | contexte |
| `source_context_id` | `TEXT` | yes |  | contexte |

### `playback_snapshots`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `user_id` | `UUID` | no | PK FK -> `profiles.id` | utilisateur |
| `current_track_id` | `TEXT` | yes | FK -> `tracks.id` | piste courante |
| `playback_context_type` | `TEXT` | yes |  | contexte |
| `playback_context_id` | `TEXT` | yes |  | id contexte |
| `playback_context_index` | `INTEGER` | yes |  | position |
| `position_ms` | `INTEGER` | no |  | progression |
| `shuffle_enabled` | `BOOLEAN` | no |  | shuffle |
| `repeat_mode` | `TEXT` | no |  | repeat |
| `updated_at` | `TIMESTAMPTZ` | no |  | maj |

### `history_items`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | item historique |
| `user_id` | `UUID` | no | FK -> `profiles.id` | utilisateur |
| `track_id` | `TEXT` | no | FK -> `tracks.id` | piste |
| `listening_session_id` | `TEXT` | yes | FK -> `listening_sessions.id` | session |
| `played_at` | `TIMESTAMPTZ` | no | INDEX | date |
| `completion_percent` | `NUMERIC` | yes |  | completion |
| `was_skipped` | `BOOLEAN` | no |  | skip |
| `source_context_type` | `TEXT` | yes |  | contexte |
| `source_context_id` | `TEXT` | yes |  | contexte |

Après SEC-002, `history_items(user_id,listening_session_id)` référence
`listening_sessions(user_id,id)`. Session facultative ; sa suppression met uniquement
`listening_session_id` à NULL et conserve le propriétaire/historique (PostgreSQL >=15).

### `download_jobs`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | job |
| `user_id` | `UUID` | no | FK -> `profiles.id` | utilisateur |
| `track_id` | `TEXT` | no | FK -> `tracks.id` | piste |
| `provider_name` | `TEXT` | no |  | source |
| `status` | `TEXT` | no | INDEX | etat |
| `progress_percent` | `NUMERIC` | yes |  | progression |
| `error_code` | `TEXT` | yes |  | code |
| `error_message` | `TEXT` | yes |  | message |
| `attempt_count` | `INTEGER` | no |  | tentatives |
| `created_at` | `TIMESTAMPTZ` | no |  | creation |
| `updated_at` | `TIMESTAMPTZ` | no |  | maj |
| `archived_at` | `TIMESTAMPTZ` | yes |  | archive |

### `listening_sessions`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | session |
| `user_id` | `UUID` | no | FK -> `profiles.id` | utilisateur |
| `started_at` | `TIMESTAMPTZ` | no | INDEX | debut |
| `ended_at` | `TIMESTAMPTZ` | yes |  | fin |
| `source_type` | `TEXT` | yes |  | contexte |
| `source_id` | `TEXT` | yes |  | contexte |
| `device_type` | `TEXT` | yes |  | mobile, autre |
| `network_type` | `TEXT` | yes |  | offline, wifi, cellular |
| `total_listening_ms` | `INTEGER` | no |  | temps |

### `playback_events`

Après SEC-002 : `listening_sessions` porte aussi `UNIQUE(user_id,id)` et
`playback_events(user_id,session_id)` la référence avec `ON DELETE CASCADE`.
Une session étrangère ne peut pas recevoir les événements du compte courant.

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | evenement |
| `session_id` | `TEXT` | no | FK -> `listening_sessions.id` | session |
| `user_id` | `UUID` | no | FK -> `profiles.id` | utilisateur |
| `track_id` | `TEXT` | no | FK -> `tracks.id` | piste |
| `event_type` | `TEXT` | no | INDEX | `play`, `pause`, `resume`, `seek`, `complete`, `skip`, `like` |
| `occurred_at` | `TIMESTAMPTZ` | no | INDEX | date |
| `position_start_ms` | `INTEGER` | yes |  | position debut |
| `position_end_ms` | `INTEGER` | yes |  | position fin |
| `completion_percent` | `NUMERIC` | yes |  | completion |
| `skip_reason` | `TEXT` | yes |  | `manual`, `next`, `error`, `autoplay` |
| `liked_during_playback` | `BOOLEAN` | no |  | booleen |

### `user_track_stats`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | agregat |
| `user_id` | `UUID` | no | FK -> `profiles.id` | utilisateur |
| `track_id` | `TEXT` | no | FK -> `tracks.id` | piste |
| `period_type` | `TEXT` | no | INDEX | `day`, `week`, `month`, `all_time` |
| `period_start` | `DATE` | no | INDEX | debut de periode |
| `play_count` | `INTEGER` | no |  | lectures |
| `skip_count` | `INTEGER` | no |  | skips |
| `complete_play_count` | `INTEGER` | no |  | completes |
| `last_played_at` | `TIMESTAMPTZ` | yes |  | derniere ecoute |
| `total_listening_ms` | `INTEGER` | no |  | temps |
| `average_completion_percent` | `NUMERIC` | yes |  | moyenne |
| `queue_add_count` | `INTEGER` | no |  | ajouts queue |
| `playlist_add_count` | `INTEGER` | no |  | ajouts playlist |
| `is_liked` | `BOOLEAN` | no |  | etat derive |

Constraints:
- `UNIQUE(user_id, track_id, period_type, period_start)`

### `recent_searches`

| Column | Type | Null | Key | Notes |
|---|---|---|---|---|
| `id` | `TEXT` | no | PK | recherche |
| `user_id` | `UUID` | no | FK -> `profiles.id` | utilisateur |
| `query` | `TEXT` | no |  | requete |
| `searched_at` | `TIMESTAMPTZ` | no | INDEX | date |

Retention:
- optionnelle
- borne glissante de 10 recherches si active

### `processed_operations` et `processed_batches`

Après SEC-002, PK respectives `(user_id,operation_id)` et `(user_id,batch_id)` ; IDs
opaques conservés, dates `processed_at` conservées. Les conflits d'upsert ciblent la même
clé composite avec `ignore_duplicates`. A et B peuvent réutiliser le même ID de marqueur
sans interférence. Aucune suppression de marqueur existant n'est prévue.

## Tables explicitement absentes
- aucune replication brute de `MediaStore`
- aucune table de pile de navigation
- aucune table de niveau de scroll
- aucune table de `priority_queue_items`

## Politique de sync
- tout le durable est synchronisable
- les statistiques et leurs evenements ne montent que si le reseau autorise la sync en Wi-Fi
- les jobs termines peuvent etre archives en cloud puis purges localement

## Transition multi-artistes

`20261119161443_multi_artist_credits_and_existing_copy_reuse.sql` ajoute `tracks.artists` JSONB (tableau) et reprend le principal connu. Elle remplace la RPC d'actualisation en conservant signature, RLS, auth.uid() et droits. Les nouvelles métadonnées restent aussi dans `playlist_items.source_metadata` et les intentions persistantes existantes. Les crédits de fichiers privés restent dans leurs métadonnées personnelles, sans réécriture du catalogue public depuis les fichiers utilisateur.

Migration complémentaire `20261119171920_playlist_legacy_audio_identity_reuse.sql` : accepte les identifiants audio historiques `track_…` lors de la réutilisation explicite ; précondition sur l’empreinte de la fonction, propriété, RLS et exclusions conservées. Appliquée avec autorisation générale explicite (historique distant `20261119172246`).

## Application ISRC en production — 4 décembre 2026

Après accord nominatif « Oui, appliquer à AURA production », le fichier
20261202212729_track_isrc_and_playlist_metadata.sql (SHA-256
d9351a338b615f49de04253a1b5e12c3ef883687dfc1d08c70723a63ff1e5811)
est appliqué au projet AURA sous 20261204122547/track_isrc_and_playlist_metadata.
Précondition de fonction b6e5b9c5a49704b2ea7e1d6f94b4ca58 confirmée avant écriture.
Contrôles : tracks.isrc nullable, idx_tracks_isrc non unique, contrainte de format
validée, RLS tracks/playlist_items conservée, refresh inaccessible à anon et
autorisé à authenticated. Normalisation et conservation en conflit vérifiées
sans écriture de données utilisateur ; le canal REST backend voit la colonne.
Aucun enrichissement global SQL, aucune fusion, suppression ou migration L5.

## Horodatage des acquisitions cloud

Migration locale préparée `20261213132426_cloud_acquisition_recency.sql` :
`user_audio_catalogue_assets.cloud_acquired_at` nullable et index partiel
`(user_id, cloud_acquired_at DESC, track_id)` sur les audios disponibles et datés.
ISRC devient nullable pour indexer aussi l’audio acquis non identifié ; le CHECK
ISRC et la route `/imports` identifiée sont conservés. La RPC de synchronisation
transmet la date prouvée du sidecar personnel et conserve son contrôle de fraîcheur
et l’atomicité par lot. Aucune date de migration ne remplit les anciens fichiers.
RLS propriétaire, interdiction d’écriture client, SECURITY INVOKER et exécution
service_role restent identiques. Accord nominatif reçu « Oui, appliquer et activer pour le test » ; migration appliquée à AURA production sous `20261213135319/cloud_acquisition_recency`. Colonne, nullabilité, index, RLS et privilèges contrôlés conformes.
