# Android Local Persistence

## Contrôle des anciens choix ISRC

Le registre existant `metadata_transition_state` version 4 mémorise uniquement
le contrôle catalogue des décisions résolues version 3 : `pending`, `same_title`,
`different_title`, `unidentified`, `needs_review` ou `unavailable`. `choice_json`
contient le résultat catalogue ; il ne remplace jamais le choix original version
3. La date correspond au dernier contrôle. Aucun nouveau schéma ni nouvelle
campagne d'attribution ; Room 13 et migration additive 12→13 du correctif revue
restent inchangés. Le filtre des titres différents s'applique à tout l'historique,
avant la limite d'affichage de 100. Une correction explicite actualise le contrôle
dans la même transaction locale. Les vérifications sont des lectures réseau,
sans mutation synchronisée ni nouvelle entrée d'outbox.
Accès permanent : Paramètres → Bibliothèque locale & Données → Vérifier les ISRC
→ Déjà traités → Titres différents, y compris après fermeture de la bannière.

## Objectif
Definir quelles donnees sont observees via `MediaStore`, lesquelles sont persistes dans `Room`, et quelles donnees doivent survivre a un redemarrage de l'application.

## Reference de schema
- Voir `docs/android/room-schema.md` pour les tables detaillees, les colonnes, PK, FK et contraintes.

## Regle de separation
- `MediaStore` est la source de verite des fichiers audio reels presents sur l'appareil.
- `Room` est la source de verite de l'etat applicatif AURA.
- Une meme piste peut avoir des informations venant des deux couches sans que l'une remplace l'autre.
- L'etat purement UI, comme la pile d'ecrans de navigation ou le niveau de scroll d'une liste, ne fait pas partie de ce modele de persistance metier.

## Comment fonctionne MediaStore
- `MediaStore` est l'index systeme Android des medias presents sur l'appareil.
- L'application le lit pour decouvrir les fichiers audio existants.
- Il expose des informations comme l'URI systeme, la duree, le titre, l'album, l'artiste et des metadonnees de base.
- Il ne remplace pas une base applicative, car il ne porte pas l'etat metier propre a AURA.

## Comment fonctionne Room
- `Room` est une couche de persistance locale au-dessus de SQLite.
- L'application y stocke ses objets metier, ses etats utilisateur et ses donnees de reprise.
- `Room` est la bonne couche pour les playlists, les likes, l'etat du player, les jobs et les statistiques d'ecoute.

## Donnees qui doivent vivre dans MediaStore
- presence physique d'un fichier audio local
- URI systeme du fichier
- duree technique du fichier
- titre, album et artiste tels qu'exposes par le systeme
- informations techniques de base utiles a l'import local

## Donnees qui doivent vivre dans Room
- identifiant canonique AURA d'une piste
- relation entre une piste AURA et une entree MediaStore
- relation entre une entite locale `Artist` ou `Album` et une resolution backend si elle existe
- playlists et ordre des pistes
- likes et preferes utilisateur
- contexte de lecture, queue prioritaire et snapshot de reprise
- jobs de telechargement
- historique recent
- recherches recentes
- statistiques d'ecoute
- mappings provider et metadonnees enrichies

## ISRC cible et synchronisation
- `tracks.isrc` est facultatif, normalisé et indexé sans unicité (Room v11, migration additive 10→11).
- Les réponses fournisseurs déjà lues, les imports, les actions catalogue, les fichiers cloud et les jobs alimentent cette valeur. Les mappers conservent une valeur connue lorsque le champ est omis, nul, invalide ou contradictoire.
- `playlist_items.source_isrc` désigne la cible de l’occurrence. Un snapshot ne peut compléter `tracks.isrc` que si la référence fournisseur exacte de la cible désigne ce Track, alias techniques existants compris. Le Track audio d’une liaison différente ne reçoit jamais ce code.
- Le remplacement audio transmet l’ISRC cible conservé, y compris inconnu ; ni les tags du nouveau fichier ni le candidat YouTube ne redéfinissent la cible.
- Les transactions Room/outbox, identifiants, favoris par trackId et occurrences restent inchangés. Les conflits de transition utilisent `needs_review` et n’appliquent pas les métadonnées contradictoires.
- Aucun GET fournisseur supplémentaire par morceau, aucune nouvelle révision de transition et aucun backfill au démarrage : l’enrichissement des inconnus relève de L5. Les scans locaux conservent le code déjà stocké.
- Voir le [contrat commun ISRC](../architecture/isrc-track-contract.md) et les fixtures `contracts/fixtures/isrc.json`.

## Persistance des images et metadonnees enrichies
- `tracks.cover_uri`, `albums.cover_uri` et `artists.picture_uri` stockent les meilleures URIs connues, locales ou distantes
- une image resolue via backend ou provider doit etre ecrite dans `Room` pour etre reutilisable hors cycle de rendu
- les colonnes d'origine et de date d'enrichissement servent a eviter des tentatives reseau inutiles
- l'absence d'image ne doit pas empecher l'ouverture d'un detail local
- un enrichissement distant ne doit jamais ecraser une image locale de meilleure qualite sans regle explicite

## Gouvernance reseau des enrichissements
- les enrichissements metadata et images declenches depuis Android sont soumis aux reglages `online_search_enabled` et `online_search_network_policy`
- les suggestions de saisie et les recherches purement locales restent offline-only
- les enrichissements doivent etre deduplices et limites aux entites visibles ou explicitement ouvertes

## Principe de retention locale
- Par defaut, les donnees metier et utilisateur doivent etre conservees.
- Les exceptions explicites sont `recent_searches` et `download_jobs` termines.
- `recent_searches` suit une retention bornee et glissante.
- `download_jobs` termines peuvent etre archives cote cloud puis supprimes du telephone apres retention locale.

## Tables Room principales

### `tracks`
- `created_at` sert au tri d'ajout de la bibliothèque, jamais au tri des dernières
  modifications. Pour les pistes cloud, Android utilise `uploaded_at` fourni par
  le serveur lorsqu'il précède la date locale, et corrige ainsi les anciennes
  dates de réconciliation. La plus ancienne date connue est conservée pour qu'un
  nouvel upload des mêmes tags ne remonte pas le titre. Une date absente ou
  invalide conserve la valeur locale ; les
  pistes locales gardent leur date d'import. Métadonnées, crédits et pochettes
  ne changent pas cette chronologie. Un simple cache hors ligne n'est pas un
  nouvel ajout d'un morceau déjà présent dans la bibliothèque cloud.
- role : representation canonique locale d'une piste dans AURA
- champs principaux :
  - `id`
  - `title`
  - `artist_name`
  - `album_title`
  - `duration_ms`
  - `cover_uri`
  - `canonical_audio_source_type`
  - `is_liked`
  - `is_downloaded_by_aura`
  - `created_at`
  - `updated_at`

### `track_media_links`
- role : lien entre une piste AURA et une entree observee dans `MediaStore`
- champs principaux :
  - `id`
  - `track_id`
  - `media_store_id`
  - `content_uri`
  - `file_size_bytes`
  - `mime_type`
  - `date_modified`
  - `availability_status`

### `track_source_links`
- role : lien entre une piste AURA et ses sources online par usage
- champs principaux :
  - `id`
  - `track_id`
  - `provider_name`
  - `provider_track_id`
  - `provider_album_id`
  - `provider_artist_id`
  - `provider_match_score`
  - `is_primary_mapping`

### `artist_source_links`
- role : lien entre un artiste local et une resolution backend ou provider
- champs principaux :
  - `id`
  - `artist_id`
  - `usage_type`
  - `provider_name`
  - `provider_artist_id`
  - `match_score`
  - `metadata_json`

### `album_source_links`
- role : lien entre un album local et une resolution backend ou provider
- champs principaux :
  - `id`
  - `album_id`
  - `usage_type`
  - `provider_name`
  - `provider_album_id`
  - `provider_artist_id`
  - `match_score`
  - `metadata_json`

### `artists`
- role : entite artiste locale enrichie
- champs principaux :
  - `id`
  - `name`
  - `picture_uri`
  - `summary`
  - `created_at`
  - `updated_at`

### `albums`
- role : entite album locale enrichie
- champs principaux :
  - `id`
  - `title`
  - `artist_id`
  - `cover_uri`
  - `release_date`
  - `track_count`
  - `created_at`
  - `updated_at`

### `user_settings`
- role : preferences normatives de reseau et de sync pour les appels Android
- champs principaux :
  - `online_search_enabled`
  - `online_search_network_policy`
  - `stats_sync_network_policy`

### `playlists`
- role : playlist utilisateur
- champs principaux :
  - `id`
  - `name`
  - `cover_uri`
  - `is_pinned`
  - `created_at`
  - `updated_at`

### `playlist_items`
- role : ordre des pistes dans une playlist
- champs principaux :
  - `id`
  - `playlist_id`
  - `track_id`
  - `position`
  - `added_at`

### `playback_snapshots`
- role : reprise de lecture locale
- champs principaux :
  - `id`
  - `current_track_id`
  - `playback_context_type`
  - `playback_context_id`
  - `playback_context_index`
  - `position_ms`
  - `shuffle_enabled`
  - `repeat_mode`
  - `updated_at`

### `history_items`
- role : historique recent de lecture
- champs principaux :
  - `id`
  - `snapshot_id`
  - `track_id`
  - `played_at`
  - `completion_percent`

### `download_jobs`
- role : suivi local des jobs de telechargement
- champs principaux :
  - `id`
  - `track_id`
  - `provider_name`
  - `status`
  - `progress_percent`
  - `error_code`
  - `error_message`
  - `created_at`
  - `updated_at`
- retention :
  - conserver les jobs actifs localement
  - conserver temporairement les jobs termines localement
  - autoriser une purge locale apres archivage cloud ou apres expiration de la retention locale

### `recent_searches`
- role : requetes recentes et suggestions locales
- champs principaux :
  - `id`
  - `query`
  - `searched_at`
- retention :
  - liste glissante limitee a 10 recherches

### `listening_sessions`
- role : session d'ecoute utilisateur
- champs principaux :
  - `id`
  - `started_at`
  - `ended_at`
  - `source_type`
  - `source_id`
  - `network_type`
  - `total_listening_ms`

### `playback_events`
- role : evenements fins de lecture et de skip
- champs principaux :
  - `id`
  - `session_id`
  - `track_id`
  - `event_type`
  - `position_start_ms`
  - `position_end_ms`
  - `completion_percent`
  - `skip_reason`
  - `liked_during_playback`
  - `created_at`

### `user_track_stats`
- role : agregats locaux par piste
- champs principaux :
  - `track_id`
  - `play_count`
  - `skip_count`
  - `complete_play_count`
  - `last_played_at`
  - `total_listening_ms`
  - `average_completion_percent`

### `user_settings`
- role : preferences applicatives locales
- champs principaux :
  - `id`
  - `sync_enabled`
  - `online_search_enabled`
  - `online_search_network_policy`
  - `stats_sync_network_policy`
  - `last_sync_at`

### `sync_outbox`
- role : operations locales en attente de synchronisation cloud
- champs principaux :
  - `id`
  - `entity_type`
  - `entity_id`
  - `operation_type`
  - `payload_json`
  - `status`
  - `attempt_count`
  - `created_at`
  - `updated_at`

## Donnees a faire survivre a un redemarrage
- playlists
- likes
- playback snapshot
- historique recent
- jobs
- recherches recentes
- statistiques d'ecoute
- settings
- mappings provider et metadonnees enrichies

## Donnees purement reconstituables
- index brut MediaStore, relu depuis le systeme
- suggestions online temporaires
- details de recherche online non valides par l'utilisateur
- etat purement UI de navigation
- pile d'ecrans precedente
- niveau de scroll si aucune exigence explicite de restauration forte n'est retenue
- `priority queue`

## Statistiques d'ecoute recommandees
- nombre d'ecoutes par piste
- nombre de skips par piste
- pourcentage moyen de completion
- temps d'ecoute cumule par piste
- derniere date d'ecoute
- nombre de likes
- sessions d'ecoute
- temps d'ecoute par session
- source de lecture la plus frequente
- nombre d'ajouts a la queue
- nombre d'ajouts en playlist
- nombre d'ecoutes completes
- nombre d'ecoutes abandonnees tres tot
- repartition par contexte source comme playlist, album ou recherche
- repartition par type de reseau si utile a l'analyse produit

## Filtrage MediaStore

La query MediaStore applique deux filtres :
- `IS_MUSIC != 0` : exclut les sonneries, alarmes et notifications systeme
- `DURATION >= 30000` : exclut les fichiers audio courts (vocaux WhatsApp, sons de notification) inferieurs a 30 secondes

Aucune limite arbitraire n'est appliquee au nombre de fichiers retournes.

## Sanitisation des Noms de Fichiers Locaux (Colon-to-Semicolon)

Pour les fichiers stockés physiquement en local (audios MP3 et pochettes d'albums JPG), un schéma de sanitisation strict est appliqué pour résoudre deux limitations techniques :
1. **Contraintes de Systèmes de Fichiers (ex: Windows)** : Les deux-points (`:`) sont des caractères interdits sous Windows pour les noms de fichiers.
2. **Bug de Résolution de Protocole URI sur Android** : L'analyseur `MediaMetadataRetriever` d'Android interprète le caractère `:` dans un chemin de fichier comme le préfixe d'un schéma de protocole réseau, causant des échecs d'analyse de métadonnées locales.

### Règle de Transformation
- Lors de l'écriture physique d'un fichier audio ou d'une couverture, les deux-points (`:`) présents dans l'identifiant unique (ex: ID Deezer ou YTM) sont remplacés par des points-virgules (`;`).
- *Exemple* : L'ID de piste `track:deezer:12345` est écrit localement sous le nom `track;deezer;12345.mp3`.
- Lors du scan local ou de l'indexation de la bibliothèque, le scanner effectue la conversion inverse (`replace(';', ':')`) afin de reconstruire l'ID Room exact et de maintenir la cohérence référentielle avec les identifiants distants.

## Code Mapping
- `android/app/src/main/java/com/aura/music/data/local/LocalEntities.kt` : entities Room pour toutes les tables (tracks, artists, albums, playlists, snapshots, settings, etc.)
- `android/app/src/main/java/com/aura/music/data/local/AuraDaos.kt` : DAOs Room pour les operations de base
- `android/app/src/main/java/com/aura/music/data/local/AuraDatabase.kt` : singleton Room database, version 1
- `android/app/src/main/java/com/aura/music/data/media/MediaStoreAudioDataSource.kt` : lecture des medias locaux via MediaStore, filtre duree >= 30s
- `android/app/src/main/java/com/aura/music/data/repository/LocalLibraryRepository.kt` : orchestration locale Room + MediaStore, import, recherche, playlists, snapshot, generation d'ID

## Synchronisation Fichiers Cloud

- Les fichiers personnels uploadés par l'utilisateur sont indexés sur le serveur cloud.
- `CloudFileRepository` est le point d'entrée pour interroger cet index (`/me/sync/files`) et gérer l'upload/téléchargement.
- **État cloud_only** : Une piste est considérée comme présente uniquement sur le cloud si :
  - Elle est présente dans la liste des fichiers cloud synchronisés (`syncedTrackIds`).
  - Son `contentUri` local dans `track_media_links` (ou la table locale) est nul ou vide.
- **Processus d'Upload** :
  1. Récupération du `contentUri` local (ex: `content://media/external/audio/media/...`).
  2. Ouverture du flux via `ContentResolver`.
  3. Envoi multipart via Ktor client à `POST /me/sync/files/{track_id}`.
  4. Mise à jour de l'index des fichiers synchronisés localement.
- **Processus de Récupération (Download)** :
  1. Téléchargement du flux binaire via `GET /me/sync/files/{track_id}`.
  2. Écriture du fichier dans le répertoire privé de l'application : `context.filesDir/downloads/{trackId}.mp3`.
  3. Insertion ou mise à jour de `track_media_links` avec le chemin du fichier local.
  4. Modification du type de source `canonicalAudioSourceType` en `downloaded`.

Une éviction du cache de streaming Media3 ne peut jamais effacer ce fichier privé. La suppression
d'un téléchargement hors-ligne suit exclusivement un flux explicite de gestion du stockage, puis
met à jour son lien Room de façon cohérente.

Un changement manuel explicite de version audio peut remplacer cette copie par
le résultat validé du dernier job manuel, sans supprimer au préalable l'ancienne
copie ni toucher au fichier MediaStore d'origine. Le transfert s'effectue hors
garde ; publication atomique et mise à jour du lien sont coordonnées sous garde
de piste et transaction immédiate. Favoris et métadonnées sont préservés. Un
marqueur local compte/job/révision empêche de rejouer un résultat déjà appliqué ;
les anciens jobs manuels d'une piste ne remplacent jamais le choix plus récent.

### Coordination des fichiers privés

La garde par piste précède la transaction Room ; aucune attente réseau ne doit
garder cette garde. Finalisation, réparation, scan et purge utilisent la même
coordination. Le snapshot disque initial ne suffit jamais à déclarer un fichier
privé absent : la décision est revalidée sous garde. Une purge tardive compare
l'URI et la génération `last_scanned_at` du lien réellement observé. Une réparation
incrémente cette génération, même à horloge identique. Un fichier local valide
est réassocié avant tout transfert réseau. Les purges automatiques ne suppriment
pas les octets audio ; les favoris, préférences et caches restent préservés.
Un scan MediaStore incomplet interdit toute purge de ce scan, y compris celle
d'un lien vers un fichier privé apparemment absent.

L'écran favoris observe le Flow Room existant ; l'option automatique persistée
est distincte de l'état des transferts. Une réassociation locale n'est pas
présentée comme un nouveau téléchargement réseau. Aucun changement de schéma
Room ni de contrat backend n'est nécessaire.

## Édition des Métadonnées & Protection Anti-Écrasement

- **Continuité 3 Couches** : Toute modification de métadonnées (`updateTrackMetadata`) met à jour simultanément la base Room (`TrackEntity`, `ArtistEntity`, `AlbumEntity`), le fichier MP3 physique via `AudioTagWriter` (frames ID3v2.3 `TIT2`, `TPE1`, `TALB`, `TRCK`, `TYER`, `APIC`) et notifie `MediaScannerConnection` pour actualiser l'OS.
- **Règle Anti-Écrasement lors des Scans** : Lors de l'exécution de `refreshLocalMediaIndex()`, si une piste locale existe déjà dans Room (`existingTrack != null`), les métadonnées personnalisées par l'utilisateur (titre, nom d'artiste, titre d'album, pochette, relations) ont la priorité absolue et ne sont jamais écrasées par les anciennes métadonnées brutes de `MediaStore`.
- **Accès au Stockage Android 11+** : L'accès direct en écriture aux fichiers audio physiques nécessite la permission `MANAGE_EXTERNAL_STORAGE` gérée via `StoragePermissionHelper`.

## Rattrapage ISRC borné — L5

Exception ciblée à l’enrichissement des seules entités visibles : le rattrapage
ISRC différé de la bibliothèque, autorisé et suivi dans l’interface, utilise les
tables de transition existantes (version locale 2, version serveur 1 inchangée).
Après 30 secondes, chaque passage traite au plus 100 états, avec au plus dix
résolutions distantes ISRC et cinq éléments de la transition historique, puis
attend une minute ; les lots réutilisant uniquement des données disponibles
peuvent avancer après 500 ms. L’inventaire cloud partage le cache existant.
Les métadonnées et états d’un lot sont persistés en une transaction immédiate,
avec un seul signal d’invalidation, sans écriture audio/favori/occurrence.
La politique online_search_enabled/online_search_network_policy est vérifiée
avant les accès ; les codes du cache restent utilisables hors ligne.
Trois tentatives au plus par titre après erreur fournisseur ; les cas sans
référence exacte ou sans code sont terminaux pour ce passage, sans boucle.
La reprise s’appuie sur les états durables et intervient au prochain passage
ou à la réouverture de l’app. Changement de compte : annulation et progression
filtrée par époque de session ; aucun ISRC connu/modification concurrente écrasé.
Les morceaux analysés et codes ajoutés restent distincts : l’absence de code
ne constitue pas un échec d’installation et n’empêche jamais l’écoute.

Le rattrapage local complémentaire utilise le même registre en version logique 3
(Room v11 inchangé). Son inventaire n'est créé qu'une fois, après la fin du
passage exact. Les états `pending`, `resolved`, `already_known`, `needs_review`,
`left_without_isrc` et `skipped_changed` mémorisent aussi la revue manuelle.
Un mutex commun sérialise passage et décisions ; chaque écriture revalide le
compte/époque et la ligne attendue dans une transaction immédiate. Les codes
confirmés côté cloud sont ensuite mis en cache avec leur état ; les refus locaux
n'engendrent aucune opération de synchronisation. Les accès DAO/réseau restent
sur IO et les comparaisons sont pures, sans index de bibliothèque sur UI.
Voir les critères et limites dans le [contrat ISRC](../architecture/isrc-track-contract.md).

## Reprise de la revue ISRC et choix mémorisés

Le correctif local conserve la version logique 3 et ses décisions déjà prises.
Room 12→13 ajoute seulement le snapshot JSON facultatif de la proposition et sa
date dans le registre existant. Le snapshot est typé/sérialisé dans shared ;
ancienne ligne ou JSON non lisible = choix détaillé indisponible, jamais un choix
reconstitué. La liste par compte est bornée à 100 résultats, filtrée et décodée sur IO.
Le titre choisi est comparé au titre cible pour le badge « Titre différent ».

Passer un morceau est temporaire pour la session, distinct du choix durable de
le laisser sans ISRC. Les réponses d'une recherche remplacée/annulée ne sont pas
publiées. Une correction explicite vérifie à nouveau l'inventaire cloud, l'ancien
code et sa révision ; après accusé distant, une transaction immédiate compare la
ligne locale attendue, remplace seulement son code et enregistre le choix. Les
upserts ordinaires gardent leur conservation des codes connus. Métadonnées,
audio, appartenance à la bibliothèque, favoris et occurrences restent inchangés.
