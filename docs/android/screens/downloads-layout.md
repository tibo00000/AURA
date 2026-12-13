# Downloads Screen Layout

## Rôle et composition actuelle

`DownloadsScreen` dans `LibraryAndDetailsScreens.kt` utilise `RouteScaffold`,
le titre Téléchargements, un retour et les actions Rafraîchir / Vider la file
d'attente. Le shell garde le mini-lecteur et la navigation de l'application.

Contenu vertical : bandeau d'erreur facultatif, compteur de titres, puis liste
commune des traitements ou état vide. Chaque job utilise sa clé stable `jobId`.
Le nombre affiché est celui des traitements connus. Aucune acquisition n'est
créée par l'ouverture de l'écran.

## Ligne d'un traitement

Carte graphite, pochette44dp ou placeholder, titre `titleSmall` et artiste
`bodySmall`, sur une ligne chacun. Les actions gardent leurs parcours existants.

- `running` : `DownloadJobProgress`, libellé et pourcentage connus au-dessus
  d'une barre pleine largeur de6dp. Accent orange, piste graphite relevée et
  transition250ms entre les valeurs réellement reçues. Sans progression positive
  finie : Préparation… et barre indéterminée, sans afficher0%.
- `queued` : Dans la file d'attente…
- `requires_resolution` : Choix de version requis, action Choisir.
- `failed` : message et accès au détail de l'erreur, reprise disponible.
- `cancelled` : reprise disponible.
- `succeeded` : Téléchargé avec succès, action Lire et changement de version
  audio selon les callbacks existants.

## États et dialogues

Le bandeau Erreur de synchronisation reste non bloquant et peut être fermé.
La liste vide affiche Aucun téléchargement et indique où apparaîtront les tâches.
Vider la file demande confirmation avant réinitialisation de l'historique et
conserve les fichiers déjà enregistrés. La résolution YouTube Music et le détail
d'erreur utilisent leurs dialogues existants ; les contrats d'identité, de
remplacement audio et de récupération restent décrits dans `downloads.md`.

## Vérification

Rendu Android natif et tests pour progression inconnue,0, négative, non finie,
42 et dépassement100%. Le téléphone inspecté présentait241 traitements terminés,
sans acquisition active ; aucun job artificiel n'a été créé pour ces contrôles.
