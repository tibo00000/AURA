# Stockage Android

Deux destinations distinctes sont accessibles depuis Paramètres : **Cloud AURA**
(`cloud_sync`, route conservée) et **Sur ce téléphone** (`phone_storage`).
Le cloud affiche l’inventaire privé du VPS, le téléphone les copies locales.
Recherche et tri sont propres à chaque écran. Les actions par fichier sont
regroupées dans un menu : lecture, copie hors ligne, changement de version audio,
suppression cloud ; sauvegarde cloud et retrait local côté téléphone.

Le volume cloud est la somme des fichiers de l’inventaire, pas l’occupation réelle
du disque VPS. L’ancienne limite virtuelle de 20 Go et sa jauge sont retirées.
« À sauvegarder » désigne les fichiers sans copie cloud identifiée ; ce compteur
ne prétend pas représenter une file d’envois. L’envoi reste une action explicite.
Les listes locales restent accessibles si le cloud est indisponible ; une erreur
d’inventaire n’est jamais présentée comme une liste vide confirmée.

## Nettoyage des copies locales

« Libérer de l’espace » prépare une liste et un volume estimé avant confirmation.
Seuls les fichiers ayant une copie cloud fraîche, synchronisée et de taille
positive sous le **même identifiant de piste** sont éligibles. Aucun rapprochement
destructif par titre, artiste, nom de fichier ou seul ISRC. Les conflits ISRC
connus sont exclus. L’inventaire est rafraîchi lors de l’exécution.

Sont conservés : favoris lorsque `auto_download_favorites` est actif, titres de
toute playlist dont `auto_download_playlist_<id>` est actif, et fichiers sans
preuve cloud. Une seule playlist protégée suffit. L’état courant est relu avant
chaque suppression, avec contrôle du compte et de la génération du lien local.
Les ressources partagées entre plusieurs liens sont exclues du nettoyage groupé.

Le nettoyage retire le fichier et son lien local, sans supprimer la fiche Room,
les crédits, ISRC, favoris, playlists ou associations cloud. Les champs locaux
de disponibilité changent dans une transaction immédiate ; aucune mutation
cloud/outbox n’est créée pour retirer une copie physique de cet appareil.
Un refus Android ou un échec de suppression conserve le lien et est comptabilisé.
Les contenus MediaStore dont Android refuse la suppression sont signalés ; aucune
permission de suppression système n’est contournée. Les fichiers internes sont
limités au dossier de téléchargements AURA. Aucun nettoyage ne se déclenche à
l’ouverture d’un écran ou à la génération d’un aperçu.

Périmètre Android uniquement : aucun changement de schéma Room, API, backend ou
client Desktop. Version conservée pendant le développement.
