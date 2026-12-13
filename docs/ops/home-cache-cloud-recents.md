# Accueil conservé et acquisitions cloud : validation

## Périmètre

Branche `fix/home-cache-cloud-recents`, base `b15fec98`. Contrat :
`docs/architecture/home-state-and-cloud-recency.md`. Cache de session partagé,
sections indépendantes, profils mutualisés hors affichage, disponibilité des mix
relue avant lecture. Aucune échéance UI de cinq secondes. Les demandes de relecture
pendant un GET ne sont pas perdues ; compte et renouvellement clôturent l'ancienne
génération. Les modifications de métadonnées/ISRC ne deviennent pas des acquisitions.

## Vérifications automatiques

- Backend Windows :683 réussis, deux tests de liens symboliques ignorés faute de
  privilège Windows ;49 ciblés finaux réussis, dont la nouvelle route authentifiée.
- Backend Linux :686 réussis, zéro ignoré, image isolée sans accès réseau externe.
- PostgreSQL17.12 jetable : migrations privée initiale et nouvelle, anciennes et
  nouvelles assertions réussies. ISRC facultatif, dates absentes conservées,
  événements périmés ignorés, RLS et droits après remplacement de RPC contrôlés.
- Le contrôle automatique avait refusé le transfert SQL initial. Après accord
  « Oui, tester sur le VPS isolé », le test a utilisé `--network none`, tmpfs et
  des données synthétiques ; le conteneur a été supprimé, sans base de production.
- Android final :421 fonctionnels réussis, zéro ignoré ; benchmark dédié réussi,
  index50k2933ms, préfixe35ms, multiterme18ms. Seuils et moteur inchangés.
- Deux nouvelles fixtures ont d'abord échoué : jeton synthétique expiré et ID
  MediaStore identique pour30 liens. Horloge de test fixée et IDs uniques ; une
  relance complète a réussi. Le code d'authentification n'a pas été affaibli.
- Contrat partagé :49 tests JVM réussis. Lint :0 erreur,68 avertissements et3 infos,
  identiques au socle. Assemblage ciblé Android réussi.

## Activation autorisée

Accord nominatif « Oui, appliquer et activer pour le test » reçu. Migration locale
`20261213132426_cloud_acquisition_recency.sql` appliquée à AURA production sous
`20261213135319/cloud_acquisition_recency`. Colonne timestamptz, ISRC nullable,
index, RLS, lecture propriétaire, absence d'écriture/RPC client et SECURITY INVOKER
contrôlés conformes. Après réconciliation :1209 audios disponibles, dont26 sans
ISRC, zéro acquisition historique artificiellement datée.

Image backend `sha256:539955ed46193ac9b41344ded50a3e5f7f9fe0d1736d5bec7a598d7e9264fbbf`,
tag `aura-api:home-cloud-recents-20261213`. Manifest70 modules vérifié avant/après,
santé200, routes privées401 dont `/me/catalogue/audio/recent`. Commande, volumes,
environnement, autres conteneurs et OTA conservés. Garder l'override actif
`/root/aura-home-verification-20261213/compose.artist-exploration.json` ainsi que
les overrides historiques qu'il complète.

## Téléphone

Après demande « mets sur mon tel et vérifie », candidat livré à
`C:/Users/thiba/Desktop/AURA-builds/Aura.apk`, signature vérifiée puis SHA-256
identique en sortie Gradle, copie livrée et APK réellement installé sur CPH2465 :
`d63cbac99fb98af6809b339e9474e27579bdebcd4f1a333f644a2cac242f9d40`.
Taille94088105 octets ; certificat
`9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`.
Version0.14.0/code22 et Room14 conservées, aucune publication OTA.

Les contrôles ont repris après déverrouillage puis rebranchement confirmé :

- Trois retours Recherche → Accueil : cartes conservées, aucun nouveau squelette.
  Captures dès le retour pendant la transition ; les durées ADB ne sont pas une
  mesure de latence de rendu. Vérification discrète quand le cache est périmé.
- Exploration ouverte :30 titres, liste et accès à la préparation présents,
  explications de couverture absentes de la page principale. Préparation réelle
 30/30 consultée et refermée, sans renouveler ni acquérir.
- Acquisitions cloud : état vide réel, aucun message d'erreur ni classement selon
  la modification Room. Les anciens audios sans date ne remontent pas comme nouveaux.
- Wi-Fi et données mobiles temporairement coupés : contenu conservé, connexion
  nécessaire affichée, lecture désactivée. Les deux états initiaux1/1 sont rétablis
  dans un finally ; après restauration, confirmation obtenue et lecture réactivée.
- Aucun FATAL EXCEPTION du processus AURA testé. Lecture et file non actionnées,
  volume et police système inchangés. Les deux fichiers temporaires du téléphone
  ont été supprimés par leurs chemins exacts.

Preuves locales sous `scratch/home-cache-cloud-recents` du workspace principal :
`phone-installation.json`, `phone-navigation.json`, `phone-network.json`,
`phone-final-check.json`, captures et logs. Aucune extraction de JWT ou base Room.
Clients Tauri/JVM non modifiés ; champs API additifs. Aucun push Git.

## Actions requises

Aucune pour ce test : migration et backend actifs, candidat installé et contrôlé.
Une éventuelle publication OTA fera l'objet d'une demande distincte et du cycle
normal de release (version, notes utilisateur, signature et SHA).
