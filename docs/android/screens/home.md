# Home Screen

## Role
Point d'entree principal de l'application, centre sur la reprise d'ecoute et les acces rapides.

## Structure generale
- scroll vertical unique avec barre AURA
- rail `Reprendre` (favoris, playlists, albums et artistes)
- carte du mix hebdomadaire illustrée, sous `Reprendre`
- seconde carte « Exploration artistes », indépendante, sous le mix hebdomadaire
- lignes `Téléchargés récemment`, pochettes et actions de bibliothèque
- disposition canonique : `home-layout.md`

## Header
- logo et titre AURA ; demande d’autorisation audio uniquement si nécessaire
- Aucun bandeau global d'identification ISRC. Le suivi et les confirmations restent accessibles depuis Paramètres → Vérifier les ISRC ; le traitement de fond est conservé.

## Bloc reprise d'ecoute
- rail `Reprendre`, favoris puis playlists, albums et artistes disponibles
- pochettes plus grandes sans cadre extérieur ; favoris orange sur graphite
- toucher une carte ouvre sa destination ; le mini-lecteur existant reprend la lecture

## Playlists recentes
- en-tete de section
- rail horizontal de cartes playlist
- chaque carte montre cover, nom et compteur approximatif de pistes
- toucher une carte ouvre `Playlist Detail`

## Mixes et recommandations
- la section « Ta découverte de la semaine » remplace l'ancienne carte AURA Mix inactive
- trente titres inconnus du compte, préparés dans le cloud depuis les écoutes et favoris AURA
- nouvel ensemble le lundi à partir de 06:00 Europe/Paris ; renouvellement manuel depuis la carte prête ou en échec
- pendant la préparation, compteur et progression sont visibles ; titres et lecture inaccessibles avant trente titres distincts disponibles, mais détail complet de préparation accessible
- titre et pochette ouvrent la page de mix (`mix-detail.md`) ; lecture directe et mélange aux favoris depuis la carte ou cette page
- aucune modification des favoris ni copie hors ligne automatique ; la préparation continue app fermée
- une erreur de connexion reste locale à cette section, sans bloquer la bibliothèque
- contrat et limites : `docs/architecture/weekly-discovery.md`
- Exploration artistes possède sa commande de renouvellement, sa procédure et ses
  avis. La couverture du catalogue et les raisons de choix restent dans la préparation ;
  la page principale reste compacte et l'avis positif est annulable sans retrait de bibliothèque. Le lecteur choisit
  les avis du bon mix depuis le contexte de file. Les deux restent inaccessibles
  avant trente titres prêts. Contrat : `docs/architecture/artist-exploration.md`.

## Acces rapide aux downloads
- quatre titres téléchargés récemment au maximum, avec vraie pochette
- toucher une ligne joue la liste récente ; cœur et menu de bibliothèque
- ajout à la file et aux playlists, ouverture artiste/album quand leur ID est disponible

## Boutons et actions
- cartes de reprise : ouvrir favoris, playlist, album ou artiste
- mix : ouvrir, écouter, mélanger aux favoris ; menu de préparation/renouvellement
- préparation : détail complet sans acquisition supplémentaire
- titres récents : lecture, favoris et menu d’actions

## Etats
- vide si aucune bibliotheque n'est disponible
- reprise seule si aucune recommandation n'est prete
- erreur online non bloquante pour les suggestions enrichies

## Bibliothèque et pouces des mix

Les titres préparés par découverte sont masqués des listes de bibliothèque jusqu’à
un ajout explicite. La feuille du mix propose « Ajouter à la bibliothèque ». Dans
le lecteur des titres recommandés, les pouces encadrent précédent/suivant : haut
ajoute sans favori automatique ; bas exclut des prochains mix et passe au suivant.
Un refus peut être annulé. Les copies et ISRC sur le VPS sont conservés ; les titres
non ajoutés/non refusés peuvent être proposés à nouveau.

Le mélange aux favoris suit deux favoris puis une découverte, avec provenance
de file et doubles étincelles orange dans le lecteur et la file. Les favoris sont
mélangés par cycles si nécessaire ; le shuffle global est désactivé au lancement.
« Voir la préparation du mix » ouvre les graines, radios, décisions et titres
retenus. Disponible aussi pendant la préparation ; « Actualiser » ne renouvelle
pas le mix et ne crée aucune acquisition. Les anciens mix sans trace le signalent.

## Conservation et fraîcheur

Contrat canonique : `docs/architecture/home-state-and-cloud-recency.md`. Les sections restent visibles entre les visites ; une vérification en cours ne devient pas une erreur après un délai arbitraire. Les quatre titres récents sont des acquisitions cloud datées et visibles, sans recours à la date de modification Room.
