# Album Screen Layout

## Objectif
Definir un layout canonique pour `Album` en distinguant les variantes locales et online, avec une hero cover qui peut etre enrichie apres ouverture quand l'album est d'abord connu localement sans image.

## Architecture verticale
- bouton retour
- hero album
- barre d'actions
- liste verticale des pistes

## Hero local
- grande cover carree ou placeholder graphique si `albums.cover_uri` manque
- titre album
- artiste cliquable
- metadonnees locales : nombre de pistes connues, annee si disponible, mention `Dans votre bibliotheque`
- mise a jour reactive si une cover ou une date de sortie est enrichie ensuite

## Hero online
- cover distante prioritaire
- titre album
- artiste principal
- metadonnees online : date de sortie, nombre de pistes, source online

## Differences de comportement
- album local : ouverture immediate depuis `Room`, sans attente reseau
- album online : depend du payload backend detail
- album hybride : tracklist locale + hero enrichi quand un mapping backend est connu

## Actions
- Bouton lecture orange de 56 dp, icône seule ; aléatoire de 48 dp à côté.
- À droite, nuage en contour de 48 dp pour l'album complet vers le cloud AURA.
- Compteur `n/total` sans texte permanent ; progression, reprise et choix de
  version signalés par leur icône et un court retour si nécessaire.
- Les libellés TalkBack nomment chaque action et son état.

## Liste des pistes
- `TrackRow` standard
- ordre canonique local si l'album est local-only
- ordre backend si l'album est online ou si une version canonique enrichie est disponible

## Etats
- `loading_local`
- `local_ready_without_cover`
- `local_ready_with_cover`
- `hybrid_enriching`
- `online_ready`
- `online_error_non_blocking`
