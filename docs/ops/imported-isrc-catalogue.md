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
RLS et droits réels contrôlés après migration. Activation backend préparée.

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

Accord nominatif de migration, remplissage initial du seul compte autorisé,
puis activation du backend testé. Aucun APK, changement de version ou Room.
