# Mix découverte hebdomadaire — tranche de test Android

Tranche personnelle Android + backend : accueil, page du mix, préparation et
reprise serveur raccordés. Le client Desktop garde ses fonctions existantes ;
l'interface de découverte Desktop est différée pour cet essai quotidien Android.
La publication et les preuves de validation sont consignées dans BUILD.md.

30 pistes hors bibliothèque pour le compte, renouvellement le lundi à partir de 06:00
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

La sélection exclut les références de bibliothèque et les favoris connus,
ainsi que les refus explicites. Une proposition précédente ou une écoute seule
peut revenir. Avec des ISRC valides, le même code exclut la sélection et
des codes différents restent distincts même avec les mêmes libellés. Sans code,
le repli titre/principal historique reste conservateur. Un libellé sans code ne
relie jamais deux codes valides différents. Voir la
[politique musicale](musical-comparison-policy.md).
Les collaborations structurées des fiches retenues sont conservées dans le cloud.
Une absence de candidats fiables bloque la préparation plutôt que de recycler des
titres de bibliothèque. La sélection privilégie les titres jamais proposés, sans
garantie de sortie récente. Aucune migration distante ; Room 12 ajoute la visibilité.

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
L'inventaire serveur bibliothèque/favoris et les refus sont relus à chaque passage.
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
authentifié. La préparation ajoute des ressources de découverte au stockage
cloud, masquées de la bibliothèque jusqu’à un ajout explicite ; le contenu du mix demeure masqué jusqu'aux trente paires valides distinctes.
Si une paire disparaît, le mix est verrouillé et propose un renouvellement.

L'ouverture et les actions de lecture ne créent pas d'intention d'acquisition.
Avant lecture, Android revérifie statut/semaine/IDs, réconcilie le cloud dans Room,
puis utilise la file existante. Le mode favoris applique la cadence décrite plus bas après déduplication
musicale, sans modifier les favoris ni changer la file active
en cours de préparation. La copie hors ligne sur téléphone reste un choix séparé.

Voir [conservation des métadonnées](metadata-conservation.md) : découverte JSON,
bibliothèque cloud/Room et tags MP3 gardent des responsabilités distinctes.

## Profil et limites de connaissance musicale

`known_tracks` facultatif associe ID, titre et ISRC déjà présents dans Room ;
aucune requête fournisseur n'est ajoutée. Les clients sans ce champ conservent les
replis historiques. Une écoute uniquement référencée par ID, sans code récupéré,
reste une connaissance technique ; aucun enrichissement d'historique n'est lancé.
Les budgets de candidats, détails fournisseur et admissions restent inchangés.
Les mix prêts persistés sont conservés jusqu'au renouvellement normal/explicite.
Une exclusion approximative ne crée pas un ISRC connu global : son code ne sert
qu'à distinguer les autres codes au même libellé pendant ce passage.
Le mélange automatique mix/favoris conserve le premier représentant de chaque
code valide et se replie sur l'ID en l'absence de code ; les favoris eux-mêmes,
les playlists et les files manuelles ne sont pas dédupliqués par ISRC.

## Bibliothèque et découverte séparées

Les fichiers préparés pour le mix restent disponibles sur le VPS, avec leurs IDs,
ISRC cible et crédits inchangés. Ils portent dans leur JSON personnel
`library_visible=false` tant que le compte ne les a pas ajoutés. Ce champ ne figure
jamais dans le cache partagé et ne signifie pas une indisponibilité audio.
La liste cloud transporte cet état ; Room 12 ajoute `tracks.library_visible`
(default true pour les données antérieures), sans migration PostgreSQL. Les listes,
artistes, albums, compteurs et recherche de bibliothèque excluent les seules pistes
masquées ; l'accès par ID, les ressources audio et les files restent disponibles.

La page du mix propose les pouces d'avis par titre : positif pour ajouter à la bibliothèque, négatif pour exclure des recommandations (réversible). Le lecteur conserve les mêmes actions. La commande authentifiée
`POST /me/weekly-mix/library` avec `track_id` ne crée ni job ni copie audio : elle
rend visible une référence proposée au compte, de manière idempotente. Android
réconcilie ensuite la réponse serveur. Les favoris, playlists et copies locales
explicites restent visibles. Le téléchargement cloud explicitement demandé depuis
la recherche promeut aussi une copie préparée par découverte, en réutilisant le cache.

Le premier passage serveur reprend les références de découverte déjà enregistrées,
uniquement sur leurs métadonnées personnelles natives, sans retirer les favoris,
les références de playlists, les ajouts explicites ni les corrections manuelles.
Aucun octet audio, ID, ISRC, crédit ou lien existant n'est supprimé ou réécrit.
Les clients antérieurs ignorent le champ ; la correction d'affichage demande la
mise à jour du client. L'ISRC garde la politique de comparaison publiée en 0.10.0.

## Retours utilisateur et récurrence

Un titre déjà proposé ou écouté peut revenir s'il reste hors de la bibliothèque.
`seen` conserve la preuve de proposition et sert seulement de préférence souple
pour favoriser d'autres candidats ; `seen_isrc` n'est plus une exclusion permanente.
L'historique d'écoute seul n'interdit plus les recommandations. Les ressources
masquées ne sont pas traitées comme des ajouts de bibliothèque dans les exclusions.
Les règles ISRC de contradiction et de déduplication au sein d'un mix sont conservées.

Les pouces sont affichés autour des boutons précédent/suivant dans le lecteur
pour les titres proposés par AURA. Pouce haut : ajout à la bibliothèque, sans
favori automatique. Pouce bas : rejet durable des recommandations par ID exact
et ISRC cible connu ; accès manuel et téléchargement toujours permis. Un second
appui sur le pouce bas retire ce refus. Pouce haut remplace aussi un refus antérieur.
Les boutons shuffle/répétition restent accessibles dans la rangée secondaire.
Après un refus confirmé, le lecteur passe au titre suivant ; la précédente
occurrence est retirée de la file une fois la transition confirmée. Un clic tardif
ne doit pas faire passer un autre titre. Les nouvelles lectures du mix ignorent
les titres rejetés, sans prétendre que le lot initial de trente a été retéléchargé.

GET `/me/weekly-mix/feedback?track_id=...` expose `eligible` et `value` (-1/0/1).
POST au même chemin reçoit `track_id` et `value` ; 0 retire un vote, sans retirer
un ajout de bibliothèque déjà confirmé. Stockage privé dans le registre du compte,
conservé lors des renouvellements. Aucune table distante ou empreinte audio ajoutée.

## Lecture parmi les favoris et suivi de préparation

Le mode mix + favoris remplace le mélange uniforme par deux favoris puis une
découverte, jusqu'à épuisement du mix. Les deux ensembles sont mélangés séparément
et dédupliqués selon la politique ISRC ; le représentant favori prime en cas de
recouvrement. Les favoris sont réutilisés par cycles si nécessaire ; sans favori,
seul le mix joue. Le lancement désactive le shuffle global ; les changements
manuels ultérieurs de shuffle et de file restent possibles. Une provenance de
file, indépendante de la bibliothèque et des droits audio, identifie chaque
découverte avec deux étincelles orange dans le lecteur et la file.

GET `/me/weekly-mix/procedure` expose uniquement le compte issu du JWT, sans appel
fournisseur, acquisition ni modification du mix. Le registre privé de la génération
conserve les graines proposées/résolues, les artistes similaires utilisés, les
radios reçues (références, titres, artistes), les décisions de présélection et
d'admission, puis les titres retenus et leur disponibilité. Les événements sont
bornés aux budgets existants ; aucune URL audio, configuration, identité de compte
ou donnée d'authentification n'est exposée. Un renouvellement remplace la trace.
Les anciens mix signalent explicitement l'absence de trace ; ils ne sont pas
reconstitués par de nouveaux appels. L'écran « Préparation du mix » est accessible
depuis l'accueil et la page du mix, même pendant la préparation, avec rechargement
manuel. La consultation n'est pas une commande de renouvellement.

La destination Android `mix/weekly` remplace la feuille. Elle conserve le mini-lecteur
du shell, reste ouverte pendant un renouvellement et délègue « Voir la préparation »
au même `WeeklyProcedureScreen`, sans procédure intégrée ou acquisition à l'ouverture.
Le contenu utilise le modèle de présentation réutilisable décrit dans
[`mix-detail.md`](../android/screens/mix-detail.md). Le contrôle des trente identifiants,
la revalidation de la file et le mélange deux favoris/une découverte restent inchangés.
