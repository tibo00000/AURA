# Home Screen

## Role
Point d'entree principal de l'application, centre sur la reprise d'ecoute et les acces rapides.

## Structure generale
- scroll vertical unique
- header haut avec salutation ou titre contextuel
- bloc de reprise d'ecoute
- rail de playlists recentes
- rail de mixes et recommandations
- acces rapide aux downloads

## Header
- titre de contexte type `Bonsoir` ou `Accueil`
- sous-texte facultatif rappelant la derniere activite

## Bloc reprise d'ecoute
- carte hero large
- affiche la piste ou la playlist la plus recente
- bouton `Reprendre`
- bouton `...`
- toucher la carte ouvre `Player` si une lecture resumable existe

## Playlists recentes
- en-tete de section
- rail horizontal de cartes playlist
- chaque carte montre cover, nom et compteur approximatif de pistes
- toucher une carte ouvre `Playlist Detail`

## Mixes et recommandations
- la section « Ta découverte de la semaine » remplace l'ancienne carte AURA Mix inactive
- trente titres inconnus du compte, préparés dans le cloud depuis les écoutes et favoris AURA
- nouvel ensemble le lundi à partir de 06:00 Europe/Paris ; renouvellement manuel depuis la carte prête ou en échec
- pendant la préparation, seul le compteur est visible ; carte et lecture inaccessibles avant trente titres disponibles
- « Ouvrir mon mix » présente une feuille avec les titres et deux actions : écouter les trente titres ou les mélanger aux favoris
- aucune modification des favoris ni copie hors ligne automatique ; la préparation continue app fermée
- une erreur de connexion reste locale à cette section, sans bloquer la bibliothèque
- contrat et limites : `docs/architecture/weekly-discovery.md`

## Acces rapide aux downloads
- carte ou ligne dediee
- affiche un compteur de jobs en cours ou en erreur si disponible
- touche ouvre `Downloads`

## Boutons et actions
- `Reprendre`
- toucher une carte playlist
- toucher une carte de mix
- ouvrir `Player`
- ouvrir `Downloads`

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
