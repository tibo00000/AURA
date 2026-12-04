# Inventaire des comparaisons ISRC

## Objectif et périmètre

Cet inventaire conserve les 76 IDs du rapport initial (P01–P10, C01–C14,
U01–U45, A01–A07). Les neuf compléments du rapport simplifié sont séparés.
La [politique commune](../architecture/musical-comparison-policy.md) est normative ;
les statuts décrivent les responsabilités de L4 et des lots déjà couverts.
La validation d’exécution et les mesures sont consignées dans BUILD.md (DOM-ISRC-L4 puis AND-ISRC-L41). L4.1 corrige les réserves d’admission/cycle de vie et de coût UI ; la validation fonctionnelle utilisateur reste attendue.
Tauri reste un lot indépendant non commencé dans [#6](https://github.com/tibo00000/AURA/issues/6).

## Les 76 familles

| ID | Parcours et source | Statut | Logique et justification |
|---|---|---|---|
| P01 | PlaylistImportExportManager.reconcileTracksWithProgress | modifié L4 | Index multivalués par référence/ISRC/titre ; codes distincts rejetés. Repli artiste partiel/titre conservé pour imports sans référence ; propositions faibles des imports fournisseur restent à confirmer. Conflit de référence exposé dans le bilan et import sans source stoppé avant toute écriture. |
| P02 | PlaylistImportExportManager.commitImport ; upsertCloudTrackPlaceholder | modifié L4 | Conservation des références fournisseur ; collision du placeholder texte avec un autre code/album produit un ID opaque séparé. Aucun renommage historique ni clé dérivée de l’ISRC. |
| P03 | TrackLookupIndex.findLocalMatch | modifié L4/L4.1 | Résolution typée, ISRC multivalué et conflit bloquant ; préférence URI locale sans perdre les éditions. Accès physique distinct par référence exacte. L4.1 conserve les listes multivaluées et préindexe le représentant local des grands groupes ISRC. |
| P04 | SearchScreen callbacks onPlayTrack/onAddToQueue | modifié L4/L4.1 | Préparation locale/cloud dans l’orchestrateur, admission interne par occurrence dans tous les contextes ; A présent/absent de Room conserve ID/ISRC/métadonnées/favori/historique. Une ressource indisponible est rejetée. Index parent asynchrone transmis aux lignes ; opérations physiques par référence exacte. |
| P05 | PlaylistImportExportEngine.reconcile ; DesktopPlaylistImportExportDialogs | modifié L4 | JSON garde ISRC/album ; rapprochement ISRC fort puis repli texte historique indexé par grammes, contradiction filtrée. Chaque entrée importée est conservée. |
| P06 | SearchScreen.resolveLocalMatch | modifié L4/L4.1 | Index multivalué construit sur Default, une fois par snapshot/compte, partagé aux lignes. Les callbacks délèguent la résolution coûteuse à l’orchestrateur ; aucun regroupement visuel des éditions. |
| P07 | DesktopTrackMatcher.isTrackMatch/findMatchingLocalTrack/hasLocalMatch | modifié L4/L4.1 | Helper JVM appelle le comparateur pur ; code différent interdit le repli texte, référence contradictoire explicite dans la résolution. Publication de l’index de recherche JVM hors UI, annulable et liée au snapshot/compte. |
| P08 | CloudFileRepository.repairAndSyncAllCloudMetadata | modifié L4 | Réparation indexée et gardée par ISRC/référence ; suppression de la durée seule comme preuve ; album et pochette restent propres à l’édition. |
| P09 | DesktopTrackHydrator.hydrateTrackStubs (lookup 112, search 115, sélection 133) | modifié L4 | Recherche existante choisit un candidat cohérent unique de la bonne édition ; rejet des contradictions, pas de GET supplémentaire. Métadonnées renseignées conservées. |
| P10 | DeezerAdapter._parse_track ; _to_track_summary ; _to_track_summary ; _to_track_summary | couvert L1–L3 | ISRC normalisé déjà transporté par les mappers ; aucune nouvelle requête catalogue. |
| C01 | TrackLookupIndex.isCloudSynced ; buildInternal | modifié L4 | findCloudMatch expose disponibilité musicale et vrai trackId ressource ; isCloudSynced reste une preuve par référence exacte, jamais par ISRC/titre. |
| C02 | HybridArtistScreen ; HybridAlbumScreen | modifié L4/L4.1 | Préparation/admission A→B locale/cloud hors UI, métadonnées cibles conservées. Index asynchrone invalidé par révision/compte ; badges/actions de fichier exacts. |
| C03 | Online search rows ; indication cloud inline | modifié L4 | Rapprochement musical pour écoute ; état téléchargé/sauvegardé et suppression restent ceux du fichier demandé. |
| C04 | PlaylistTrackRow cloud/download status | inchangé technique | La ligne garde son occurrence et le trackId audio utilisé pour les actions de fichier ; source_isrc reste séparé (L3). Pas de preuve de sauvegarde déduite du code cible. |
| C05 | CloudSyncScreen indices et filtres | modifié L4/L4.1 | Filtres téléchargés et actions demandent une URI locale de référence exacte, sans équivalence musicale implicite. Construction d’index hors UI avec invalidation des snapshots obsolètes. |
| C06 | Library/Artist/Album/Favorites actions et filtres | modifié via C01/L4.1 | Les appels existants de bibliothèque/artiste/album/favoris à isCloudSynced prennent la politique de sauvegarde exacte ; aucune agrégation des favoris. L4.1 déporte les constructions d’index hors UI et rejette les résultats obsolètes. |
| C07 | DownloadService._resolve_official_video_id | inchangé produit | Résolution YouTube Music conservée ; ISRC décrit la cible, pas une certification de l’audio (décision produit). |
| C08 | DownloadService._smart_song_search | inchangé produit | Recherche audio historique conservée ; aucun fingerprint, appel additionnel ou modèle de confiance audio. |
| C09 | DownloadService.search_candidates | inchangé produit | Choix/remplacement audio de l’utilisateur conservé ; aucune exclusion par code cible des variantes proposées. |
| C10 | uploadTrack ; downloadTrack ; DesktopCloudSyncManager.uploadCloudTrack | modifié L4 | Sélecteur commun de métadonnées : référence cohérente ou candidat unique de la bonne édition ; ISRC identique seul ne choisit pas une pochette d’un autre album. |
| C11 | EnrichmentRepository.enrichArtistArtwork/enrichAlbumArtwork ; ResolveService.resolve_artist/resolve_album | inchangé, autre identité | Les contrats resolve_artist/resolve_album utilisent un titre comme indice d’homonyme, sans cible d’enregistrement/ISRC. Les identités artiste/album ne sont pas celles d’un recording ; pas d’extension L5. |
| C12 | SearchScreen.mergedTracks | parité T, non bloquante | Reprise du comparateur et des index multivalués dans #6 ; source Rust/TypeScript non modifiée. |
| C13 | getRecentPlaybackHistory | inchangé technique | Historique résolu par références Room. Les événements ne portent pas un ISRC cible ; aucune fusion d’écoute ou requête d’enrichissement implicite. |
| C14 | SyncedFileResponseData ; upload_sync_file/list_sync_files/update_sync_file_metadata ; bootstrap_library | couvert L1–L3 / parité T | Transport backend/Kotlin déjà facultatif et conservateur ; bootstrap Rust relève de #6. Aucun changement de clé de fichier. |
| U01 | build_aura_id/parse_aura_id | inchangé technique | Codec AURA : référence fournisseur transportable, pas identité d’enregistrement. |
| U02 | get_track_id_aliases | inchangé technique | Aliases historiques : même référence fournisseur, jamais déduits de l’ISRC. |
| U03 | DeezerIdMemoizer.extractDeezerId/isDeezerTrackMatch ; extractDeezerId | inchangé technique | Décodage/mémoïsation Deezer inchangés ; résultat fourni comme preuve de référence au comparateur musical. |
| U04 | MediaStoreAudioDataSource.getLocalAudioFiles ; trackIdOf | inchangé technique | ID MediaStore/appareil : conserve le média exact et Scoped Storage. |
| U05 | LocalMediaScanner.syncLocalMedia (63, 290, 374) | inchangé technique | Scan/purge conditionnée au succès : conserve les IDs et fichiers distincts. |
| U06 | hasSameMediaLinkData ; resolveOrCreateMediaLink ; TrackMediaCoordinator | inchangé technique | Lien média, génération et coordination : identité du fichier exact. |
| U07 | TrackMediaLinkEntity indices ; getTrackContentUri/getMediaLinkByTrackId/isMediaStoreIdTaken | inchangé technique | Unicité mediaLink technique conservée ; ISRC n’est pas une clé de média. |
| U08 | TrackDao getRawTrackById/getTrackById/getTracksByIds | inchangé technique | Chargements DAO/PK et relations restent par ID. |
| U09 | getTracksForAlbum/getTracksForArtist/getTracksForAlbumByText | inchangé technique | Appartenance artiste/album et ordre des éditions restent distincts. |
| U10 | resolveArtistId/resolveAlbumId ; ensureTrackEntityExistsInTx ; getArtistByNormalizedName ; getAlbumByNormalizedTitle | inchangé technique | Résolution d’artiste/album : aucune nouvelle identité musicale Track. |
| U11 | TrackDao.searchTracks ; LocalSearchEngine.searchTracks/searchArtists/searchAlbums ; build | inchangé technique | Recherche textuelle/ranking/OSA et benchmark 50k inchangés ; la requête ne désigne pas un enregistrement cible. |
| U12 | SearchRepository.determineBestMatch et scoreTextMatch ; DeezerAdapter._score_text_match/_pick_best_match | inchangé technique | Best match classe une requête texte sans ISRC cible ; pas une comparaison entre deux enregistrements. |
| U13 | getPlaylistTracks/getPlaylistTracksFlow/getPlaylistItem/updatePlaylistItemPosition ; removeTrackFromPlaylist/movePlaylistItem | inchangé technique | CRUD/reorder par playlist_item_id ; aucune déduplication musicale des occurrences. |
| U14 | DesktopPlaylistManager.removeTrackFromPlaylist ; deletePlaylistItemByTrack ; RPC compatibilité suppression par piste | inchangé technique | Contrat JVM historique de suppression par piste conservé ; pas d’élargissement ISRC. |
| U15 | _handle_playlist_item_sync/_handle_playlist_reorder_sync ; aura_mutate_playlist_items | inchangé technique | Ownership/positions/idempotence RPC par IDs techniques ; prédicat musical existant couvert par N09. |
| U16 | TrackLikeEntity ; TrackLikeDao ; likes PK | inchangé technique | Like PK/TrackLikeDao restent par trackId (D1). |
| U17 | performBootstrap ; performIncrementalSync ; applyServerChange/ensureTrackStub | inchangé technique | Bootstrap/incrémental identifient les lignes par ID ; propagation ISRC conservatrice déjà L3. |
| U18 | SyncService.push_batch ; idempotence scoped ; SyncOutboxDao.getPendingOperations | inchangé technique | Batch/operation IDs et FIFO Outbox sont des identités de livraison. |
| U19 | _handle_history_item_sync/_handle_playback_event_sync/_handle_listening_session_sync | inchangé technique | Événements/sessions d’écoute individuels et immuables. |
| U20 | QueueManager.jumpToMainTrack/removeFromMainQueue/reorderMainQueue ; QueuedTrack.internalId | inchangé technique | Queue : internalId stable ; les répétitions volontaires ne sont pas des doublons musicaux à supprimer. |
| U21 | QueueManager précédent historique ; restoreSnapshot ; handleExternalTrackTransition | inchangé technique | Historique/précédent/restauration gardent les références et le contexte. |
| U22 | syncExoPlayerPlaylist ; TrackPlaybackResolver.resolve | technique préservée, admission L4.1 | Fenêtre Media3 garde les IDs de cible et internalId ; ressource préparée par inventaire autorisé, session/file contrôlées pendant admission. Restauration re-résout A→B sans persister URI/droits, aucun changement des codecs techniques. |
| U23 | PlayerViewModel.distinctUntilChanged et isLikedFlow ; onAudioVersionReassigned | inchangé technique | État lecture/cœur/révision audio par référence technique ; aucune égalité globale modifiée. |
| U24 | PlaybackStateStore.save/flushPendingPlaybackSnapshot/restore ; _handle_playback_snapshot_sync | inchangé technique | Snapshot de position reste par contexte/référence ; debounce inchangé. |
| U25 | DownloadRepository.triggerDownload/startPolling/syncActiveJobs/fetchDownloadedFile (305, 552, 576) ; TrackLookupIndex.resolveDownloadStatus ; DownloadsViewModel.playJob | inchangé technique | Statuts Android et suivi jobs gardent leur ID, pas le code d’un autre fichier. |
| U26 | _get_track_lock ; _mutate_job ; _ensure_pair_available/_create_job ; DownloadAttempt | inchangé technique | Verrous/admissions/tentatives périmées restent par job/trackId. |
| U27 | _track_key/_user_dir/_paths ; _get_track_key | inchangé technique | Chemins serveur et ownership de ressources restent par identifiants autorisés. |
| U28 | read_entry/lookup/publish ; is_track_in_global_cache/_find_globally_cached_track | inchangé technique | Cache natif conserve provenance et SHA ; ISRC ne donne pas droit à une entrée. |
| U29 | get_cached_track_keys_and_doublets | inchangé technique | Helper historique inutilisé non réactivé ; ne devient pas un cache musical partagé. |
| U30 | download_sync_file ; delete_sync_file | inchangé technique | GET/delete authentifiés restent par ressource autorisée, pas par groupe ISRC. |
| U31 | ETag de streaming | inchangé technique | ETag valide une représentation binaire, pas une identité musicale. |
| U32 | PrivateStreamCache.resource/key/revision/evict | inchangé technique | Cache stream privé conserve compte, clé et révision du fichier. |
| U33 | getCachedCloudFile/isCloudTrackSynced ; doFetchAndReconcileCloudFiles | inchangé technique | Cache cloud par compte/trackId conservé ; snapshot utilisé en lecture est invalidé au changement de session. |
| U34 | reconcileCloudTracksWithDatabase ; deleteSyncFile/removeLocalFile ; TrackMediaCoordinator | inchangé technique | Purges/suppressions exactes et TrackMediaCoordinator conservés. |
| U35 | ensureTrackEntityExistsInTx ; reconciliation par ID ; syncCloudMetadata | inchangé technique | Upserts conservateurs par PK déjà L1–L3 ; null n’efface pas et conflit n’écrase pas. |
| U36 | cacheCloudStream/downloadCloudTrack/generateStableMediaStoreId ; syncActiveJobs | inchangé technique | Caches, fichiers et jobs JVM restent par ressource/ID technique. |
| U37 | AuraApiClient.bootstrap_library | technique / parité T | Bootstrap fichiers/favoris Tauri par ID inchangé ; propagation facultative suivie #6. |
| U38 | buildDerivedCatalog ; resolvePlaylistTracks/resolveSnapshotContextTracks | technique / parité T | Catalogue/collections Tauri gardent IDs et éditions ; adaptation musicale ciblée suivie #6. |
| U39 | getActiveItem/jumpToInternalId/removeByInternalId/moveQueueItemByInternalId ; updateTrackLikeInQueue | technique / parité T | Queue React/internalId et favoris par trackId restent techniques ; #6 ne doit pas les remplacer par ISRC. |
| U40 | loadLibrary ; playFromContext ; handleToggleLike | technique / parité T | Contexte/clic/état optimiste Tauri restent par référence ; aucune modification du checkout. |
| U41 | issue_ticket/handle_protocol_request ; cached_track_path | technique / parité T | Tickets/proxy/cache stream privés restent par ressource autorisée ; aucune résolution de droits par ISRC. |
| U42 | AudioTagWriter.writeMp3Tags ; DesktopAudioTagWriter.writeMp3Tags | inchangé technique | Tags physiques : opération sur le fichier exact, extraction/écriture ISRC hors L4 ; cible persistée indépendante. |
| U43 | AudioMetadataEditor.updateTrackMetadata ; DesktopMediaMetadataReader.readMetadata | inchangé technique | Éditeur/lecteur de fichier exact et ISRC cible conservés ; pas d’adoption du code d’un audio choisi. |
| U44 | StorageConsolidator.inspect_file ; preview_likes/purge_batch | inchangé technique | Scripts administratifs hors runtime non exécutés ; aucune migration/cleanup opportuniste. |
| U45 | clés Compose de playlist ; clés de pistes album ; actions de queue React | inchangé technique | Clés UI et sélection/reorder restent stables par IDs, aucune clé ISRC. |
| A01 | PlaylistManager.addTrackToPlaylist ; isTrackInPlaylist | inchangé D1 | Ajout/allowDuplicate existants par trackId ; répétitions volontaires conservées. Suggestions musicales passent par N02, sans rejet ISRC automatique. |
| A02 | PlaylistManager.deduplicatePlaylist ; DesktopPlaylistManager.deduplicatePlaylist | inchangé D1 | Nettoyage explicitement demandé reste par trackId/occurrences ; aucune déduplication ISRC des playlists utilisateur. |
| A03 | toggleLike/isLikedFlow ; like_track/unlike_track ; _handle_track_like_sync | inchangé D1 | Favoris et cœurs restent par trackId ; un représentant de mix n’ajoute/ne supprime aucun favori. |
| A04 | isCloudSynced ; confirmations de suppression (1171, 2134, 4037) ; confirmation | modifié via C01 | Avertissement de suppression fondé sur la copie exacte ; code commun n’est pas preuve de sauvegarde. |
| A05 | reassign_track_audio ; _propagate_reassigned_track_to_all_users ; ReplacementHistory.begin/prepare | couvert L2/L3, cycle Android L4.1 | Serveur et contrats inchangés. Android priorise le remplacement explicite de A, rafraîchit les occurrences automatiques utilisant B, évince l’ID ressource réel et invalide en cas de disparition/refus/session ; conserve les liens confirmés. |
| A06 | history_items/listening_sessions/playback_events ; handlers événementiels ; UserTrackStats documentaire | inchangé, événements | Écoutes/sessions immuables par IDs ; pas de nouvel agrégateur de statistiques. Nouveauté et mélange automatique suivent N04/N05. |
| A07 | tracks.album_id ; TrackEntity ; buildDerivedCatalog | inchangé, éditions | Track et tracks.album_id conservés ; aucune entité Recording, fusion, suppression ou changement d’égalité. Parité Tauri suivie séparément. |

## Compléments révisés

| ID | Source | Statut et logique |
|---|---|---|
| N01 | Imports Spotify/Deezer, mappers catalogue | Couvert L1–L3 : ISRC issus des réponses déjà disponibles, aucun détail systématique. |
| N02 | PlaylistRecordingIdentity.suggestedPlaylistLinks / suggestedLibraryTracks / playlistMatchCandidates | L4 : index source_isrc/référence/clé faible, suggestions uniques seulement ; ambiguïtés et conflits visibles pour confirmation. Deux propositions ne choisissent pas automatiquement la même destination. Liens/distinctions confirmés restent gérés par le flux existant. |
| N03 | recording_candidates.existing_copy_candidates | L4 : même code même sans libellé identique, codes distincts exclus ; référence contradictoire explicitement marquée conflict. Décision distinct conservée, aucune liaison automatique. |
| N04 | weekly_mix.WeeklyMix.exclusions/candidates/step ; Profile.known_tracks | L4 : connaissance d’enregistrement par ISRC ; autres critères/budgets inchangés. Profil facultatif associé ID/titre/code ; réutilisation des lectures déjà faites. Repli sans code et clôture locale des ambiguïtés, sans pont transitif. |
| N05 | LocalLibraryRepository.weeklyMixQueue | L4 : distinctMusicalRepresentatives pour le mélange automatique avec favoris ; premier par code, repli ID. Aucun favori/playlist/file manuelle modifié. |
| N06 | catalogue_metadata.merge_metadata ; remplacement audio | Couvert L2/L3, tests maintenus : cible conservée, même inconnue ; aucun code du fichier audio ne la remplace. |
| N07 | metadata_transition.resolve_metadata/fill_missing | L4 : comparateur pur, refus des codes distincts, préférence même album pour preuve forte. Version 1/reseed/backfill inchangés ; planification d’enrichissement limitée reste L5. |
| N08 | source_metadata, source_isrc, DTO, SyncRepository | Couvert L1–L3 : cible d’occurrence distincte du Track audio, aucune nouvelle PK. |
| N09 | aura_playlist_music_relation / aura_refresh_playlist_source | Prédicat et branche conflict déjà livrés L2, SQL inchangé. Confirmed_links/confirmed_distinct/exclusions restent prioritaires ; aucune nouvelle migration L4. |

## Fichiers et frontières d’activation

Le cœur Kotlin vit dans `shared/src/commonMain/kotlin/com/aura/music/domain/identity` (comparaison, index multivalué,
sélection automatique et choix de métadonnées d’édition), le cœur Python dans
`server/app/domain/musical_identity.py`. Les parcours P/C/N ci-dessus sont les
points de raccordement ; `AuraApp` transmet la cible dans les contextes en ligne
et L4.1 prépare les ressources locales/cloud dans `PlaybackOrchestrator`, hors UI.
Aucun changement de Track, schéma, version, tag audio ou moteur de recherche.
L4.1 ajoute une révision facultative en mémoire à QueuedTrack pour distinguer
la provenance automatique et les remplacements à ID/URI inchangés.
Les index ne fusionnent jamais leurs entrées.

## Limites et ambiguïtés

Un ISRC égal est une forte preuve métier, pas une certification audio. Deux
éditions équivalentes restent disponibles. Les rapprochements faibles sans code
peuvent rester ambigus : aucune sélection entre deux codes contradictoires via
une clé faible ; les suggestions non uniques demandent un choix individuel.
Les clients sans known_tracks et l’historique sans code gardent les replis
historiques ; aucun GET d’enrichissement n’est ajouté. Les mix prêts persistés
restent conservés jusqu’à leur renouvellement.

## Livraison L5 et activation

L5 est autorisé et livré le 4 décembre 2026 : états durables existants, lots
limités, priorité aux codes disponibles et références exactes, suivi non bloquant,
reprise et plafonnement des tentatives. Aucun rescannage audio ni version globale
de transition avancée. Backend ISRC actif, migration L2 préparée appliquée après
autorisation nominative, client Android 0.9.0/code15 publié en OTA.
Les essais d’écoute sur téléphone restent à effectuer après installation par
l’utilisateur ; Tauri #6 reste indépendant, non commencé et non bloquant.
