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
