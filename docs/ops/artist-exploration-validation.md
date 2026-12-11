# Validation du second mix Exploration artistes

## Candidat

Branche `feat/artist-exploration`, base main `ba576069` (0.13.0/code21, Room14).
Le développement conserve cette version et ce schéma. Registre indépendant,
routes `/me/artist-exploration`, seconde carte Android et page `mix/artists`.
Le mix hebdomadaire garde son registre, sa sélection, ses routes et ses avis.

## Génération et métadonnées

Le test de création emploie le vrai sélecteur et le cycle de vie du mix avec un
catalogue synthétique déterministe, une acquisition simulée et des paires
audio/métadonnées privées sur disque temporaire. Il force une acquisition en
échec et reconstruit le service après interruption : 31 admissions donnent
30 titres distincts prêts, jamais exposés avant disponibilité complète.
Les quotas 18/8/4, plafonds quatre par artiste/deux par album, alternance,
copies masquées, registre historique inchangé et avis -1/0/+1 réversibles sont
contrôlés. Les octets synthétiques ne constituent pas une validation audio native.

Les autres tests couvrent les couches, radios étrangères à A, trois artistes
réchauffés au plus, cache partagé sur renouvellement manuel, rotation, isolation
JWT/propriétaire et GET sans acquisition, reprise de pagination, totaux incomplets,
crédits conservés sans tokens, fraîcheur et fusion des informations d'album.

Le script opt-in `server/scripts/verify_artist_exploration_public.py` a consulté
les API publiques : 39 sorties Deezer pour Daft Punk, 14 pistes de Discovery,
deux artistes crédités conservés sur Instant Crush (ISRC USQX91300105).
MusicBrainz a fourni dix crédits, dont trois de production ; un lien Deezer
explicite a été conservé dans le budget de trois requêtes. Le complément est
correctement marqué partiel, sans rapprochement par nom. Aucun compte, audio
ou donnée de bibliothèque réelle n'a été utilisé pour ce contrôle.

## Contrôles locaux

659 tests backend réussis sous Windows/Python3.14 ; deux tests préexistants de
liens symboliques ignorés faute de privilège Windows. Les quinze nouveaux cas
passent, dont la reprise d'un lookup MusicBrainz échoué sans faux résultat absent
et la poursuite au-delà des crédits déjà résolus.
Les logs sont dans `scratch/artist-exploration-backend-validated.log` du
workspace principal. Le runtime de déploiement Python3.12/Linux n'est pas
revalidé par cette exécution Windows.

La compilation Android ciblée réussit. Vingt tests Android ciblés (API distinctes,
profil pondéré, deux présentations, état incomplet, avis et navigation) et le
benchmark 50k réussissent. Capture native Robolectric inspectée :
`scratch/mix-detail/artist-exploration.png` dans le checkout du candidat.

La première suite Android complète a signalé six refus « Source audio non
autorisée » : le worktree nouvellement créé utilisait l'origine HTTP par défaut.
La configuration locale a été corrigée avec une origine HTTPS synthétique,
sans modifier les gardes du lecteur ni copier de credentials de production.
Les résultats complets définitifs sont consignés dans BUILD.md.

La reprise avec l'origine HTTPS synthétique valide les 405 tests Android sans
échec/ignoré et les 49 tests partagés Desktop. La carte Exploration a son libellé
accessible distinct ; l'annulation du pouce positif est également disponible
dans le lecteur pour ce contexte, en conservant le comportement hebdomadaire.
Après ces derniers ajustements, les 21 tests ciblés Android passent de nouveau,
ainsi que le benchmark : index 50k en 2023 ms, recherches en 28/10 ms.
Lint valide le code sans erreur (68 avertissements préexistants et trois infos).
Le contrôle de cohérence Git/docs est concluant. Journaux du workspace principal :
`scratch/artist-exploration-gradle-https.log` et `scratch/artist-exploration-ui-final.log`.

## Activation

Déploiement backend puis mise à jour Android nécessaires ; aucun SQL distant,
nouvelle variable d'environnement, migration Room ou réécriture audio. Le même
volume durable conserve le catalogue public et les deux registres privés.
Une instance Uvicorn et le DownloadService partagé restent requis.
L'écoute physique, la pertinence subjective et la collecte à l'échelle de la
bibliothèque réelle restent des contrôles après activation. Aucun déploiement,
publication OTA, installation native ou push n'est effectué par ce lot.
Le `local.properties` du worktree de test contient le SDK et une origine HTTPS
synthétique ; la configuration de production doit être reprise pour préparer un
éventuel APK téléphone. Aucun APK n'est livré par cette vérification locale.

L'activation a ensuite été publiée dans le lot REL-0140, backend et OTA0.14.0,
avec les tests Linux et preuves décrits dans `artist-exploration-release.md`.
