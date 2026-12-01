# Downloads Screen

## Role
Suivre l'etat des traitements lies a la disponibilite locale des pistes.

## Reference de layout
- Voir `docs/android/screens/downloads-layout.md` pour le schema visuel de reference.

## Structure generale
- header avec titre `Telechargements`
- bouton de rafraichissement manuel dans la TopBar (`Icons.Rounded.Refresh`)
- sous-navigation par filtres
- liste verticale reactive de jobs
- dialogue de choix de version quand un job demande une resolution utilisateur

## Filtres
- `En cours`
- `Termines`
- `Erreurs`
- `En cours` regroupe les jobs `queued`, `requires_resolution` et `running`
- `Termines` regroupe les jobs `succeeded`
- `Erreurs` regroupe les jobs `failed` et `cancelled`

## Ligne de download
- titre principal
- artiste en metadonnee secondaire
- cover ou placeholder
- etat ou progression
- action contextuelle a droite

## Actions
- `Changer la version audio` recherche une version YouTube Music puis soumet un
  remplacement global explicite, également pour les identités historiques. Le
  dialogue précise cette portée ; une erreur de recherche ou de soumission est
  affichée distinctement d'une recherche sans résultat, avec le motif serveur
  disponible et le statut HTTP en repli. Aucun POST n'est rejoué automatiquement.
  La saisie annule immédiatement la recherche précédente et lance la suivante
  après 400 ms ; une réponse tardive ne remplace pas les derniers résultats. La liste affichée
  reste un instantané immuable pendant son affichage différé Compose, y compris
  lorsqu'on efface la recherche. Les vidéos sans identifiant sont ignorées et
  chaque identifiant n'apparaît qu'une fois. Pendant l'envoi d'un choix, recherche,
  aperçu et annulation sont désactivés ; un refus rend le choix à nouveau possible.
  Après réussite du job manuel le plus récent de la piste, la nouvelle copie
  privée est téléchargée et validée avant remplacement atomique. Le fichier
  MediaStore d'origine, les favoris et les métadonnées sont conservés. Une
  révision déjà appliquée n'est pas retéléchargée ; un changement de compte ou
  de lien média pendant le transfert interdit sa publication. En cas d'échec,
  l'ancienne copie reste lisible et une Snackbar signale l'échec de récupération.
- `Reessayer` pour `failed` et `cancelled`
- `Choisir` pour `requires_resolution`
- `Lire` quand le contenu est disponible
- rafraichir manuellement les jobs depuis la TopBar

## Etats
- liste vide par filtre
- progression en temps reel
- erreur par job
- succes avec acces direct a la piste
- choix de version YTM requis avec alerte Snackbar globale ("Choisir" pour 1 titre ou redirection vers Téléchargements pour un lot)
- erreur reseau non bloquante
- stockage des fichiers physiques sous `context.filesDir/downloads/{trackId}.mp3`
