# Catalogue des imports cloud avec ISRC

Demande utilisateur : inclure ses audios importés présents sur le cloud et dont
l'ISRC a été associé, en vue de recommandations limitées aux audios disponibles.
L'utilisateur a terminé les associations possibles pendant ce travail.

## Périmètre et état

Extension privée `user_audio_catalogue_assets` ; aucune publication des imports
dans le réservoir audio commun. Compte initial identifié uniquement par sa
playlist « Titi 🐢 » observée sur son téléphone, sans extraction de session
ou de base locale. L'outil d'inventaire exige un propriétaire unique et ne
projette que des compteurs. Aperçu après les dernières associations :1172 audios
avec ISRC,1050 visibles en bibliothèque et122 découvertes masquées.

Migration `20261212231853_personal_audio_catalogue.sql`, SHA-256
`624c83471c6e489391412601f012bfe12dd86623345c9416235971062944f4a8`, appliquée
après accord nominatif « Oui, appliquer, remplir et activer » sous l'historique
`20261212234040/personal_audio_catalogue`. Validation PostgreSQL17.12 sans réseau
et sur volume tmpfs :
idempotence par compte, lectures A/B isolées, clients sans écriture/RPC,
ancien inventaire ignoré, désactivation ciblée et atomicité des lots invalides.
Tests Python ciblés :38 réussis, puis15 sur la notification des alias et les
lectures privées. Suite finale Windows :679 réussis/2 réservés Linux ignorés.
Candidat final Linux :681 réussis,70 modules conformes à l'archive source.
Remplissage initial autorisé effectué :1172 assets disponibles du seul compte,
1050 bibliothèque/122 découvertes ; catalogue commun175 assets/172 Tracks conservé.
RLS et droits réels contrôlés après migration : propriétaire1172 lignes,
autre sujet0. Aucune ligne privée ajoutée au catalogue commun.

## Activation vérifiée

Backend autorisé activé le13 décembre2026 : image
`80237735bced7e8718d1ccca6bdc655f815b9c94fd266ba5118c45aca9c8730a`,
source `86a2ed619c65dea6dce67e911fa18473404abe0a`,70 modules conformes au commit.
Archive source SHA-256
`786043c7c72eabb49fc61ff35dd814a0e1751cea38c719cae7ef32dc2bcc1975`.
Aucune acquisition active, arrêt gracieux, configuration/volumes/autres conteneurs
conservés, santé200 et route `/me/catalogue/audio/imports` anonyme401.
Descripteur OTA0.14.0/code22 identique, aucune installation.

Lecture réelle du service après déploiement :1172 imports lisibles distincts,
1050 bibliothèque/122 découvertes et172 titres communs identifiés ; pagination
complète, aucune projection de chemin ou empreinte. Les tests de route couvrent
le client SQL lié au JWT vérifié ; aucune session utilisateur n'a été extraite
pour appeler le HTTP privé. Contrôle SQL de la réconciliation au démarrage :
dernière vérification privée23:44:19UTC, commune23:44:00UTC le12 décembre.

Reçus privés VPS sous `/root/aura-personal-audio-catalogue-20261213` ; conserver
`compose.artist-exploration.json`, référencé par la configuration active. Les
artefacts contenant la configuration secrète restent uniquement sur le VPS.

Le worker traite les notifications durables d'upload, modification d'ISRC,
copie native, ajout explicite et suppression. Reprise après panne SQL et
réconciliation horaire des propriétaires déjà indexés/notifiés. Chaque lecture
utilise le JWT vérifié, RLS, un filtre propriétaire et la preuve audio actuelle.
Le classement contextuel et son interface restent un lot distinct.

## Pourquoi certaines associations restent manuelles

Code Android actuel : `LocalIsrcMatching`, révision3 du coordinateur local.
Une association automatique exige titre/artiste/album normalisés identiques,
durées connues à1500ms près, un candidat unique et un détail fournisseur confirmé.
Une réponse atteignant la borne de25 résultats ne prouve pas l'unicité.
L'affichage du premier résultat ne remplace pas ces contrôles.

Exemple observé sur le téléphone : « Iverson », Lujipeka, Montagnes Russes,
175272ms côté fichier personnel contre168000ms sur la recherche publique Deezer
(ISRC FRUM72202941). Écart7272ms, supérieur à1500ms : confirmation attendue malgré
les mêmes libellés. Ce cas ne suffit pas à expliquer toutes les anciennes lignes.
Aucune association, règle de rapprochement ou décision utilisateur modifiée.

## Actions requises

Aucune. Migration nominative autorisée/appliquée, remplissage initial et backend
actifs. Aucun APK, changement de version, configuration ou Room nécessaire.
Le classement contextuel reste une évolution distincte. Aucun push Git effectué.
