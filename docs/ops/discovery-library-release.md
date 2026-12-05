# Mix découverte : bibliothèque et avis — 0.11.0

## Périmètre livré

Base `main` 3fb63101, incluant la publication ISRC 0.10.0/code 16. Les
comparaisons musicales restent celles du contrat ISRC existant : l'identité de la
cible est distincte de celle de l'audio associé. Aucun rapprochement par nom seul,
réécriture des crédits, suppression audio ou changement de schéma PostgreSQL.

Les acquisitions du mix portent uniquement dans leur JSON personnel
`library_visible=false`. Elles restent lisibles et réutilisables depuis le cache.
Un ajout explicite, un téléchargement manuel ou le pouce haut rend la référence
visible dans la bibliothèque. Le pouce haut n'ajoute pas aux favoris. Le pouce bas
mémorise un refus par ID et ISRC cible connu ; il n'interdit pas la récupération
manuelle. Un second appui retire ce refus. Une ancienne proposition peut revenir,
avec préférence pour les candidats encore jamais proposés.

La reprise des propositions existantes protège les favoris, références de
playlists, ajouts explicites, fichiers privés et corrections manuelles. Elle
modifie seulement leur visibilité, avec sauvegarde privée préalable.

Android reçoit les commandes d'ajout et d'avis, ainsi que Room 11→12 additive.
Les listes de bibliothèque filtrent les ressources masquées ; l'accès par ID,
la lecture, la recherche en ligne et le cache restent disponibles. Les écritures
de métadonnées tardives ne changent pas l'appartenance à la bibliothèque.
Le client JVM historique conserve sa compatibilité, avec tests de migration.
L'interface Tauri n'est pas modifiée dans cette livraison ; la prise en compte du
nouveau champ de visibilité et les commandes de découverte y restent à porter.

## Vérifications

| Périmètre | Résultat |
|---|---|
| Backend candidat Linux | 612 tests réussis, conteneur sans réseau, sans volumes ou identifiants de production |
| Android | 325 tests fonctionnels réussis et benchmark de recherche 50k séparé réussi |
| Android lint | Aucune erreur ; 69 avertissements restants |
| Shared JVM | 34 tests réussis, dont migration réelle Room 11→12 et conservation de visibilité |
| Bureau JVM historique | 32 tests réussis, dont anciennes migrations |
| Interface | Feuille du mix rendue et inspectée ; ajout et sémantique des pouces testés |
| Données existantes | 30 références contrôlées : seule la visibilité change ; autres métadonnées, SHA-256, taille et inode audio identiques |

Les tests couvrent notamment l'acquisition cachée, l'absence de fuite du champ
personnel vers le cache partagé, la promotion idempotente et isolée par compte,
le véritable chemin de job déjà terminé sans téléchargement supplémentaire,
la réassignation audio manuelle, les protections lors de la reprise, la récurrence,
le rejet et son annulation, et l'utilisation de l'ISRC cible courant malgré un
ancien snapshot de mix. Les API restent authentifiées et vérifient la preuve de
proposition au compte.

Deux lectures directes de StateFlow déjà présentes dans l'index ISRC Compose ont
été remplacées par les méthodes existantes de capture de l'état courant pour
satisfaire lint. Les observations et la vérification du compte après calcul
asynchrone sont conservées.

## Publication et reprise

Publication du backend et d'Android explicitement demandée dans cette conversation.
Backend actif : `aura-api:discovery-0.11.0-20261205-final`, image
`sha256:6b8b852a1eb3dcac8a3899f7990cc646d3cc171bb074bc2b1c9cec9e0885b6ed`.
Les dépendances vérifiées de la 0.10.0, les volumes, la configuration et le
fonctionnement mono-processus sont conservés. Santé HTTP 200 et route du mix
anonyme HTTP 401 vérifiées.

OTA 0.11.0/code 17 publiée le 5 décembre 2026 à 01:03:44 Europe/Paris,
avec `min_supported_version=2`, au chemin immuable
`/app/updates/aura-0.11.0.apk` (93 595 756 octets). APK vérifié par apksigner,
package `com.aura.music`, certificat SHA-256 historique
`9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`.
L'empreinte SHA-256 du candidat, du staging distant et du retéléchargement public
est identique :
`780be0389f6e5b331f87904bdc0973f2d3c3cd87a367ed7f7eb1708002a3ef99`.
L'API cible de l'APK est le serveur HTTPS de production. Descripteur, notes de
version et seuil minimal vérifiés publiquement après remplacement atomique ;
ancien APK et ancien descripteur conservés. Le build ciblé Android, les tests et
lint ont terminé avec succès, sans suppression ni relâchement des vérifications.

Les reçus privés du backend final sont dans
`/root/aura-discovery-0.11.0-20261205-final` ; l'inventaire, les sauvegardes et la
comparaison des 30 références sont dans
`/root/aura-discovery-0.11.0-20261205`. Aucune donnée privée n'est copiée au dépôt.
Une première tentative de déploiement a déclenché la restauration automatique de
l'ancien backend après une erreur du script d'inventaire ; le script corrigé et
la publication finale ont ensuite été vérifiés.

Pour une reprise, conserver les images précédentes et le descripteur OTA sauvegardé.
La restauration d'image n'exige aucune migration SQL. Une restauration des JSON de
visibilité doit être précédée d'une comparaison avec l'état courant pour préserver
les ajouts explicites réalisés depuis la publication. Room 12 reste additive ; ne
pas installer un ancien client par effacement des données.

La validation d'écoute quotidienne sur téléphone reste à effectuer par
l'utilisateur après la mise à jour OTA. Aucune installation native automatique,
aucun audio réel acquis pour les tests et aucun push Git.
