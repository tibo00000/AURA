# Accueil Android — validation du 8 décembre 2026

## Livraison de test

`AND-HOME-VISUAL-001` reprend la proposition approuvée : Reprendre puis mix,
mosaïques réelles, favoris orange/graphite et lignes récentes avec cœur/menu.
Les détails pendant la création ouvrent `WeeklyProcedureScreen`, sans nouvelle
demande d’acquisition. Aucun contrat serveur ou modèle musical ne change.

Le client reste en **0.12.2 / code 20**. Installation USB explicitement autorisée
dans le chat, effectuée sur **OnePlus CPH2465, 1080 × 2400** par remplacement de
l’app existante, sans effacement de ses données. Pas de publication OTA.

## Vérifications

- 9 tests Android ciblés réussis : `WeeklyMixUiTest` (8),
  `HomeRecentTracksUiTest` (1), puis benchmark 50k obligatoire réussi.
- Tests rejoués après l’ajustement final de typographie ; `assembleDebug` réussi.
- `lintDebug` réussi : 0 erreur, 69 avertissements existants. L’ajustement final
  remplace uniquement le rôle typographique du titre par `titleLarge` (Outfit).
- Cas incomplet/doublonné : aucune commande de lecture ; détail accessible sans
  lecture, ouverture de liste, renouvellement ni acquisition.
- Ligne récente : favoris, playlist et file d’attente conservent la même instance
  de piste et son ISRC, sans lancer la lecture ; toucher la ligne la lance.
- Téléphone : vraies mosaïques des playlists et du mix, titre normal sur deux
  lignes, cœur/menu sur les quatre titres récents. Menu vérifié : file, playlist,
  artiste et album. Aucun de ces ajouts n’a été exécuté sur les données du compte.
- Procédure complète ouverte sur téléphone : profil, recherches, graines et
  sections des radios reçues visibles. L’expansion des radios est aussi couverte
  par le test UI existant.
- Police système temporairement à 130 % : les composants d’accueil restent
  lisibles et les actions accessibles par défilement. La navigation globale
  existante répartit ses libellés sur deux lignes, hors du périmètre de ce lot.
  Réglage initial **1.0** rétabli ; mode sombre initial conservé.
- Aucun lancement de musique, renouvellement de mix ou téléchargement audio
  effectué pendant ces contrôles sur téléphone.

## Intégrité du candidat

Candidat fixe : `C:\Users\thiba\Desktop\AURA-builds\Aura.apk` et
`Aura.apk.sha256`. Sortie Gradle, copie livrée et APK relu depuis le téléphone
ont la même empreinte SHA-256 :

`3f200481a3c902421f6caa79f5a9a5e89049f8903c71e87a6078c0c299c8f06a`

Signature vérifiée et identique à l’installation précédente :
`9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`.

Les journaux locaux sont dans `scratch/home-visual/` (compilation, tests, lint,
assemblage et reçu de vérification). Captures réelles dans le dossier de revue
de ce chat : `home-final-ready.png`, `home-final-recent.png`,
`home-recent-menu.png`, `home-procedure-radio-list.png` et
`home-large-font-loaded-recent.png`. Le mix était prêt sur le compte ; l’état de
création est également vérifié en environnement UI simulé, sans provoquer une
nouvelle génération uniquement pour la capture.

## Actions requises

Aucune pour le test sur ce téléphone. Aucun redéploiement backend, SQL distant,
changement de configuration ou mise à jour des autres clients nécessaire.
Une diffusion OTA éventuelle reste une livraison distincte.

## Correctif du 8 décembre — FIX-HOME-STATE-001

Après retour utilisateur, le masque arrondi de la colonne de reprise est retiré ;
les arrondis des images sont conservés. Les sous-titres ne perdent plus le bas
de leur première lettre.

Le chargement initial du mix affiche un squelette shimmer sans texte visible,
compteur ni action ; libellé d’accessibilité « Chargement du mix ». Le modifier
shimmer partagé anime au dessin avec une seule brosse pour les éléments de la
carte. La progression n’apparaît que pour `pending` ou `preparing` confirmés par
le serveur. L’absence de réponse, une erreur, un état inconnu/non initialisé ou
un état prêt incomplet ne sont jamais transformés en préparation par le client.

Validation : 11 tests UI réussis, puis 2 cas ciblés rejoués après intégration du
modifier animé ; benchmark obligatoire et assemblages réussis. Couverture des
transitions chargement → prêt, attente → préparation, erreur/états inconnus,
et interdiction de lecture des mix incomplets conservée. Contrôle physique sur
CPH2465 : squelette initial, mix existant ensuite prêt et sous-titres non rognés.
Captures : `home-state-fixed-loading.png`, `home-state-fixed-ready.png`.

Candidat fixe remplacé après vérification de signature ; SHA-256 identique entre
sortie Gradle, `C:\Users\thiba\Desktop\AURA-builds\Aura.apk` et APK relu depuis le
téléphone : `2deb4a3f40c74a00b109402a2e79b71cf7488a583ff682b3fb8766076015c5f1`.
Version inchangée en 0.12.2/code20. Journaux `scratch/home-visual/state-shimmer.txt`
et `state-shimmer-final.txt`. Aucun audio, changement serveur, SQL distant ou OTA.
Paramètres seulement consultés et capturés pour la prochaine revue, sans mutation
de leurs valeurs ; aucune action externe requise pour le test sur ce téléphone.
