# Publication AURA 0.13.0 / code 21

## Périmètre

Publication explicitement demandée le 2026-12-10 depuis main `d3aed0c1`.
Depuis la release 0.12.2 (`e95b6bd2`) : album entier vers le cloud, accueil
remanié, paramètres épurés, gestion cloud/téléphone séparée, recherche unifiée
et page de mix avec avis compact et navigation artiste/album.

La création des mix et les statistiques d’écoute gardent leurs contrats actuels.
Room 14, identifiants, ISRC, crédits, associations audio et bibliothèque sont
conservés. Aucun SQL distant ni changement de configuration n’est requis.
Tauri et le client JVM ne sont pas publiés par ce lot.

## Procédure

État initial vérifié : OTA 0.12.2/code20 et backend sain
`sha256:be52a4b015b0647777517f3ef1644d1ad77f16be05fd107946d7a73c45fc7944`.
Le delta applicatif backend depuis la base publiée porte uniquement sur
`server/app/providers/deezer/client.py` et `server/app/services/album_service.py`
pour garantir la pagination complète des albums.

Staging privé : `/root/aura-release-0.13.0-20261210`.
Sources bornées par manifeste SHA-256 ; suite Linux sans réseau, sans secrets
ni volumes de production. Le déploiement contrôle les modules de la base,
l’absence d’acquisition active, la configuration, les volumes et l’arrêt
complet de l’ancien worker avant démarrage du nouveau. Les autres conteneurs
sont conservés. Une erreur de santé déclenche la restauration de l’image.

APK signé avec le certificat historique, manifeste compilé et ciblage de
production vérifiés. Publication d’un nom immuable `aura-0.13.0.apk`, puis
remplacement atomique du manifeste OTA après contrôle SHA-256. Ancien APK et
ancien descripteur conservés. Seuil minimal 2 maintenu.

## Publication vérifiée

Publication contrôlée le 2026-12-10T14:50:42+01:00.
Backend `aura-api:release-0.13.0-20261210`, image
`sha256:9b2319b9c59af4f5f049be8fe660c222b97e9489a93cbfeecf5436eacacbd7fd`.
Les 63 modules de la base publiée ont été vérifiés avant remplacement ; aucune
acquisition active au précontrôle. Arrêt gracieux, configuration, commandes et
volumes conservés, autres conteneurs inchangés. Santé publique HTTP 200 ; mix,
procédure et fichiers privés refusés sans authentification (401).

646 tests backend Linux réussis sans réseau ni volumes de production. Une première
tentative avait échoué faute de fixtures SQL dans l’archive isolée ; le paquet
a été complété puis la suite entière a réussi, sans modification de code.
Les fichiers SQL sont de simples fixtures de test : aucune migration distante.

Assemblage Android versionné et lint réussis : 0 erreur, 68 avertissements et
3 informations. Les vérifications fonctionnelles des lots intégrés restent celles
consignées dans leurs rapports : 401 tests Android avec benchmark avant le dernier
ajustement visuel, puis 17 ciblés et benchmark sur l’avis compact et ses menus.
Les tests Shared/JVM et contrôles natifs précédents sont conservés ; aucune nouvelle
écoute, acquisition audio ou installation native effectuée pour cette release.

APK public `/app/updates/aura-0.13.0.apk`, 93989801 octets,
`com.aura.music`, 0.13.0/code21. Certificat historique SHA-256 :
`9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`.
Empreinte identique entre sortie Gradle, staging VPS et téléchargement public :
`93baa8b9de324506a3baac4263d8cf9931d085c511b18ceb2e12f0cb8477551d`.
Configuration de production comparée à la base, notes OTA identiques à BUILD.md,
seuil minimal 2 conservé. Ancien APK 0.12.2 toujours disponible.

Reçus locaux : `scratch/release-0.13.0/` (build, lint, signature, tests Linux,
manifestes et contrôles publics). Reçus VPS dans le staging privé mentionné plus
haut : `deployment.json`, `ota.json`, `previous-version.json` et
`previous-compose.json`. Conserver ce dossier : son override est utilisé par
Compose. Retour arrière possible vers l’image précédente et le descripteur OTA
sauvegardé, sans effacer les données Android ni supprimer les volumes.

## Actions requises

Installer la mise à jour 0.13.0 proposée dans AURA. Backend et OTA déjà publiés ;
aucune migration ni configuration à appliquer. Les commits sont intégrés à main
localement ; aucun push Git n’est réalisé sans autorisation explicite.
