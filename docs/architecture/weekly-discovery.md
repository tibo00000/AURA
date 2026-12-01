# Mix découverte hebdomadaire — tranche de test Android

Tranche personnelle Android + backend : accueil, feuille du mix, préparation et
reprise serveur raccordés. Le client Desktop garde ses fonctions existantes ;
l'interface de découverte Desktop est différée pour cet essai quotidien Android.
La publication et les preuves de validation sont consignées dans BUILD.md.

30 pistes nouvelles pour le compte, renouvellement le lundi à partir de 06:00
Europe/Paris et commande manuelle. Le profil provient de la bibliothèque, des
favoris et de l'historique AURA ; Deezer fournit seulement les candidats.

État durable privé par compte sur le volume serveur existant, écrit atomiquement.
Le backend reprend la préparation et utilise exclusivement DownloadService et son
autorisation de source existante. Pas de second moteur d'acquisition, ni modification
des playlists utilisateur. Au plus deux acquisitions simultanées et quarante-cinq
admissions par génération. Les erreurs ne rendent pas un mix partiel lisible.

Les 30 fichiers doivent être effectivement accessibles au compte avant publication.
La paire audio/métadonnées personnelle doit exister : un hit de cache global
streamable ne suffit pas pour la réconciliation de bibliothèque Android. Sa liaison
passe par le même DownloadService et conserve les métadonnées complètes du cache.
Le statut de job seul ne suffit pas. Avant disponibilité, aucun contenu de mix n'est
retourné par l'API ; l'accueil montre seulement l'état. Un renouvellement conserve
l'historique des références déjà proposées. Le mélange avec les favoris utilise la
file de lecture existante et ne modifie aucun favori.

Nouvelle signifie absent des références de bibliothèque/historique/favoris connus,
et des précédents mix. Les métadonnées titre/principal sont utilisées comme exclusion
conservatrice complémentaire entre catalogues, jamais comme preuve de fusion audio.
Les collaborations structurées des fiches retenues sont conservées dans le cloud.
Une absence de candidats fiables bloque la préparation plutôt que de recycler des
titres connus. « Nouveau » signifie inconnu du compte, sans garantie de sortie récente.
Aucune migration distante ni changement de schéma Room pour cette tranche.

## Sélection et budget

Le client envoie au plus vingt graines pondérées par les favoris et les cinquante
dernières écoutes ; repli sur la bibliothèque si ces signaux sont absents. Seuls
les IDs Deezer exacts sont directement réutilisés. Une graine d'un autre catalogue
est une recherche de candidats artistes : homonymes exacts ambigus ignorés, aucune
table d'identité ni association de bibliothèque n'est créée depuis ce nom.
Le serveur retient cinq graines distinctes, leurs trois artistes similaires et
les radios correspondantes (dix titres chacune). Il parcourt ces radios en tour
de rôle, déduplique les références et limite à trois titres par artiste principal.
Il garde au plus soixante-quinze candidats. Les fiches /track sont demandées seulement
à l'admission des candidats retenus, au plus quarante-cinq par génération, avec
exclusion complémentaire des titres et ISRC déjà retenus. Pas de classification
d'ambiance à partir de BPM insuffisamment renseignés.

Le profil courant est figé pendant la préparation pour ne pas exclure nos propres
acquisitions ; le prochain profil est actualisé à chaque retour sur l'accueil.
L'inventaire serveur bibliothèque/favoris/historique est relu à chaque passage.
Une référence devenue connue est retirée avant publication. Les lectures serveur
restent scoppées au compte issu du JWT vérifié ; les grands inventaires non confirmés
bloquent la génération. Une demande manuelle pendant une préparation est coalescée.
Un délai de soixante secondes protège les renouvellements rapprochés. Une erreur
temporaire reprend après quinze minutes ; une sélection épuisée exige un nouvel essai.

## Durabilité et lecture

JSON privés `_weekly_mixes/<sha256-compte>.json` sur le volume existant, écrit via
staging atomique et verrou de stockage. L'admission et l'indication de source sont
enregistrées avant create_job. Après réponse incertaine, le même couple compte/piste
est repris via l'admission idempotente existante. Les jobs ordinaires orphelins sont
repris sous les gardes propriétaire/état/tentative du DownloadService ; aucun job de
playlist ou remplacement manuel n'est repris par le mix. Déploiement mono-processus
uniquement, arrêt de l'ancien worker avant activation du nouveau.

L'ordonnanceur vérifie les comptes enregistrés toutes les vingt secondes. Lundi à
06:00 Europe/Paris, même app fermée, il prépare le prochain mix avec le dernier profil
et l'inventaire serveur courant. Aucun compte n'est inscrit avant le premier accueil
authentifié. La préparation ajoute progressivement les fichiers à la bibliothèque
cloud ; le contenu du mix demeure masqué jusqu'aux trente paires valides distinctes.
Si une paire disparaît, le mix est verrouillé et propose un renouvellement.

L'ouverture et les actions de lecture ne créent pas d'intention d'acquisition.
Avant lecture, Android revérifie statut/semaine/IDs, réconcilie le cloud dans Room,
puis utilise la file existante. Le mode favoris déduplique puis mélange la réunion
des trente titres et des favoris, sans modifier ceux-ci ni changer la file active
en cours de préparation. La copie hors ligne sur téléphone reste un choix séparé.

Voir [conservation des métadonnées](metadata-conservation.md) : découverte JSON,
bibliothèque cloud/Room et tags MP3 gardent des responsabilités distinctes.
