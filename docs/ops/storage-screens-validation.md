# Stockage Android — validation du 9 décembre 2026

## Périmètre

`AND-STORAGE-001` reprend la proposition approuvée : deux accès depuis Paramètres,
Cloud AURA et Sur ce téléphone, listes sobres, recherche/tri et menus par fichier.
Le volume cloud correspond aux fichiers AURA et aucune limite virtuelle de 20 Go
n’est présentée comme une capacité réelle du VPS. Les titres « à sauvegarder »
ne sont pas présentés comme une file d’envois planifiés.

Le nettoyage utilise un chemin distinct de l’ancien `removeLocalFile` : la fiche,
les crédits, ISRC, favoris, playlists et associations cloud restent en place.
Seuls la copie physique et son lien local sont retirés ; le type de disponibilité
local est mis à jour dans la même transaction Room immédiate.
Le reste des clients et des chemins existants de suppression est inchangé.

## Vérifications fonctionnelles

- 17 tests ciblés réussis, puis 384 tests Android complets réussis, aucun échec,
  erreur ou test ignoré. Benchmark de recherche obligatoire réussi dans les deux
  invocations, sans modification de seuil ni du moteur.
- Favoris avec option automatique, union des playlists automatiques, protection
  activée et appartenance ajoutée après l’aperçu : copies conservées.
- Même titre/artiste et même ISRC sous un autre identifiant : preuve insuffisante.
  Copie absente, vide, non synchronisée ou avec conflit ISRC : exclue.
- Inventaire cloud rafraîchi, changement de compte, perte de réseau, génération
  du lien remplacée et ressource locale partagée : suppression empêchée.
- Refus de suppression physique simulé : fichier, lien et disponibilité conservés,
  échec comptabilisé. Suppression réussie sur fichiers synthétiques : fiche complète,
  ISRC, favoris et playlist conservés, aucune opération cloud/outbox créée.
- Tests UI : destinations Paramètres indépendantes, actions regroupées, fichier
  protégé non retirable dans son menu, liste locale accessible sans inventaire
  cloud et actions groupées désactivées en l’absence de preuve.
- Compilation, `lintDebug` et `assembleDebug` réussis ; lint : 0 erreur,
  69 avertissements. Vérification complète terminée en 12 min 8 s.
- Après précision finale du dialogue sur les seules copies locales, quatre tests
  UI et le benchmark sont rejoués avec succès, puis le candidat est reconstruit
  (`storage-copy-final.txt`, 2 min 59 s). Le moteur de nettoyage reste inchangé
  depuis la suite complète ; cette dernière reste archivée dans
  `scratch/settings/storage-suite-result.json`.

L’API actuelle `/me/sync/files` ne liste que les fichiers `.audio` réguliers,
présents et non vides (`_list_playable_sync_files`). Le nettoyage demande un nouvel
inventaire avant exécution ; aucune requête de téléchargement audio n’est utilisée
pour établir cette preuve. Une modification distante après la réponse serveur
reste une limite de toute vérification ponctuelle sans verrou distribué.

Les liens partagés et chemins de fichier hors du dossier de téléchargements
interne AURA sont exclus. Les URI MediaStore sont supprimées seulement si Android
l’autorise ; un refus est rapporté, sans contourner les permissions de l’OS.
Le nettoyage par fichier conserve aussi les téléchargements automatiques.
Un retrait individuel sans copie cloud exige un avertissement explicite.

## Livraison et revue native

Version 0.12.2 / code 20 et Room 14 conservés. Les journaux locaux se trouvent dans
`scratch/settings/storage-compile.txt`, `storage-targeted.txt` et `storage-final.txt`.
Installation USB autorisée dans le chat, effectuée sur **OnePlus CPH2465,
1080 × 2400**, sans effacement des données. Revue du cloud, menu par fichier,
téléphone et récapitulatif de nettoyage ; aperçu initial de **794 fichiers / environ
3,7 Go**, puis **795 fichiers / environ 3,7 Go** sur le candidat final, annulés.
Aucun fichier réel supprimé, aucune lecture, acquisition ou
sauvegarde cloud volontairement lancée pendant les contrôles.

Contrôle à police normale et **130 %**, puis réglage initial **1.0** rétabli ;
mode sombre initial conservé. Le bandeau ISRC global et les libellés de navigation
existants se répartissent peu harmonieusement à 130 %, hors du périmètre de ce lot.
Les listes et actions propres au stockage restent utilisables.

Candidat fixe : `C:\Users\thiba\Desktop\AURA-builds\Aura.apk` et son
`Aura.apk.sha256`. Signature vérifiée avant copie et installation, identique au
certificat historique :

`9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`

SHA-256 identique entre sortie Gradle, copie livrée et APK relu depuis le téléphone :

`7667f09cee42b1d129246af4b94e555ef079df72efca46764f1be9e186662122`

Reçu local : `scratch/settings/storage-verification.json`. Captures de référence
dans le dossier du chat : `storage-reviewed-cloud.png`,
`storage-reviewed-cloud-menu.png`, `storage-reviewed-phone.png`,
`storage-reviewed-cleanup.png`, `storage-reviewed-cloud-font130.png`,
`storage-reviewed-phone-font130.png`, `storage-reviewed-cleanup-font130.png`.
Le dialogue rappelle explicitement que les copies sont retirées du téléphone et
que les fichiers restent accessibles sur le VPS. PRODUCT.md et DESIGN.md indexent
désormais les références existantes, sans changement du système visuel canonique.

## Revue finale

Revue indépendante Impeccable, puis verdict **`ship` sur les trois corrections** :
contrôles Retour/Actualiser présents, portée du retrait local explicite dans le
dialogue normal/130 %, indices PRODUCT.md/DESIGN.md reliés au système existant.
Les contrôles ont été confirmés par comparaison directe des pixels des PNG ADB :
l’absence apparente dans certaines présentations d’image provenait de l’outil
d’affichage, pas du fichier capturé. Aucun pixel de preuve n’a été modifié.
Le verdict ne prétend pas résoudre les défauts préexistants du bandeau global.

## Actions requises

Aucune pour le test sur ce téléphone. Aucun backend, SQL distant ou réglage serveur
nécessaire. Une diffusion OTA reste une livraison distincte ; aucun push ni
publication effectués pour ce lot.
