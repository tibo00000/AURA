# Paramètres Android — validation du 9 décembre 2026

## Périmètre livré

`AND-SETTINGS-001` reprend la proposition visuelle approuvée le 8 décembre :
liste compacte compte, stockage cloud/VPS, données mobiles, YouTube et ISRC.
Le bouton près du compte signifie « Synchroniser maintenant » ; la synchronisation
reste automatique. YouTube et les mises à jour ont leurs propres sous-écrans.
Les interrupteurs d’activation des services, compteurs techniques et outils
avancés ne sont plus affichés dans les paramètres.

Le contrat est documenté dans `docs/android/screens/settings.md`. Aucun nouveau
champ API ni schéma Room : les deux politiques historiques sont conservées et
normalisées ensemble, sans élargir une permission mobile existante. Les changements
de préférence et leur outbox partagent une transaction SQLite immédiate.
La synchronisation manuelle respecte également le réseau autorisé, tout comme
les statistiques et snapshots. Le réglage ne couvre pas les parcours audio ou
la gestion explicite des fichiers VPS. Autres clients et backend inchangés.

## Vérifications

- 368 tests Android réussis, dont six nouveaux cas réseau/persistance et un cas
  UI couvrant les destinations indépendantes et l’unique interrupteur réseau.
- Rollback préférence/outbox, conservation du curseur, normalisation idempotente,
  refus hors ligne et refus du mobile même avec `force=true` vérifiés.
- Les fixtures de `PlaylistAcquisitionRequestTest` et `PlaylistAssociatedImportTest`
  déclarent maintenant explicitement un réseau autorisé : leurs assertions métier
  restent intactes, le contournement réseau implicite ayant été supprimé.
- `testDebugSearchScalability`, `lintDebug` et `assembleDebug` réussis.
  Lint : 0 erreur, 70 avertissements, dont l’identifiant Android du protocole
  existant et le JavaScript du WebView YouTube conservé.
- Contrôle sur OnePlus CPH2465, 1080 × 2400 : paramètres et sous-écrans YouTube /
  mises à jour visibles, navigation Retour fonctionnelle. À 130 %, les lignes des
  paramètres restent lisibles et les actions accessibles par défilement. Le bandeau
  ISRC global et les libellés de navigation existants ont des retours à la ligne
  peu harmonieux à cette taille, hors de ce lot. Police initiale **1.0** restaurée.
- Aucun bouton de lecture, acquisition, synchronisation ou connexion YouTube
  volontairement exécuté pendant la revue native ; ces callbacks sont vérifiés
  avec les tests simulés. L’installation conserve les données de l’app existante.

Journaux locaux : `scratch/settings/regression-final.txt` et `verification.json`.
Captures du dossier de revue du chat : `settings-installed-main.png`,
`settings-installed-youtube.png`, `settings-installed-updates.png`,
`settings-installed-font130.png`, `settings-installed-font130-footer.png`
et `settings-installed-final.png`.

## Intégrité et installation

Candidat de test : `C:\Users\thiba\Desktop\AURA-builds\Aura.apk` et son
`Aura.apk.sha256`. Signature vérifiée avant copie et installation, identique au
certificat de l’app précédente. Empreinte du certificat :

`9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`

SHA-256 identique entre sortie Gradle, copie livrée et APK relu depuis le téléphone :

`aa667c6122db16ba6f199bd630a206291a8bfad80196f83c367cc2193292b621`

Version **0.12.2 / code 20**, Room **14** conservés. Installation USB autorisée
dans le chat, terminée avec succès après réautorisation ADB par l’utilisateur.

## Actions requises

Aucune pour tester sur ce téléphone. Aucun redéploiement backend, SQL distant
ou changement de configuration requis. Une diffusion OTA reste une livraison
distincte ; aucun push ni publication effectués pour ce lot.
