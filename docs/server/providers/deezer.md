# Deezer Provider

## Role
Fournisseur de recherche online v1 pour titres, artistes et albums.

## Capacites documentees
- rechercher des titres
- rechercher des artistes
- rechercher des albums
- recuperer des metadonnees publiques utiles a l'exploration
- aider a resoudre un artiste ou un album local vers une entite backend exploitable pour enrichissement

## Regles
- Deezer est encapsule derriere un adaptateur.
- Les objets renvoyes sont mappes vers le domaine interne.
- Les erreurs, quotas et indisponibilites restent locales a l'adaptateur.

## Limites
- Deezer ne doit pas dicter le modele metier AURA.
- Les actions futures de telechargement ou streaming dependront d'autres briques que de cette seule integration.

## Conservation du catalogue pour Exploration artistes

Les réponses publiques reçues (recherche, artistes, albums, pistes et collections)
alimentent un cache durable mutualisé sur le volume existant. Les détails et
résumés gardent des niveaux de complétude/fraîcheur distincts ; les objets album/
artiste d'une même référence conservent leurs champs déjà reçus. Les codes ISRC,
UPC, dates, types de publication, genres, popularité, BPM/gain et crédits avec
rôles source sont conservés lorsqu'ils sont fournis, hors tokens et URL audio.
La collecte paginée de la discographie suit seulement l'origine configurée,
avec reprise, budgets et contrôle de complétude. Une radio n'établit pas l'identité
des artistes qui s'y trouvent. Le complément MusicBrainz et les limites du graphe
sont définis dans `docs/architecture/artist-exploration.md`.
