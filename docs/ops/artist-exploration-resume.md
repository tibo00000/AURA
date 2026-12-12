# Reprise et budget Exploration artistes

## Problème constaté sur téléphone

Contrôle du12 décembre2026, OnePlus CPH2465, Android0.14.0/code22. L'APK installé
correspond à l'OTA par signature et SHA-256. Le premier mix Exploration s'était
arrêté à4/30 : catalogue interrompu par budget, réserves75/0/0, plafond artiste4.
Une relance manuelle avait produit30 titres, répartition10/13/7 au lieu de18/8/4.
Ancien mix prêt, lecture native de l'ancien et de deux nouveaux titres contrôlée,
avis négatif puis annulation confirmés. Ces contrôles précèdent le correctif.
Preuves locales : `scratch/artist-exploration-phone/verification.md` du workspace.

## Correction

Branche `fix/artist-exploration-resume` depuis main178ea15e. Budgets de collecte
distincts totalisant150 requêtes, plafond25 par discographie pour servir les trois
artistes à chaque passage, réserves pour radios/similaires/collaborateurs et détails.
Curseur de scan et pistes déjà examinées durables. Couverture partielle relue
après chaque interruption. Réserves équilibrées entre artistes et albums avec
rotation des files en temps linéaire. Les places d'une couche en attente de
collecte ne sont pas redistribuées prématurément.

Reprise automatique des collectes incomplètes ;45 détails/admissions par passage,
225 au plus par génération, sans réexaminer les mêmes références. Les anciennes
pénuries identifiées par l'événement de budget sont reprises une fois à l'activation.
Les mix prêts, les avis et les copies disponibles restent conservés. Une pénurie
réelle reste possible après la collecte et les contrôles d'acquisition ; les cibles
restent souples, les plafonds4 par artiste/2 par album restent stricts.

Les hooks du cycle partagé gardent les valeurs historiques par défaut : ancien
mix limité à45 détails/admissions, sans nouvelle collecte ni reprise d'échec.
Aucun changement de protocole Android, Room14, identité ISRC ou bibliothèque.

## Vérification

44 tests ciblés réussis. La première exécution avait révélé une erreur de placement
dans le test d'annulation ; elle est corrigée et la suite ciblée rejouée avec succès.
Le catalogue de160 sorties par artiste dépasse l'ancien budget avant le premier
artiste complet ; génération à30, répartition cible, échec d'une acquisition,
redémarrage, limites et absence de doublons sont vérifiés. Une variante rejette
46 sources avant de réussir, pour vérifier la poursuite au-delà de45 détails.
Tests complémentaires de curseur durable, budgets imbriqués, reprise limitée aux
anciens échecs de budget et places réservées pendant la collecte.

Suite Windows :665 réussis/2 ignorés, avant la dernière simplification équivalente
des files de réserve ; trois cas ciblés finaux et suite Linux du candidat vérifient
ce dernier état. La commande sans chemin avait aussi collecté un script opérationnel
destiné à Linux et échoué avant tout test ; la commande de suite correcte est
`python -m pytest tests -q` depuis `server/`.

Journaux locaux : `scratch/artist-exploration-resume-targeted.log`,
`scratch/artist-exploration-resume-backend.log` et
`scratch/artist-exploration-resume-deploy/linux-build-test.log` du workspace principal.
L'inventaire réel SQL/cache/audio est détaillé dans
`../architecture/aura-track-inventory.md`, sans lecture de bibliothèque d'autre compte.

## Activation

Activation backend préparée dans le cadre du déploiement de cette fonctionnalité
déjà demandé et de la demande explicite de correction. Staging privé VPS
`/root/aura-artist-exploration-resume-20261212` ; image de base
`sha256:55925f897f6d2b706ad67d685957fd5f1cdbd7516e3a303abcfa350a7ab09b3a`.
Archive de254 fichiers autorisés, sans environnement privé ni données utilisateur,
SHA-256 `6e48468a8d3222e80077d2223add865f17bd0edacd23f9892cd799c960ce4353`.
67 modules de base et67 candidats contrôlés par empreinte. Dépendances de la
production conservées ; tests Linux sans réseau, sans secrets ni volumes réels.

Préflight : un worker, santé correcte, source de base attendue, aucune acquisition
queued/running. Activation ciblée du seul conteneur après arrêt gracieux, avec
conservation et comparaison de configuration/montages/autres conteneurs. Une
vérification défaillante restaure l'image précédente. L'OTA doit rester0.14.0/code22.
Le reçu et l'override Compose actifs sont conservés dans le staging, sans exposer
la sauvegarde de configuration qui peut contenir des secrets.

Validation Linux :667 tests réussis, aucun ignoré, Python3.12 ;3 tests Windows
ciblés finaux réussis. Image candidate vérifiée :
`sha256:c4b98d8b6a003f5c32a4c8f0b725bf4c82ad22887c5aa13008dd4d70234d445b`.
Activée le2026-12-12T23:33:57+01:00 sur `aura-api`, source du correctif
`a58d24bcd9d03ea4299a2372b0cac5906cd94a1d`. Empreintes des67 modules actifs
identiques au candidat. Aucun téléchargement queued/running avant l'arrêt,
arrêt gracieux confirmé ; configuration, montages et autres conteneurs comparés
et conservés. Santé publique200, cinq routes privées/procédures401 sans session.
Descripteur OTA et empreinte d'APK publics inchangés : Android0.14.0/code22,
SHA-256 `d5ab727900352880d537af6d848e61558acba3222ee98ebaa2abb47bd6e698b3`.
Les mix déjà prêts n'ont pas été renouvelés pour ce contrôle : l'essai de nouvelle
génération sous ce correctif est celui du banc isolé, pas une nouvelle écoute
physique après déploiement. Les prochains passages/reprises/renouvellements
utilisent le correctif ; les quotas restent des cibles souples si les sources
valides manquent après épuisement de la collecte.

Reçus locaux `candidate.json`, `deployment.json`, `source-commit.json` dans
`scratch/artist-exploration-resume-deploy/`. Conserver le staging VPS :
`compose.artist-exploration.json` est un override actif. La sauvegarde
`previous-compose.json` reste exclusivement sur le VPS et ne doit pas être publiée.

## Actions requises

Backend déployé. Aucune action externe requise : aucune migration, configuration
ou mise à jour Android. Le moteur de recommandations contextuelles
reste une évolution ultérieure ; ce lot en documente les données disponibles.
