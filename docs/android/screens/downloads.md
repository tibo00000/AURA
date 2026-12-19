# Downloads Screen

## Role
Suivre les traitements d'acquisition audio et les actions disponibles pour chaque titre.

## Reference de layout
- Voir `docs/android/screens/downloads-layout.md` pour le schema visuel de reference.

## Structure generale
- header avec titre `Telechargements`
- bouton de rafraichissement manuel dans la TopBar (`Icons.Rounded.Refresh`)
- compteur du nombre de titres suivis
- liste verticale reactive de jobs
- dialogue de choix de version quand un job demande une resolution utilisateur

## Inventaire des traitements
- liste commune des jobs connus, avec clés stables `jobId`
- compteur global, ou `Aucun téléchargement` quand la liste est vide
- action TopBar `Vider la file d'attente` : confirmation avant réinitialisation de l'historique ; les fichiers audio sont conservés

## Ligne de download
- Job actif sans pourcentage exploitable : « Préparation… » et barre indéterminée ; aucune fausse valeur0%.
- Pourcentage connu : libellé et valeur alignés au-dessus d'une barre pleine largeur de6dp, piste visible sur le fond graphite, transition courte entre les valeurs réellement reçues. NaN/infinis sont indéterminés, valeurs positives bornées à100%.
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
- `Choisir` pour `requires_resolution` : dialogue épuré ouvert sur les propositions YouTube Music, avec lien discret `Chercher sur SoundCloud ›` en bas de liste (ou bouton tonal dans l'état vide YouTube). En mode repli SoundCloud, un champ de recherche libre affine la requête, chaque ligne affiche cover, titre, uploadeur, durée, likes monochromes (`♥`), aperçu externe (`↗`) et bouton `Choisir` transmettant `provider="soundcloud"`. Un retour `‹ YouTube` restaure la liste YouTube déjà en mémoire sans requête supplémentaire.
- `Changer la version audio` : même style sobre et même repli manuel SoundCloud (avec durée de référence locale pour affiner le classement), en conservant le cache YouTube en mémoire lors du retour.
- `Lire` quand le contenu est disponible
- rafraichir manuellement les jobs depuis la TopBar

## Etats
- état vide commun
- progression en temps reel
- erreur par job
- succes avec acces direct a la piste
- choix de version YTM requis avec alerte Snackbar globale ("Choisir" pour 1 titre ou redirection vers Téléchargements pour un lot)
- erreur reseau non bloquante
- stockage des fichiers physiques sous `context.filesDir/downloads/{trackId}.mp3`
