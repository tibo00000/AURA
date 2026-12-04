# Comparaison musicale et frontières techniques

## Politique commune
La comparaison métier est pure, déterministe, sans réseau ni base de données.
Elle retourne `strong`, `approximate`, `distinct`, `conflict` ou `unknown`.
Les décisions explicites de liaison/distinction restent prioritaires.
Deux ISRC valides égaux sont une preuve forte, indépendamment du fournisseur ou
de l’album. Deux codes valides différents sont distincts ; avec une même référence
fournisseur ils sont contradictoires. Aucune ressemblance textuelle ne neutralise
cette différence. Une référence exacte est forte lorsque ses codes ne sont pas
contradictoires. Sans preuve forte ni contradiction, le repli propre au parcours
peut produire une correspondance approximative ; sans preuve, résultat inconnu.

Les codecs AURA et aliases gardent leur rôle technique. Aucun equals/hashCode de
Track, clé primaire, favori, événement, occurrence, job, cache ou autorisation
n’utilise l’ISRC comme nouvelle identité. Aucune fusion ou suppression de catalogue.
Un choix audio explicite conserve la cible musicale et son ISRC.

## Index et ambiguïtés
Les index ISRC sont multivalués ; toutes les éditions et ressources sont conservées.
Les normalisations et clés sont préparées hors des boucles de rapprochement.
Les pistes sans code ne relient jamais transitivement deux groupes de codes
valides différents. Les rapprochements approchés restent des décisions par paire,
avec ambiguïtés conservées pour les parcours demandant une confirmation.
Un import sans source associée qui rencontre une référence contradictoire échoue
avant création de playlist ; le flux associé garde sa confirmation existante.
Les écritures conservatrices ne changent jamais un code connu pour résoudre le conflit.

## Disponibilité et sauvegarde
Un enregistrement équivalent peut fournir une ressource à écouter ; son ID/URI réel
reste celui utilisé pour l’accès. Cette équivalence ne prouve pas qu’un fichier
précis est sauvegardé. Les suppressions, uploads, jobs et contrôles d’accès gardent
leurs identifiants techniques. source_isrc d’une occurrence n’est pas le code du
Track audio différent qui lui est lié.

## Découverte et mélanges automatiques
La nouveauté est évaluée par ISRC lorsqu’il est connu. Les codes différents peuvent
être proposés malgré un titre/artiste identique ; en absence de code le repli
historique reste disponible. Les codes connus associés au même libellé empêchent
qu’une ligne sans code serve de pont entre enregistrements distincts.
Les mélanges automatiques mix/favoris gardent un représentant par code valide,
avec repli ID si absent. Cette sélection ne s’applique jamais aux queues ou
playlists manuelles et ne modifie aucun favori.
Les profils de découverte peuvent transmettre des `known_tracks` facultatifs
(ID, titre, ISRC), pour associer les codes aux libellés sans nouvelle requête.
Les profils hérités sont acceptés ; aucun enrichissement ou backfill n’est déclenché.

## Vérification et parité
Les fixtures `contracts/fixtures/isrc.json` fixent la politique Python/Kotlin et
les cas de non-transitivité, de conflits, de choix utilisateur et de ressources.
La vérification Android conserve tests fonctionnels et benchmark 50k obligatoire.
La parité Rust/TypeScript reprend la même politique dans le ticket #6 ; aucune
modification du checkout Tauri ni dépendance bloquante.

## Admission et cycle de vie des ressources préparées

Une occurrence préparée dans la file interne peut lire une autre ressource dans
les contextes de recherche, artiste, album et file prioritaire. L’admission exige
le contrôleur interne réel, une occurrence stable présente dans la file, une
session inchangée et une source issue des inventaires autorisés Room/cloud.
Les contrôleurs externes ne peuvent pas fournir cette preuve par leurs extras.
Le mediaId, les métadonnées et les favoris/historique restent ceux de la cible.

La provenance automatique doit être distinguée d’un lien explicitement confirmé,
y compris dans une file prioritaire dont le contexte peut être une playlist.
Une révision facultative en mémoire sur QueuedTrack est nécessaire à cette distinction
et à la détection d’un remplacement conservant le même ID/URI ; null désigne un choix
non automatique. La révision décrit les métadonnées de ressource, sans certification audio ;
les champs existants de ressource portent l’ID audio réel, aussi pour une copie
locale. Track, les contrats API et les schémas persistés restent inchangés.
Un remplacement explicite de la cible est prioritaire sur une équivalence
antérieure ; cette intention locale est conservée par compte, sans synchronisation.

Les liaisons automatiques sont réévaluées lorsque les inventaires changent. Une
source retirée n’est pas réutilisée ; une source indisponible interrompt sa lecture
sans supprimer la cible. Les liaisons de session précédente sont invalidées.
La restauration repart des métadonnées cibles et résout les ressources depuis les
inventaires courants ; aucun URL ou droit cloud n’est conservé dans le snapshot.
La file prioritaire garde sa politique de non-persistance existante.

## Publication des index dans les interfaces

Les constructions complètes sont exécutées sur Dispatchers.Default, une fois par
snapshot de données et de compte pour leur écran propriétaire. Les lignes ne
construisent aucun index. Un résultat obsolète ou d’un autre compte n’est jamais
publié ni utilisé pendant le remplacement des données ; les calculs obsolètes
sont annulés. Les index sont multivalués et aucune indexation globale bloquante
n’est ajoutée au démarrage.
