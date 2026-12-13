# Accueil conservé et acquisitions cloud

L'accueil Android conserve en mémoire ses sections et les deux mix pendant la
session du compte, hors du cycle de vie des cellules et de la navigation. Un
changement de session efface immédiatement ce cache. Les sections locales sont
publiées indépendamment et restent visibles pendant leur actualisation.

La lecture d'un état de mix est un GET sans synchronisation d'inventaire ni
inscription de profil. Les profils sont actualisés en arrière-plan après un
changement de bibliothèque, avec mutualisation de l'inventaire cloud. Une demande
en cours est partagée entre les écrans. Un état confirmé depuis moins de trente
secondes est réutilisable ; au-delà, le contenu reste affiché avec une vérification
en cours. Aucun délai d'affichage ne transforme une requête en erreur : seul son
résultat ou son échec effectif termine la vérification. La préparation est relue
toutes les dix secondes lorsque le mix est visible, un état prêt toutes les trente
secondes. Les requêtes engagées continuent lorsque l'écran est quitté ; le polling
est arrêté hors écran ou lorsque l'application passe en arrière-plan.

Le serveur fournit une génération, une date de vérification et l'échéance du lundi
06:00 Europe/Paris. Un renouvellement invalide immédiatement la disponibilité
précédente. La lecture vérifie à nouveau la génération et les trente fichiers
disponibles. Hors connexion, elle exige trente URI locales effectivement lisibles ;
une simple fiche ou un ancien état prêt ne constitue pas cette preuve.

« Téléchargés récemment » signifie les quatre dernières acquisitions audio du
compte dans le cloud AURA, visibles dans sa bibliothèque. Les découvertes masquées
restent dans leur mix. L'horodatage `cloud_acquired_at` est écrit lors de la
publication effective de l'audio natif dans le répertoire personnel, conservé par
les changements de métadonnées/ISRC et indexé dans `user_audio_catalogue_assets`.
Il est distinct de `updated_at`, `verified_at` et des dates du cache global.
Un ancien fichier sans date prouvée n'est pas artificiellement daté du déploiement.
L'index accepte un ISRC absent ; la route `/imports` conserve son filtre ISRC.

`GET /me/catalogue/audio/recent?limit=4` utilise le JWT et la RLS du compte,
filtre les acquisitions datées, trie date décroissante puis identifiant stable et
contrôle la présence du fichier et sa preuve native avant exposition. Il renvoie
uniquement l'identité, les libellés, la pochette et `cloud_acquired_at` ; aucun
chemin, empreinte audio, jeton ou indication de source privée. Une lecture de
l'accueil ne parcourt pas tout l'inventaire du cloud.
