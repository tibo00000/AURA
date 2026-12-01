# Mix hebdomadaire — publication 0.8.0

Demande utilisateur explicite de tester puis publier backend et application,
réitérée par « continue jusqu'à publication ». Périmètre personnel Android ;
aucune migration distante, installation native ou publication GitHub exécutée.

## Vérification

- 502 tests backend réussis sur Python 3.12.15/Linux dans l'image candidate,
  réseau Docker désactivé et connexions externes interdites par le harnais.
  Aucun volume de production ni credential n'est monté dans les tests.
- 499 tests réussis sous Windows avant ajout du contrôle de cycle de vie ;
  deux contrôles symlink ignorés Windows sont bien exécutés et réussis Linux.
- 24 tests Android ciblés : crédits et corrections manuelles, lecteurs de playlists,
  file Media3 et deux scénarios Compose natifs du mix. Les deux tests UI sont
  rejoués après intégration du thème sombre et captures inspectées.
- 12 tests Shared Desktop réussis ; lint Android : zéro erreur, 69 avertissements.
- Simulation complète : trente admissions synthétiques, reprise avec une nouvelle
  instance du worker, plafond de deux jobs, persistance avant admission,
  conservation des invités et aucune exposition avant trente paires disponibles.
- Vérifications d'isolation propriétaire/JWT, renouvellement du lundi, doublons,
  fichier supprimé, réponse SQL incertaine et liaison de cache personnelle.
- Aucun audio réel utilisé pour les tests. La qualité subjective et l'écoute sur
  téléphone sont laissées à l'essai quotidien utilisateur après mise à jour.

## Backend

Image dérivée hors réseau du runtime déjà déployé, avec le code candidat et le
seul ajout de `tzdata==2026.6`. `yt-dlp==2026.11.23` conservé.

- Base : `sha256:95cd77e162d4f08480a88e61fbc59e3fed7f0feba1d762b905af218830261c3e`.
- Image publiée : `aura-api:weekly-0.8.0-20261202`,
  ID `sha256:1d297a096643fb99a9bee97d275a4f258986c3977e75e476ac704b4efc772d10`.
- Nouvelle surcharge `/root/aura-weekly-0.8.0-20261202/compose.weekly.json` : image uniquement.
- Comparaison stricte des configurations résolues avant arrêt, vérification des
  variables runtime, commandes et volumes ; aucune modification de configuration métier.
- Aucun job queued/running lors du préflight. Ancien processus arrêté avec succès
  avant la recréation, nouveau conteneur sain ; Uvicorn garde un seul worker.
- Santé publique 200, mix et fichiers privés anonymes 401 ; contrat OpenAPI vérifié.
- Identifiants des autres conteneurs inchangés. Aucun redémarrage Caddy ni autre service.

Les reçus `candidate.json`, `deployment.json` et la configuration résolue précédente
restent dans le répertoire privé VPS ci-dessus. La configuration complète contient
des secrets runtime : ne jamais l'exporter dans Git ou les journaux. Pour un retour
arrière, utiliser la configuration précédente, les mêmes volumes et `--no-build`,
après arrêt complet du nouveau processus ; ne pas superposer les workers.

## Android et OTA

APK `com.aura.music`, 0.8.0/code 14, construit via `:androidApp:assembleDebug` ;
signature v2 vérifiée, certificat SHA-256 historique
`9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`.
93 120 565 octets ; SHA-256
`d1387a9af9cd21c4668399852e80e41138cf8f01f18b67e8ec08a53f848783d9`.

APK immuable `/app/updates/aura-0.8.0.apk`, puis bascule atomique de `version.json`
avec les notes utilisateur ; seuil minimal 2 conservé. Ancien descripteur sauvegardé
dans `previous-version.json`, reçu `ota.json`, dans le même répertoire privé VPS.
La version, les notes et le SHA du téléchargement public ont été vérifiés le
2026-12-02T00:18:37+01:00. Santé publique 200 et accès privé anonyme 401 confirmés. Aucun APK installé automatiquement sur téléphone.

Action utilisateur : Paramètres → Vérifier les mises à jour, installer 0.8.0 puis
ouvrir l'accueil connecté pour inscrire le profil et lancer le premier mix.
Les renouvellements suivants sont préparés côté serveur le lundi à 06:00 Europe/Paris,
selon le dernier profil envoyé et l'inventaire cloud courant. La carte ne s'ouvre
qu'à disponibilité du lot entier ; un manque de nouvelles sources fiables laisse
le mix indisponible et propose un nouvel essai. Aucune durée fixe de préparation
n'est promise.
