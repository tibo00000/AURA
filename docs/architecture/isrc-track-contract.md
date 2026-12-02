# ISRC sur Track

Statut : décisions produit validées le 2026-12-02 ; contrat L1 vérifié localement, en attente de validation utilisateur.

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
- Le JSON serveur existant conserve `recording_metadata.isrc` comme stockage de
  la cible. `isrc` au niveau de la réponse est une projection, pas une deuxième
  valeur modifiable. L'exposition effective et la fusion serveur relèvent de L2.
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
limité via les transitions existantes. L2 attend la validation explicite de L1.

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
applicatifs et la projection serveur sont suivies dans L2/L3. Les constructeurs
qui ne reçoivent pas encore de code restent inconnus jusqu’à ces lots.

Les fixtures communes `contracts/fixtures/isrc.json` sont consommées par Python
et Kotlin ; elles fixent aussi les cas musicaux destinés aux lots suivants.
