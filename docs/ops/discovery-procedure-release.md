# Mix parmi les favoris et préparation consultable — 0.12.1

## Livraison

Base `main` 6396f171, incluant la séparation bibliothèque/découverte 0.11.0 et
la revue ISRC 0.12.0. Incrément correctif explicitement demandé par l'utilisateur :
0.12.0/code18 → 0.12.1/code19. Les ajouts demandés avant publication sont intégrés
à ce même candidat ; le premier assemblage sans ces ajouts a été arrêté.

Le mode mix + favoris joue deux favoris puis une découverte. Les deux ensembles
sont mélangés séparément ; les favoris sont réutilisés par cycles si nécessaire.
Le représentant favori prime en cas de recouvrement ISRC. Sans favori, seul le mix
joue. Le shuffle global est désactivé au lancement de ce mode ; l'utilisateur peut
ensuite le modifier. Les identifiants d'occurrence restent uniques et la piste
active n'est pas déplacée par le shuffle.

La provenance `QueuedTrack.isDiscovery` appartient à la session de lecture, sans
effet sur les métadonnées musicales, les droits audio ou la bibliothèque. Deux
étincelles orange marquent les découvertes dans le lecteur et les éléments de file,
y compris après réordonnancement. Les favoris intercalés ne deviennent pas des
découvertes. Les pouces du lecteur s'appliquent aux découvertes.

« Voir la préparation du mix » ouvre une vue du profil artiste proposé, des graines
résolues, des artistes similaires, des radios reçues, des décisions de présélection
et d'admission, et de la sélection finale avec disponibilité. Les longues listes
sont rendues paresseusement. Actualiser consulte seulement le registre privé du
compte courant ; aucun appel fournisseur ni intention d'acquisition supplémentaire.
Les détails complets sont disponibles pour les générations démarrées après cette
mise à jour. Un ancien mix, même en préparation, ne prétend pas disposer d'une
trace complète ; aucune radio n'est reconstituée a posteriori.

## Vérification

- Backend : 636 tests Linux réussis dans un conteneur sans réseau, sans accès aux
  identifiants ou volumes de production ; nouvelle route JWT, isolation A/B,
  absence d'effet de lecture, projection sans source audio, budgets et traces
  d'un véritable passage de sélection vérifiés sur catalogue synthétique.
- Shared : 42 tests réussis, dont cadence sur 30 découvertes et favoris réutilisés,
  absence de favoris, et provenance conservée pendant le shuffle.
- Android : 342 tests fonctionnels et benchmark de recherche dédiés réussis avant
  correction d'encodage du nouvel écran ; les six tests d'interface ont ensuite
  été rejoués avec succès, et le rendu final a été inspecté. Lint sans erreur.
- Les tests existants d'ISRC, de conservation des crédits, de cache, d'acquisition,
  d'appartenance à la bibliothèque et de refus de recommandation sont conservés.

Le premier build d'image a utilisé une référence Docker incorrecte ; il a été
corrigé sans action sur la production. Un test de sélection isolé a ensuite révélé
un couplage inutile à la sauvegarde : la trace est maintenant persistée par le
worker avec son état, après la sélection ou lors d'une suspension. La capture
Android a révélé un encodage Windows incorrect du nouvel écran ; UTF-8 a été rétabli
et les documents concernés ont été contrôlés contre la base Git.

## Exploitation

Les candidats, manifestes de sources et reçus privés sont conservés sous
`/root/aura-discovery-0.12.1-20261206`. L'image précédente est
`sha256:0dc89f7088fd4bbe3b256e82f4b6e600420f5528cb56811b70752c6bf5f299eb`.
Le déploiement vérifie les 63 modules actifs contre la base main, les commandes,
la configuration et les volumes ; il exige l'absence d'acquisition active et
arrête l'ancien worker avant le nouveau. Les autres conteneurs restent inchangés.

Aucune migration distante, modification de configuration ou réécriture audio.
Room 13 et les contrats ISRC de la 0.12.0 sont conservés. Une restauration utilise
l'ancien descripteur OTA et l'image précédente, sans effacement de données Android.
Ne pas supprimer les dossiers privés de déploiement référencés par Compose.
L'écoute quotidienne sur téléphone reste une validation utilisateur après OTA.
Le client Tauri reste hors périmètre de cet essai Android et ses travaux sont préservés.

## Publication vérifiée

Backend publié : `aura-api:discovery-0.12.1-20261206`, image
`sha256:be52a4b015b0647777517f3ef1644d1ad77f16be05fd107946d7a73c45fc7944`.
Préflight : 63 modules actifs conformes à main et aucune acquisition active.
Configuration, volumes et autres conteneurs conservés ; santé 200 et accès
anonyme à la procédure 401. Aucun SQL distant ni acquisition réelle pour les tests.

APK `/app/updates/aura-0.12.1.apk`, 93 841 516 octets, package `com.aura.music`,
code19, certificat historique SHA-256
`9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`.
Empreinte identique en sortie Gradle, staging et téléchargement public :
`aacf6526468f364af21bddffc38b6b9206f148b5bbaad34cf58e1de831a9aa45`.
Le build ciblé final a réussi : tests UI et benchmark, lint sans erreur
(69 avertissements), assemblage Android et 32 tests Bureau JVM. Notes de version,
seuil minimal 2 et configuration API/Auth de production vérifiés.

Publication et contrôle public terminés le 2026-12-06T02:00:46+01:00.
Ancien APK et ancien descripteur conservés dans le staging privé, sans installation
native automatique. Actions utilisateur : installer 0.12.1 depuis les paramètres,
puis renouveler le mix pour disposer de sa trace complète. Consulter ou actualiser
la procédure seule n'acquiert rien.
