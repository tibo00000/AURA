# Album complet et nuages en contour

## Périmètre

Lot `AND-ALBUM-CLOUD-001`, base main `e95b6bd2` (0.12.2/code20).
L'utilisateur a validé la disposition et choisi le cloud AURA, puis demandé
le remplacement des nuages remplis par ceux en contour de la proposition.

La page album possède une lecture sans texte « Play », un bouton aléatoire et
le nuage du téléchargement global. Le compteur reflète les titres effectivement
présents dans la bibliothèque cloud privée. Les occurrences répétées comptent
dans l'album, mais une référence musicale identique n'est demandée qu'une fois.
Une présence dans le cache global, un job terminé ou un fichier de découverte
encore masqué ne suffisent pas à afficher une validation complète.

WorkManager conserve une demande unique par compte et album, sans jeton dans ses
entrées. Le worker recharge la version canonique, réutilise les fichiers déjà
possédés et soumet séquentiellement les références restantes au circuit existant.
Le backend conserve ses protections contre les doublons et gère l'acquisition.
Un changement de compte bloque les soumissions et les écritures tardives ; les
jobs affichés dans le suivi doivent être prouvés par une réponse authentifiée de
la session courante. Une reprise réseau est bornée et un échec reste relançable.
Les choix de version utilisent le dialogue existant.

La liste canonique reste affichée même si quelques pistes sont déjà locales.
Les métadonnées de bibliothèque sont prioritaires à l'affichage pour un même ID :
titre, artiste, album, favori et ISRC. Le snapshot d'acquisition reste indépendant.
Les associations audio, crédits structurés et corrections persistées ne sont pas
réécrits par cette composition. La requête transmet l'ISRC à la fusion existante.

Le backend parcourt la pagination Deezer sur l'origine configurée, sans suivre
une URL `next` fournie par le tiers. Les pages vides/répétées, erreurs tardives
et incohérences avec le nombre de pistes annoncé refusent une liste tronquée.
Le polling Android traite aussi les jobs absents de sa fenêtre des plus récents.

Les nuages des composants Android et partagés utilisent `AuraCloudIcons` :
disponibilité, téléchargement, envoi et validation restent distincts. Les tracés
Lucide et leurs adaptations sont en contour ; leur licence ISC est embarquée
dans les ressources partagées. Aucun nouveau paquet logiciel n'est ajouté.

## Vérification

Les tests couvrent les références homonymes distinctes, les doublons d'ID, le
cache global sans possession, la reprise partielle, l'annulation, le changement
de compte pendant HTTP, la conservation de métadonnées manuelles et de l'ISRC,
les jobs concurrents/historiques et la validation complète du cloud privé.
La pagination est testée sur 203 titres, avec une URL `next` étrangère, pages
malformées, absence de total, répétition et timeout tardif.

L'interface est vérifiée avec le rendu natif Robolectric aux largeurs 411 dp
et 320 dp, dont un texte agrandi à 1,3. Les captures non animées de repos,
validation et choix de version sont inspectées. Les états de préparation et
leurs actions sont testés fonctionnellement. La capture PixelCopy n'étant pas
disponible dans cet environnement, les tests utilisent la capture native
compatible ; sa tentative n'a pas changé l'interface produit.

Résultats : 356 tests Android et benchmark 50k dédiés réussis, 49 tests Shared
et 32 tests JVM réussis. Neuf tests ciblés Android et le benchmark ont été rejoués
sur les derniers ajustements ; compilation et lint finaux réussis (0 erreur,
69 avertissements). Backend : 87 tests ciblés réussis ; un contrôle de symlink
est ignoré sous Windows faute de privilège, dans une protection non modifiée.
Les corrections du lint utilisent l'état de session observé, sans suppression
ni baseline. Logs locaux : `scratch/album-cloud/`.

## Actions requises

Déployer le backend contenant `server/app/providers/deezer/client.py` et
`server/app/services/album_service.py`, puis construire et installer/publier le
client Android mis à jour. Aucun SQL distant, changement de configuration ou
migration Room : le schéma reste en version 14. La version 0.12.2/code20 est
conservée pendant ce développement, à incrémenter seulement à la prochaine
publication effective. Aucun déploiement, APK de livraison, installation native,
push Git ou téléchargement audio réel n'est réalisé par ce lot. Les tests sur
téléphone restent une validation ultérieure ; le client Tauri est préservé.
