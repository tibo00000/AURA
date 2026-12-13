# Home Screen Layout

## Ordre et navigation

Accueil Android : barre AURA, **Reprendre**, **Ton mix de la semaine**, puis
**Exploration artistes** et **Téléchargés récemment**, dans un défilement vertical unique. Le mini-lecteur et
la navigation existants restent en dehors de ce défilement.

## Reprendre

Rail horizontal, cartes sans cadre extérieur, pochettes carrées de 12 dp de rayon.
Deux cartes sont visibles sur téléphone compact ; leur largeur suit l’espace
disponible. Favoris : cœur orange sur graphite, sans dégradé rose/violet.
Playlists : mosaïque des pochettes existantes via `getPlaylistCoverPreviews` ;
albums/artistes : leur image disponible. Repli neutre si aucune image.
Chargement des données sur IO et affichage Coil asynchrone.
Les arrondis ne rognent que les pochettes : aucun masque arrondi sur la colonne
contenant les titres et sous-titres, afin de préserver les premières lettres.

## Mix hebdomadaire

Carte graphite de 16 dp de rayon avec titre à gauche et mosaïque des pochettes
distinctes du mix prêt à droite. Le titre/la carte ouvre la page de mix `mix/weekly`, avec la liste des trente
titres ; le bouton circulaire orange lance le mix et l’action « Avec mes favoris »
conserve la cadence deux favoris puis une découverte. Le menu « … » expose
« Voir la préparation » et « Renouveler le mix ».

Pendant la création : « Ton mix prend forme », visuel AURA, compteur et barre de
progression bornés à 0..30. Aucun accès aux titres ou à la lecture avant trente
identifiants distincts prêts. L’action « Voir la préparation du mix » ouvre
directement `WeeklyProcedureScreen`, l’écran complet existant (artistes, radios,
décisions, titres retenus), sans renouvellement ni acquisition supplémentaire.
Les erreurs restent locales et proposent une reprise adaptée. Les actions
utilisent des cibles tactiles de 48 dp et suivent la taille de police système.

L’absence de réponse initiale affiche un squelette shimmer reprenant la géométrie
de la carte, sans texte de chargement, compteur ni commande active. Son libellé
d’accessibilité est « Chargement du mix ». Seuls les statuts serveur `pending` (en attente) et `preparing`
(préparation en cours) affichent la progression. Les états inconnu, non initialisé,
erreur ou prêt incomplet ne sont jamais présentés comme une préparation déduite
par le client. Les contrôles de lecture conservent leur garde des trente ID uniques.

## Second mix Exploration artistes

Seconde carte nommée explicitement, même présentation réutilisable et destination
`mix/artists`. Son chargement, erreur, renouvellement et procédure sont indépendants
de la carte hebdomadaire. La page présente les artistes et leurs titres connus/
recensés, signale les catalogues partiels et explique les choix de titres. Un
catalogue non parcouru est indiqué « catalogue à préparer », sans rapport 0/0.
Le renouvellement de cette carte ne commande jamais celui de l'autre mix.
Son lien accessible est « Ouvrir Exploration artistes » pour distinguer les cartes.
Contrat : `docs/architecture/artist-exploration.md`.

## Titres récents

Quatre lignes au maximum avec leur vraie pochette, titre, artiste, cœur et menu
de la bibliothèque (file d’attente, playlist, artiste/album disponibles). Toucher
la ligne lance la liste récente. Pas de bouton play redondant à droite.
Les favoris et ajouts playlist passent par les mutations existantes du repository,
avec conservation de l’ISRC et du contrôle des doublons.

## Portée

Les deux cartes réutilisent les mêmes composants Android. Exploration artistes
ajoute ses API et son catalogue durable ; le mix hebdomadaire conserve sa sélection.
Desktop Tauri/JVM gardent leurs comportements. Version de développement inchangée ;
installation de test distincte d’une publication OTA.

## Retour sur l’accueil et vérification

Le cache du compte conserve chaque section hors de la composition. Une carte
connue reste affichée pendant « Vérification en cours… », avec lecture désactivée
jusqu’à confirmation ou preuve locale des trente audios. Ce contrôle n’a aucun
seuil UI d’échec. Les erreurs réelles donnent Réessayer. Le titre reste ouvrable
pendant la préparation ; les titres restent masqués avant disponibilité.
« Téléchargés récemment » repose sur les acquisitions cloud datées, sans imports
uniquement présents sur le téléphone ni tri par modification de métadonnées.
