# ISRC sur Track

## Vérification rétrospective des choix — publiée en 0.12.0

Une recherche explicite par ISRC permet de vérifier les anciennes décisions sans
réécrire le Track ni la décision originale. Le résultat est présenté comme
« Retrouvé par ISRC » : le catalogue peut exposer plusieurs éditions d'un même
enregistrement, il ne restitue pas nécessairement l'édition choisie à l'époque.
Le badge « Titre différent » ignore seulement la casse et les espaces.

Le registre local version 4 conserve ces vérifications séparément des décisions
version 3, avec résultat, date et tentatives. Au plus cinq codes distincts sont
interrogés par minute, sur IO et sous la politique réseau existante. La boucle
automatique attend 30 secondes après le démarrage ; ouvrir l'historique peut
déclencher un lot borné, avec le même budget. Les codes identiques réutilisent
un résultat catalogue exploitable ou son absence persistée ; les contradictions
propres à une cible ne sont pas propagées aux autres. Trois échecs transitoires
maximum par piste, résultat absent/contradictoire
terminal. Un choix nouveau fournit directement la comparaison sans réseau.
Un changement de compte ou d'ISRC pendant la requête invalide son résultat.
Les vérifications ne modifient jamais titre, audio, favoris ou ISRC.

Statut : L1–L5 et correctif L4.1 livrés en 0.9.0 ; rattrapage des pistes locales et revue publiés pour backend/Android en 0.10.0 le 4 décembre 2026. Tauri indépendant et non commencé. Résultats : BUILD.md.

## Identité et format

`Track.isrc` est facultatif (`string | null`, champ absent accepté). Il décrit
la cible musicale du Track, indépendamment de son fichier audio. Aucun Recording,
changement de PK, contrainte d'unicité, fusion ni suppression automatique.
Plusieurs éditions et occurrences peuvent porter le même code. Favoris par
`trackId` et ajouts volontaires répétés en playlist restent inchangés.

Normalisation commune, pure, sans réseau : retirer seulement les espaces ASCII
extérieurs (espace, tabulation, CR, LF), convertir a-z en A-Z, accepter la forme
compacte ou la forme `CC-XXX-YY-NNNNN`, puis valider
`[A-Z]{2}[A-Z0-9]{3}[0-9]{7}`. Stocker les 12 caractères compacts. Une chaîne
vide/invalide ou une valeur non textuelle reçue est inconnue (`null`). Aucune
déduction depuis titre, artiste, identifiant fournisseur ou année.

Une mise à jour automatique conserve le code existant valide si l'entrée est
absente, nulle ou invalide. Deux codes valides différents sont un conflit :
conserver l'existant, sans écrasement silencieux. Le résultat de fusion pur
expose ce conflit aux consommateurs futurs. Aucune commande d'effacement ou
d'édition manuelle de l'ISRC n'est ajoutée en L1.

## Stockage et contrats

- Room v11 : `tracks.isrc TEXT NULL`, index `index_tracks_isrc` non unique ;
  migration additive 10 → 11, aucun rattrapage réseau. Toutes les projections de
  Track et leurs conversions vers les listes, la queue et l’export JSON conservent
  le champ. Les upserts protègent la
  valeur courante au niveau transactionnel, y compris les anciens constructeurs.
- API/DTO : champ facultatif `isrc` dans TrackSummary, métadonnées de playlist,
  indication et métadonnées de téléchargement, fichier synchronisé, transition
  et piste de mix. Les constructeurs existants restent compatibles (défaut null).
- Le JSON des fichiers/cache conserve `recording_metadata.isrc` comme stockage de
  la cible. `isrc` au niveau de la réponse est une projection, pas une deuxième
  valeur modifiable. L’exposition effective et la fusion serveur sont implémentées en L2.
- `source_metadata.isrc` est la cible de l'occurrence de playlist. Un
  `track_id` lié peut désigner un autre Track utilisé pour l'audio : ne jamais
  recopier le code de l'occurrence sur ce Track par le seul lien. La conservation
  locale de la cible d'occurrence est indépendante de `tracks.isrc`.
- Un éventuel tag ISRC du fichier audio n'alimente pas automatiquement la cible.
  Le remplacement audio ne modifie aucun de ces identifiants cibles. Aucun
  système de certification, empreinte ou niveau de confiance audio.
- Ancien serveur : champ omis accepté. Ancien client : nouveau champ ignoré ;
  l'omission/null ne constitue jamais une demande d'effacement. Aucun endpoint,
  identifiant, clé d'outbox, de cache, de queue ou d'autorisation ne change.

## Politique musicale prévue pour L4

Même code valide : preuve forte d'identité ; codes valides différents : distincts,
sauf contradiction explicite avec une référence identique. Absence : replis
historiques. Les décisions utilisateur de liaison/distinction restent prioritaires.
Les comparaisons techniques ne changent pas. Le mix mesure la nouveauté de
l'enregistrement et peut proposer deux codes différents malgré titre/artiste
égaux. Mix automatique avec favoris : un représentant par code valide.

## Frontières des lots et parité

L1 pose normalisation/conservation, contrats, Room/projections et fixtures communes.
Il n'active ni capture fournisseur, ni exposition backend, ni rapprochement,
ni changement du mix, ni enrichissement. L2 reprend les flux backend/SQL existants ;
L3 la capture et la synchronisation Android ; L4 les comparaisons ; L5 le backfill
limité via les transitions existantes. L3 reprend le contrat L2 et les fixtures communes.

## Backend et SQL — L2

Les réponses recherche/détails, fichiers synchronisés, téléchargements et
transitions projettent `isrc` depuis les valeurs déjà disponibles. Aucun GET
catalogue supplémentaire systématique. Le JSON des fichiers/cache garde uniquement
`recording_metadata.isrc` ; une ancienne valeur au niveau racine est relue puis
normalisée à la prochaine écriture. Les GET ne réécrivent pas les fichiers.

La fusion existante complète le code inconnu et conserve le code connu, y compris
face aux anciens clients. Les conflits sont signalés dans les logs existants ;
une transition contradictoire répond `needs_review` avec `reason=isrc_conflict`.
Une demande de transition d’un ancien client reprend l’ISRC déjà stocké pour
ce Track et ce compte par une lecture locale, sans création de dossier ni
réécriture et sans requête réseau supplémentaire.
Une mise à jour de métadonnées contradictoire conserve le code et retourne
`isrc_conflict=true`, sans créer d'historique ou de système de confiance.

Un remplacement audio conserve également une cible dont le code est inconnu :
il n'enrichit pas son ISRC depuis la nouvelle source. Les métadonnées du cache,
de la copie personnelle et des références propagées sont protégées sous le
verrou existant. Les empreintes de fichiers restent des contrôles d'intégrité.

La migration `20261202212729_track_isrc_and_playlist_metadata.sql` ajoute
`public.tracks.isrc TEXT NULL` et un index non unique ; elle complète le RPC
d'actualisation des playlists pour transporter/conserver l'ISRC cible et le
petit prédicat musical SQL. Les exclusions exactes et décisions utilisateur
restent prioritaires. `isrc_conflicts` dans le bilan liste les cibles dont le
code valide contredit un code conservé. Aucun ISRC d'occurrence n'est transféré
à l'intention d'acquisition d'un autre Track utilisé pour l'audio.

La migration a été autorisée nominativement et appliquée à AURA production le
4 décembre 2026, sous la version Supabase 20261204122547 ; les contrôles de
nullabilité, index non unique, format, RLS et privilèges sont concluants.

Tauri est suivi séparément dans [le ticket de parité](../planning/isrc-tauri-parity.md),
sans dépendance bloquante. JVM historique bénéficie du stockage partagé et garde
ses identifiants et comportements. Aucun travail du checkout Tauri n'est intégré.

Un exécutable Room v10 ne rouvre pas une base déjà migrée en v11 : aucune
migration descendante n’est introduite. La compatibilité dans les deux sens
ci-dessus concerne les contrats API. Aucun relèvement du minimum client ni
changement de version de l’application n’est effectué en développement.

Une lecture SQLite locale par groupe de 500 upserts protège les valeurs connues
avec les écritures dans une même transaction. Aucun accès réseau ajouté. Les
conflits sont retournés par les upserts Track ; leur exploitation dans les flux
Android est implémentée en L3 ; la projection serveur est implémentée en L2. Les constructeurs
qui ne reçoivent aucun code conservent une valeur connue et restent inconnus sinon.

Les fixtures communes `contracts/fixtures/isrc.json` sont consommées par Python
et Kotlin ; elles fixent aussi les cas musicaux destinés aux lots suivants.

## Parité et suivi fonctionnel

Issue fonctionnelle : [#5](https://github.com/tibo00000/AURA/issues/5).
Parité Tauri indépendante : [#6](https://github.com/tibo00000/AURA/issues/6).
La fonctionnalité entière reste ouverte jusqu’à la parité ; aucune exception
permanente n’est déclarée pour Tauri.

| Plateforme | Contrat ISRC | Flux et identité musicale |
|---|---|---|
| Backend | Migration ISRC appliquée et backend 0.10.0 actif | L1/L2/L4/L5 et champs de détail pour le rattrapage local livrés en production |
| Android/shared | Room v11 et contrats facultatifs vérifiés | L3/L4/L4.1/L5 et revue locale publiés en OTA 0.10.0/code16 ; activation locale à l’installation |
| JVM historique | Stockage partagé et transport L1 vérifiés | Sources L4 et publication asynchrone L4.1 vérifiées ; aucun binaire JVM publié dans la livraison 0.9.0 |
| Desktop Tauri | Contrat facultatif commun, ticket #6 | Développement indépendant ; aucune dépendance inverse du backend/Android |

## Capture et synchronisation — L3

Lire l’ISRC dans les réponses Spotify (`external_ids.isrc`) et Deezer (`isrc`)
déjà récupérées. Aucun GET de détail ajouté par morceau. Imports et favoris
Spotify gardent leurs références fournisseur ; la normalisation reste commune.

Les mappers API/fichiers/jobs/transitions et les actions en ligne conservent le
code dans Track, les indications de téléchargement et les écritures de métadonnées.
Les réponses héritées null/omises ne l’effacent pas. Les reconstructions de scan
n’utilisent pas les tags audio pour établir l’ISRC cible.

Une occurrence conserve `source_isrc`. Son ISRC peut alimenter Track seulement
lorsque ses références fournisseur exactes désignent ce Track (alias techniques
existants compris). Un autre Track utilisé pour l’audio ne reçoit pas ce code.
Les décisions de liaison/distinction, IDs, favoris et occurrences restent stables.

Les transactions immédiates Room/outbox et les contrôles de session/concurrence
existants sont maintenus. Les transitions existantes transportent le code déjà
présent ; leur version n’est pas avancée pour déclencher un backfill. L5 conserve
la responsabilité de l’enrichissement des valeurs inconnues.

Le codec d’identité technique Android reste inchangé. Le contrôle partagé des
références d’une occurrence reconnaît ses alias existants sans décoder/réécrire
les IDs. Le client JVM historique conserve aussi la valeur cible dans les
mappers cloud, téléchargement et hydratation ; une recherche par nom ne lui
attribue pas l’ISRC du premier résultat sans référence exacte.

Les placeholders nouvellement créés avec une référence Spotify/Deezer connue
utilisent l’identifiant fournisseur canonique existant ; sans référence, le repli
historique est conservé. Aucun ancien identifiant n’est renommé ou fusionné.

La vérification Android requise exécute les tests fonctionnels et le benchmark
50k dans des processus distincts ; les seuils et assertions du benchmark sont
conservés. Voir la [procédure locale](../android/local-test-verification.md).

## Politique de comparaison

La [politique musicale commune](musical-comparison-policy.md) fixe les preuves,
contradictions, replis et frontières avec les ressources. Son [inventaire des
76 familles](../planning/isrc-comparison-inventory.md) trace chaque parcours.
Le schéma Track et les migrations L1/L2 restent inchangés en L4.
La matrice ci-dessus distingue la publication backend/Android des sources JVM et de la parité Tauri.

## Correctif d'intégration L4.1

Aucune modification de Track, des contrats API, des migrations ou de Room.
Une révision de source facultative, exclusivement en mémoire dans QueuedTrack,
distingue les liaisons automatiques et détecte les remplacements audio à ID/URI
inchangés. Elle n'est ni un ISRC audio ni une certification de contenu.
La cible conserve son mediaId, ses métadonnées, son ISRC et son favori/historique ;
la ressource effective porte les opérations physiques et reste soumise aux droits.

La [politique musicale](musical-comparison-policy.md) et
l'[architecture du lecteur](../android/player/architecture.md) décrivent
l'admission interne, le cycle de vie et l'isolation des index. L4.1 corrige Android
et la publication de la recherche JVM. La parité Tauri #6 reste non commencée,
indépendante et ouverte. La réserve de livraison L4.1 a été suivie de l’autorisation
L5 et de publication du 4 décembre 2026 ; les résultats figurent dans BUILD.md.

## Enrichissement progressif — L5

L5 est autorisé le 4 décembre 2026 après L4.1. Le passage ISRC utilise les tables
metadata_transition_state/runs existantes avec une version locale dédiée (2),
sans avancer la transition serveur de métadonnées (1) ni modifier les schémas.
Seuls les Track sans ISRC sont inventoriés sur IO ; traitements bornés par lots,
états durables et trois tentatives au plus après échec transitoire.
Les codes déjà présents dans l’inventaire cloud autorisé sont réutilisés par
référence exacte ; sinon seuls les identifiants fournisseur exacts autorisent
une recherche d’ISRC. Aucun code n’est déduit du titre ou du fichier audio.
Une référence inconnue ou un fournisseur sans code reste inconnu sans boucle.
Le mode facultatif isrc_only de la résolution existante évite les recherches
approximatives et réutilise le client/cache catalogue existant.
Les réponses sans ce champ restent acceptées par les anciens contrats.

L’exécution différée respecte la connectivité et les réglages de recherche
en ligne, avec pause réseau/fournisseur et reprise au prochain passage/ouverture.
Une session obsolète ne peut écrire ou publier sa progression. Les écritures
conservent toute valeur connue et toute modification concurrente ; aucun favori,
audio, édition ou occurrence n’est modifié. Une copie de code depuis un autre
Track audio lié demeure interdite. La synchronisation cloud est confirmée avant
la mise en cache locale des métadonnées reçues, dans le flux existant.

Le suivi Android affiche la préparation puis les morceaux analysés et les codes
ajoutés, avec attente réseau et résultat final, sans bloquer la lecture.
Les compteurs portent sur l’analyse, sans promettre un code pour chaque morceau.
La parité de ce suivi/reprise est ajoutée au ticket Tauri #6, indépendant.

## Rattrapage des pistes sans référence catalogue

Décision du 4 décembre 2026 : après le passage exact L5, autoriser une recherche
catalogue pour les pistes encore inconnues. L'ajout automatique exige un seul
candidat strict (titre complet, artiste complet, album connu, durée à 1 500 ms
près), puis une confirmation par son identifiant Deezer exact. Les qualificatifs
de version ne sont jamais retirés. Une réponse de recherche saturée (25 titres),
partielle, contradictoire ou plusieurs candidats interdit l'attribution automatique.
Le détail doit confirmer les mêmes champs et un ISRC valide. Il s'agit d'un
rapprochement de métadonnées accepté par l'utilisateur, pas d'une certification audio.

Le registre local existant, version logique 3, conserve un inventaire unique par
compte, les essais bornés et les décisions. Au plus cinq pistes par minute ;
trois essais transitoires au plus. Les cas non résolus sont proposés dans
« Identifier les morceaux » (bannière et paramètres). L'utilisateur peut choisir
un enregistrement catalogue ou « Laisser sans ISRC ». Cette dernière décision
évite toute nouvelle proposition automatique ; elle ne prouve pas l'absence
d'un ISRC dans les catalogues. Les nouvelles pistes après cet inventaire ne
déclenchent pas une nouvelle campagne automatique.

L'acceptation n'écrit que l'ISRC cible : ni tags/audio, ni titre, pochette, album,
favori, occurrence, ID ou décision de liaison/distinction. Un code existant et
une modification concurrente sont préservés. Si une copie cloud de la cible
exacte existe, son écriture conditionnelle est confirmée avant mise en cache
Room ; une panne laisse la proposition à traiter. Sans copie cloud, la décision
est locale et le futur upload existant transporte le code. Aucun nouveau flux
de mutation Room puis écriture réseau, ni nouvelle table, n'est ajouté.

La résolution `isrc_only` peut retourner les champs de détail catalogue déjà
prévus par le contrat facultatif ; aucun appel supplémentaire n'est nécessaire
pour les obtenir. Les anciens clients restent compatibles. La parité #6 suit
ce parcours indépendamment ; aucun travail Tauri n'est modifié.

## Reprise et correction des choix d'identification

Une durée catalogue absente/null est inconnue, jamais une preuve de rapprochement.
Le contrat Kotlin l'accepte ; les vues/lecteurs utilisant une durée obligatoire
emploient 0. La projection de recherche backend emploie aussi 0 pour les clients
anciens. Le morceau sans durée reste affichable et sélectionnable manuellement,
sans permettre son attribution automatique par comparaison de durée.

L'écran peut passer temporairement un morceau en erreur sans enregistrer un refus,
et consulter les éléments déjà traités du registre local version logique 3.
Les nouveaux choix enregistrent la proposition sélectionnée (ID, titre, artiste,
album, durée, ISRC confirmé, origine automatique/manuelle) et leur date, en même
transaction que le code et l'état. Les anciens états restent valides ; leur choix
exact n'a pas été mémorisé et ne peut pas être reconstitué comme un choix historique
à partir du seul ISRC, partagé par plusieurs éditions.
L'historique affiche cette limite, les futurs choix et l'indicateur « Titre différent »
si la proposition ne porte pas le titre de la cible. Les propositions et la
confirmation montrent le même indicateur.

Seule une nouvelle décision utilisateur explicite depuis cet historique peut
remplacer un ISRC attribué par ce rattrapage. La copie cloud personnelle compare
ancien ISRC attendu et révision avant remplacement ; aucune modification des
métadonnées personnelles, de l'audio, du cache global ou des autres utilisateurs.
La confirmation distante précède la mise en cache locale et son choix historique.
Un ancien serveur refuse de fait ce remplacement via la conservation du code ;
le client conserve alors sa valeur locale et signale l'échec. Les flux ordinaires
et automatiques continuent de préserver tout ISRC connu.
