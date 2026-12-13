# Recherche — présentation Android

Contrat fonctionnel : [Recherche](search.md). Le système visuel sombre AURA, Outfit, graphite et orange est conservé.

## Structure
Un `RouteScaffold` contient une seule liste verticale paresseuse. Aucun onglet Bibliothèque/En ligne ni filtre par type. Le lecteur réduit et la navigation principale existants restent dans le shell de l'application.

| État | Présentation |
|---|---|
| Champ vide | Titre Recherche, champ et accès aux téléchargements, recherches récentes en lignes simples |
| Saisie de trois caractères ou plus | Cinq suggestions locales maximum sous le champ ; clavier Android habituel |
| Validation | Clavier fermé et focus retiré, shimmer de pistes pendant la recherche complète |
| Résultats | Sections communes Titres, Artistes, Albums ; deux sources entrelacées dans chaque famille |
| Catalogue indisponible | Résultats de bibliothèque conservés, erreur non bloquante si nécessaire |
| Aucune correspondance | Un seul état vide pour la recherche entière |

## Champ et suggestions
- `SearchBarInput` : champ graphite, arrondi 16 dp, hauteur minimale 56 dp qui peut grandir avec la police ; loupe 20 dp, effacement à droite si nécessaire, action clavier Search.
- Entrée physique et pavé numérique : une soumission au relâchement, hors confirmation de composition IME.
- `LocalSuggestionsSection` : lignes compactes sous le champ avec image ou symbole neutre, nom et sous-titre ; aucune bande de suggestions attachée au clavier.
- L'historique n'est visible que lorsque le champ est vide, sans carte par ligne.

## Liste commune
- `unifiedSearchContent` émet les familles et leurs lignes directement dans la liste paresseuse, avec des clés stables par famille/source/identifiant.
- Famille du meilleur artiste ou album en premier lorsqu'elle est identifiée ; titres en premier autrement.
- Titres : composants et actions existants selon la provenance, avec leur disponibilité réelle. Les identifiants de lecture/acquisition ne changent pas lors du rapprochement visuel.
- Artistes/albums : `SearchBrowseRow`, image 52 dp, hauteur minimale 60 dp, texte flexible sur deux lignes et chevron. Artistes ronds, albums arrondis 8 dp ; ouverture du détail au toucher.
- Dix titres, trois artistes et trois albums initialement. Une seule action Voir tous les résultats déplie le reste ; pas de sélecteur supplémentaire.
- Les titres sont tronqués proprement ; les lignes peuvent grandir avec la police. Pochettes chargées par Coil, sans décodage ni accès bloquant sur le fil UI.

## Vérification
`SearchInputUiTest` et `UnifiedSearchUiTest` couvrent validation, retrait de focus, position des suggestions, coexistence des sources, actions, identités, ISRC, hors ligne et état vide. Le rendu est contrôlé sur le téléphone connecté avant livraison. Les pages artiste et album ne sont pas redessinées.
