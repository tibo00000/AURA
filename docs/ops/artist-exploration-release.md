# Publication Exploration artistes — 0.14.0

## Autorisation et périmètre

L'utilisateur a demandé le déploiement backend et une installation téléphone,
puis a remplacé l'installation USB par une publication OTA, téléphone indisponible.
Le candidat est préparé depuis main `bcd8f885`, après la release 0.13.0/code21.
0.14.0/code22 ajoute un second mix ; la découverte de la semaine garde son contrat.
Room14 et seuil minimal2 conservés, aucune migration distante ni variable ajoutée.

## Candidats et contrôles

Backend : archive Git vérifiée de 254 fichiers, SHA-256
`59e567239386c4713350a3ece1198ab32a88c8dc1ee3cdd202a847751c16141a`,
63 modules de référence / 67 modules candidats. Base active attendue
`sha256:9b2319b9c59af4f5f049be8fe660c222b97e9489a93cbfeecf5436eacacbd7fd`.
Staging privé `/root/aura-artist-exploration-bcd8f885-20261211` ; build sans réseau
depuis les dépendances de production et tests Linux sans secrets ni volumes réels.
Préflight : identité/source, santé, absence d'acquisitions queued/running et un worker.
Activation avec arrêt gracieux de l'ancien processus, conservation de la configuration,
des volumes et des autres conteneurs. Une santé incorrecte restaure l'image précédente.

APK : assemblage ciblé, certificat historique, manifeste compilé et configuration
de production vérifiés ; copie versionnée `aura-0.14.0.apk`, empreintes locales/
staging/public identiques avant remplacement atomique de `version.json`.
Ancien APK et ancien descripteur conservés. Une publication OTA ne vaut pas
installation native ; l'utilisateur installe depuis AURA sur son téléphone.

## Historique de préparation

Le 10 décembre, le contrôle d'autorisation avait échoué avant exécution à cause
d'une limite d'usage. À la reprise, le premier transfert a été refusé faute de
preuve suffisante de confiance dans la destination. Le DNS public, la clé SSH déjà
connue, le guide canonique et l'image attendue ont ensuite confirmé le VPS AURA
212.90.121.80 ; le transfert a été autorisé après ces contrôles. Aucune opération
refusée n'a été exécutée par un canal alternatif. L'ancien candidat téléphone
0.13.0 n'a été ni livré ni installé.

## Publication vérifiée

Backend activé le 2026-12-11T12:42:51+01:00 : image
`sha256:55925f897f6d2b706ad67d685957fd5f1cdbd7516e3a303abcfa350a7ab09b3a`,
tag `aura-api:artist-exploration-bcd8f885-20261211`.
Les 661 tests Python3.12/Linux passent sans réseau ni volumes de production,
y compris les deux tests de liens symboliques ignorés sous Windows. Les 63 modules
actifs de référence puis les 67 modules candidats sont vérifiés par empreinte.
Aucune acquisition active avant arrêt ; arrêt gracieux, un worker, configuration,
montages et identifiants des autres conteneurs conservés. Santé publique HTTP200,
anciens et nouveaux mix/procédures privés refusés sans session (401), OpenAPI conforme.

OTA publiée le 2026-12-11T12:46:04+01:00 : `/app/updates/aura-0.14.0.apk`,
94022569 octets, `com.aura.music`, 0.14.0/code22. Certificat SHA-256 historique :
`9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`.
Empreinte identique en sortie Gradle, staging VPS et téléchargement HTTPS public :
`d5ab727900352880d537af6d848e61558acba3222ee98ebaa2abb47bd6e698b3`.
Configuration de production comparée à celle de la base publiée ; manifeste compilé,
signature et notes de version vérifiés. Une lecture locale des notes avait utilisé
l'encodage Windows par défaut ; elle a été corrigée en UTF-8 avant publication,
puis les notes publiques ont été comparées au manifeste local et à BUILD.md.
L'ancien APK0.13.0 reste disponible, le seuil minimal reste2, sans redémarrage
supplémentaire du backend pour l'OTA.

Les vérifications Android fonctionnelles et lint restent celles du lot
ARTIST-MIX-001 :405 tests puis21 ciblés finaux,49 partagés, benchmark et lint sans
erreur. L'assemblage versionné OTA a réussi. Le téléphone étant indisponible,
aucune installation native ou écoute réelle n'est déclarée. Le premier accueil
authentifié après mise à jour inscrit le profil du nouveau mix ; sa préparation
reste masquée jusqu'aux trente titres disponibles.

Reçus locaux : `scratch/artist-exploration-deploy/` dans le workspace principal
(`candidate.json`, `deployment.json`, `ota.json`, `apk-verification.json`,
`public-verification.json` et journaux). Reçus et sauvegardes privés VPS dans
le staging ci-dessus, notamment `previous-compose.json`, `previous-version.json`
et `previous-ota-version.json`. Conserver ce dossier :
`compose.artist-exploration.json` est l'override Compose actif. Retour arrière
possible vers l'image et le descripteur précédents, sans effacement de données.

## Actions requises

Installer 0.14.0 depuis AURA : Paramètres → Vérifier les mises à jour, puis ouvrir
l'accueil connecté et laisser préparer Exploration artistes. Backend et OTA
déjà publiés ; aucune migration ni configuration à appliquer. Aucun push Git.
