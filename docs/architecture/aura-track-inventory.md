# Inventaire des titres AURA et propositions selon le contexte

## Catalogue SQL audio rempli —13 décembre2026

Le catalogue central est maintenant alimenté depuis les audios natifs vérifiés :
175 assets disponibles,172 Tracks identifiés,101 artistes,45 albums et172 liens
fournisseur. Trois anciens identifiants locaux sont conservés comme assets à
rattacher, sans promotion en identité globale. Aucun Track sans asset disponible
n'est créé par cet inventaire. Contrat et règle d'éligibilité audio :
`docs/architecture/audio-backed-catalogue.md`. Les chiffres et limites ci-dessous
décrivent le contrôle initial du12 décembre, avant cette évolution.

Extension privée autorisée et active :1172 imports cloud avec ISRC associé,
1050 visibles en bibliothèque et122 découvertes, indexés par propriétaire dans
`user_audio_catalogue_assets`. Chaque audio est vérifié avant indexation et
lecture. Les fichiers privés restent personnels et ne deviennent pas des Tracks
globaux. Contrôles de migration/RLS/remplissage et lecture réelle documentés dans
`docs/ops/imported-isrc-catalogue.md`. Les métadonnées Deezer seules restent exclues.

## État vérifié le12 décembre2026

Lors de ce contrôle initial, AURA possédait des métadonnées et des fichiers réutilisables, mais pas un
catalogue global SQL alimenté et interrogeable comme source de recommandations.
Le catalogue des fournisseurs et la disponibilité d'un audio restent deux faits
distincts. Les compteurs ci-dessous sont un instantané de production, pas des
totaux garantis d'enregistrements musicaux uniques.

| Ensemble | Stockage actuel | Contrôle en lecture seule | Utilité |
|---|---|---|---|
| Catalogue SQL | Supabase `tracks`, `artists`, `albums`, `track_source_links` | Quatre tables présentes, chacune0 ligne | Schéma existant, non alimenté par les routes actuelles de consultation Deezer |
| Métadonnées publiques | `SYNC_FILES_DIR/_catalogue_v1` | 2588 fiches de piste,217 albums,138 artistes,188 collections paginées,2 discographies,2 scans,2 entrées MusicBrainz | Titres, artistes, albums, ISRC, crédits, dates et autres champs reçus ; présence ici ne signifie pas audio disponible |
| Audio commun natif | `SYNC_FILES_DIR/_global_cache/_native_v1` | 175 reçus d'origine native,175 paires avec audio non vide ;127 métadonnées avec ISRC | Réservoir commun provenant des acquisitions natives, y compris les mix ; contrôles de provenance et d'empreinte avant réutilisation |
| Copies du compte | Répertoire privé dérivé du propriétaire sous `SYNC_FILES_DIR` | Pas d'énumération des autres comptes | Audio+JSON personnels ; bibliothèque et découvertes masquées sont distinguées par `library_visible` |
| Bibliothèque Android | Room14, tables de pistes/crédits et liens de ressources | Vérification du code, sans extraire la base privée du téléphone | Contient aussi les pistes locales ; pas une réplication exhaustive dans Supabase |
| Usage et contexte | Supabase `history_items`, `listening_sessions`, `playback_events` | Compteurs agrégés16678/213/558, sans identifiant de compte ni détail d'écoute | Contextes de lecture, événements et nouvelles mesures `listen_v1_*` ; anciennes statistiques à distinguer |

Le contrôle des175 paires est structurel : régularité des fichiers, origine et
clé du reçu, audio non vide. Les175 empreintes audio n'ont pas été recalculées
dans cet inventaire. Le service existant refait cette vérification lors de la
réutilisation. Les compteurs du cache public excluent les profils et jetons.
Les213 sessions et558 événements portent tous les marqueurs des nouvelles
mesures v1 ; les16678 entrées d'historique ont un `source_context_type` non vide.
La présence d'un contexte dans l'ancien historique n'en fait pas une mesure v1
du temps réellement joué ou de la couverture.

## Sources de vérité dans le code

- `server/app/api/routes/search.py`, `artists.py`, `albums.py` construisent les
  réponses depuis Deezer et des IDs AURA stables ; aucune insertion systématique
  dans les quatre tables de catalogue SQL n'est effectuée par ces consultations.
- `server/app/providers/deezer/client.py::_remember` conserve les métadonnées
  reçues dans `catalogue_cache.py`. Une liste ne remplace pas un détail complet.
- `server/app/services/download_cache.py` publie et énumère uniquement le cache
  natif prouvé ; les uploads et anciens caches non prouvés restent hors de ce
  namespace. Le cache est aujourd'hui un ensemble de reçus JSON/audio, pas une
  table de disponibilité paginée. Son parcours peut relire les empreintes audio :
  il ne convient pas à un classement complet à chaque interaction du lecteur.
- `server/app/api/routes/sync_files.py::_list_playable_sync_files` et
  `GET /me/sync/files` inventorient les paires personnelles du compte authentifié.
- `server/app/services/discovery_library.py` porte l'appartenance à la bibliothèque.
  Les copies téléchargées par les mix sont conservées sans devenir automatiquement
  des ajouts à la bibliothèque. Elles restent donc réutilisables hors du mix courant.
- `docs/architecture/listening-statistics.md` décrit les mesures actuelles et
  les distingue des anciens pourcentages/skips. Les mix ne les exploitent pas
  encore automatiquement pour leur sélection.

## Possibilité du prochain moteur

Le besoin est réalisable avec les données existantes. Ici, « contexte » désigne
la playlist, l'album, l'artiste, les favoris ou la file en cours ; l'humeur ou
l'activité physique ne sont pas des données actuellement établies.

Le premier ensemble de candidats devrait être l'union de :

1. La bibliothèque du compte, hors du contexte courant.
2. Ses copies de découverte, y compris des anciens mix, hors de ce contexte.
3. Le cache commun natif prouvé, quand la proposition de titres communs est activée.

Une copie privée appartenant à quelqu'un d'autre n'entre jamais dans cette union.
Un résultat de métadonnées Deezer sans audio n'y entre pas comme titre prêt à lire.
Un upload personnel ne devient pas partageable en alimentant un index global.

Le filtrage doit utiliser les IDs et la politique musicale/ISRC existante pour
exclure les occurrences déjà dans le contexte, la piste active, la file et les
refus applicables. Un titre déjà dans la bibliothèque est autorisé pour ce besoin,
contrairement à la découverte qui cherche justement à l'en exclure. Les anciens
titres proposés restent exploitables ; l'historique ne constitue pas un bannissement.

Le classement peut combiner les artistes/crédits communs au contexte, les albums
ou périodes appréciés, les avis réversibles, la récence et les mesures d'écoute
v1 du seul compte. BPM, genres et autres champs ne sont utilisables que lorsqu'ils
sont effectivement présents ; aucune mesure acoustique ne doit être inventée.

## Moteur contextuel restant à construire

L'index SQL de disponibilité dérivé du cache natif est fourni par
SRV-AUDIO-CATALOGUE-001. Il reste séparé des associations personnelles et du
contexte courant ; sa lecture audio authentifiée ne constitue pas encore un
moteur de classement contextuel.

Ajouter ensuite une lecture privée de recommandations contextualisées, avec
propriétaire issu du JWT, contexte validé côté serveur, pagination et motif de
choix. Au démarrage, proposer explicitement « À ajouter à cette écoute » ; la
construction de la file active reste sous la responsabilité du QueueManager.
Vérifier la disponibilité au démarrage effectif de la lecture avec les chemins
existants, sans modifier la bibliothèque lors d'une simple suggestion.

Cette tranche demande des décisions produit sur la place de ces suggestions et
sur la proportion bibliothèque/découvertes/cache commun. Le catalogue audio et
son GET sont livrés séparément ; le classement contextuel reste à implémenter.

## Périmètre du contrôle

Requêtes Supabase limitées aux colonnes du schéma et à des `count(*)`. Lecture VPS
limitée au cache de métadonnées publiques et aux reçus audio natifs communs ; aucun
profil, registre privé, fichier personnel, email ou jeton n'est exporté. Les
modifications du présent lot concernent uniquement la reprise/budget du mix
Exploration artistes. Android0.14.0/code22 et Room14 sont conservés.
