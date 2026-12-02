# Conservation des métadonnées AURA

## Périmètre du correctif

Les crédits et métadonnées cloud sont des données AURA, indépendantes des tags MP3.
Une fusion automatique n'écrit pas dans l'audio, ne crée pas de correspondance
d'enregistrement et ne modifie ni `track_id`, ni les associations audio/playlists.
Elle intervient uniquement dans le contexte d'une référence déjà sélectionnée.
Les alias exacts du codec existant restent les seuls alias de cache autorisés.

## Fusion automatique

- L'identité d'un artiste est son ID structuré, jamais son nom. Les noms contenant
  une virgule ne sont pas découpés ; aucun rapprochement Spotify/Deezer par nom.
  Une indication ne contenant qu'un libellé garde ce libellé, sans inventer une
  nouvelle identité artiste depuis le nom. Les anciennes clés album sont conservées
  comme regroupements historiques, jamais utilisées pour lier des enregistrements.
- Conserver l'ordre et les identités déjà connus. Une liste partielle ne supprime
  aucun crédit. Ajouter les nouveaux crédits seulement si la liste est vide ou
  partage une identité exacte avec les crédits connus. Deux listes disjointes
  restent distinctes : conserver la liste existante, sans fusion spéculative.
- Conserver un rôle `primary` ou `featured` déjà établi ; un `performer` peut être
  précisé en `featured`. Le principal ne change pas sur une réponse partielle.
- Les crédits manuels et `artist_correction` sont prioritaires, même si un
  catalogue renvoie une liste plus longue. Les champs scalaires non vides sont
  complétés, jamais remplacés par une fusion automatique.
- Préserver les champs explicitement effacés manuellement. Le PUT manuel garde
  sa sémantique de remplacement explicite, y compris retrait volontaire de crédits.
- Appliquer les fusions de JSON sous le verrou de stockage existant. Lire la
  copie personnelle courante sous ce verrou avant toute publication.
- Une liaison automatique de cache ne remplace pas un fichier personnel existant.
  Si ses octets diffèrent du cache, refuser cette liaison sans toucher à la paire.
  Le remplacement audio explicitement demandé garde son chemin dédié.
- Room utilise les seuls IDs exacts, conserve les crédits manuels et refuse un
  plan si les crédits ont changé entre préparation et application transactionnelle.
  Une ancienne identité sans correspondance exacte reste conservée ; les crédits
  ne sont pas rattachés par simple égalité du libellé. Des IDs de deux catalogues
  peuvent désigner le même artiste : une correspondance confirmée est nécessaire,
  sans création de correspondance dans ce correctif.
- Le lecteur de playlists conserve le rôle Deezer `Featured` lorsqu'il est fourni.
  Un autre rôle ou un rôle absent reste `performer` après le premier crédit ;
  aucun invité n'est inféré depuis le titre ou le nom d'artiste.

## Provenance additive

`metadata_provenance` est un objet JSON serveur : clé de champ vers liste de
sources stables, dédupliquées et bornées à huit. Pour les artistes, la clé est
`artists:<ID>`. Les champs historiques sans provenance sont `legacy_unknown` ;
on ne leur invente pas une origine Deezer. Les sources nouvelles distinguent
fiche Deezer exacte, import/indication de téléchargement, cache natif, upload
personnel, transition et édition manuelle (`manual`). Seules les données acceptées
reçoivent une provenance. Les informations d'identité fournisseur des crédits
restent présentes. Le cache natif ne reçoit pas les corrections personnelles.

## Champs d'enregistrement additifs

`recording_metadata` conserve, lorsqu'ils sont présents et valides sur une fiche
Deezer exacte : `isrc`, `release_date` (jour ISO), `disk_number`, `track_position`,
`is_explicit`. Faux pour explicite est une valeur connue, pas un champ manquant.
Le champ `isrc` racine des réponses est une projection de `recording_metadata.isrc`.
La normalisation et la conservation suivent le [contrat ISRC](isrc-track-contract.md).
Un remplacement audio conserve également le code inconnu ; il n’enrichit pas la
cible depuis la nouvelle source et ne publie pas les corrections privées dans le cache.
Les valeurs absentes/invalides restent inconnues. Ces champs sont complétés sans
écraser une valeur existante. Un ISRC n'est jamais une clé de fusion audio.

Le JSON cloud/cache retourne ces objets additionnels sans modifier les anciens
champs ; les anciens clients les ignorent. Le [contrat ISRC](isrc-track-contract.md) définit leur transport typé facultatif
et le stockage Room v11 en L1. Les projections et fusions backend sont implémentées en L2 ; la capture/sync
Android relève de L3 ; la conservation serveur ci-dessus reste applicable. Aucun BPM n'est utilisé comme preuve d'ambiance ni ajouté aux tags.

## Vérification et activation

Les tests utilisent des métadonnées synthétiques et des octets factices locaux :
cache partiel/complet, import Spotify, acquisition Deezer, playlist, rôles,
homonymes, corrections manuelles, reprise, concurrence et invariance des fichiers.
Aucune acquisition audio réelle. Aucun rattrapage massif automatique de l'ancien
cache : la correction concerne les futures fusions, pas la restauration de
crédits déjà perdus sans source vérifiée.

Activation : livrée avec le mix hebdomadaire Android et le backend correspondant ;
preuves et état de publication dans BUILD.md. Aucune migration distante ni changement
de configuration. Les anciennes bibliothèques ne sont pas réécrites massivement.

L’extension ISRC L2 est implémentée et vérifiée localement ; son activation
requiert la migration nommée dans le contrat ISRC et un redéploiement backend
autorisés séparément. Aucun rattrapage ou déploiement n’est déclenché par L2.
