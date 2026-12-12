# Catalogue audio SQL — préparation et activation

## Demande et artefacts

L'utilisateur a demandé un catalogue SQL central effectivement rempli et a
précisé que le futur algorithme ne doit proposer que des morceaux dont AURA
possède l'audio. « Excel » provenait de la saisie vocale et a été corrigé en SQL.
Branche `feat/audio-sql-catalogue`, base main466e2f0a, Android0.14.0/code22/Room14.

Migration préparée par le CLI du projet :
`supabase/migrations/20261212224125_audio_backed_catalogue.sql`.
Le remplissage est une projection des reçus audio natifs, pas une copie du cache
de métadonnées Deezer. L'indexeur démarre avec un inventaire complet, dépile les
notifications durables après publication/remplacement et réconcilie périodiquement.
SQL indisponible ne fait pas échouer l'acquisition audio ; GET ne crée rien.

## Données réelles et validation

175 fichiers et reçus communs vérifiés par SHA-256. Projection :172 Tracks,
101 artistes,45 albums ;3 anciens identifiants locaux sont conservés dans le
registre des assets à rattacher, sans promotion en identité globale ni exposition
dans la liste des candidats. Aucun fichier personnel d'autre compte n'est lu.

PostgreSQL17.12 éphémère, réseau absent, aucun port publié ni volume de production :
migration et assertions de transaction/idempotence/permissions réussies, puis
insertion des175 projections réelles et rapprochement exact des compteurs
175/172/101/45/3. Le conteneur temporaire est ensuite supprimé.

Tests Python ciblés :46 réussis/1 ignoré initialement, puis8 cas finaux spécifiques
au catalogue. Ils couvrent métadonnées seules et fichiers privés exclus, panne SQL
et reprise, notification concurrente, audio absent/altéré, métadonnées corrompues,
identifiants locaux non promus, GET authentifié sans information de stockage.
Suite Windows671 réussis/2 ignorés avant les derniers cas ciblés ; le candidat
final est également vérifié par la suite Linux isolée.
Suite Linux finale :675 tests réussis, aucun ignoré, image candidate
`sha256:3c72c40e714cd89b8a6b6bea88b790b40f97144f21b70ed84a7a338bd24b6d25`.

Staging privé VPS `/root/aura-audio-catalogue-20261212`. Archive260 fichiers,
67 modules de base /69 candidats. Empreinte de l'archive :
`69bc447559c36228ce0ec2921e002c2ca67930b78446a861cf86110f66de7364`.
Les seuls fichiers de remplissage contiennent des projections publiques natives
sans jeton, cookie, propriétaire, chemin audio ou URL source. Ne pas publier la
sauvegarde de configuration Compose qui sera conservée uniquement sur le VPS.

## Autorisation et activation

Décision nominative utilisateur reçue : « Oui, appliquer et remplir le catalogue
en production », pour la migration `20261212224125_audio_backed_catalogue.sql`,
son remplissage initial et l'activation du backend testé sur AURA production.
SHA-256 de l'artefact appliqué :
`94bc7b9a6a1c25ce4f077b728518d1d0493963e8bd50505f8fa4fbc319d669a0`.
Historique Supabase :20261212230553 / `audio_backed_catalogue`.

Application réussie, puis contrôle RLS active, aucun SELECT direct anon/client,
RPC non exécutable par ces rôles, service_role autorisé et SECURITY INVOKER.
Le backfill a appliqué175 assets vérifiés. Requête de contrôle :175 disponibles,
172 Tracks,101 artistes,45 albums,172 liens,3 assets à rattacher,0 Track sans audio.
L'avis RLS sans politique sur la nouvelle table est intentionnel : namespace
serveur uniquement, droits clients retirés ; aucun avertissement d'exposition
directe du nouvel objet. Les constats préexistants sur d'autres objets ne sont
pas modifiés par ce lot.

Après accord : appliquer uniquement cette migration, contrôler RLS/permissions et
colonnes, exécuter le remplissage contrôlé puis contrôler les compteurs SQL.
Activer le backend testé avec arrêt gracieux et conservation de configuration,
volumes et autres conteneurs. Vérifier santé, protection du nouveau GET et OTA
inchangée. Aucun renouvellement de mix prêt ni nouvelle version Android.

Backend activé le13 décembre2026, image3c72c40e714c,69 modules conformes ; santé200,
nouveau GET privé401 sans session, configuration/volumes/autres conteneurs et OTA22
conservés. Lecture réelle du service après activation :172 titres physiques distincts,
pagination et projection sans chemin/empreinte. Une nouvelle vérification SQL à
23:10:57UTC confirme l'exécution de la réconciliation au démarrage.

## Actions requises

Catalogue commun migré, rempli et backend activé. Aucune action externe pour cette tranche.
L'extension aux imports cloud identifiés est traitée séparément avec scoping propriétaire.
Aucune installation téléphone ni nouvelle configuration. Le moteur de classement
contextuel et son interface restent une évolution distincte.
