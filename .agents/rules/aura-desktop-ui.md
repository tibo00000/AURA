---
trigger: always_on
description: Design and UX requirements for AURA Desktop.
---

# AURA Desktop — UI/UX Rules

Ces règles s'appliquent aux modifications de l'interface Desktop.

## Philosophie
- Concevoir un véritable logiciel desktop premium.
- Privilégier la musique, la lisibilité et la fluidité.
- Ne jamais reproduire une interface mobile agrandie.
- S'inspirer de Linear, Roon, Apple Music et Tidal,
  sans copier leur identité.

## Design system
- Consulter desktop/DESIGN.md avant toute modification UI.
- Centraliser couleurs, espacements, tailles et typographie.
- Réutiliser les composants existants.
- Ne pas introduire arbitrairement de nouvelles couleurs,
  polices, ombres ou dimensions.

## Interdictions visuelles
- Dégradés purement décoratifs.
- Glassmorphism systématique.
- Boutons inutilement volumineux.
- Accumulation de cartes imbriquées.
- Abus de bordures et de séparateurs.
- Espaces vides sans justification fonctionnelle.

## Expérience desktop
- Navigation complète au clavier.
- États hover, focus, pressed et disabled cohérents.
- Menus contextuels lorsque pertinents.
- Tooltips pour les icônes non explicites.
- Gestion du redimensionnement de la fenêtre.
- Troncature propre des textes longs.

## Performances
- Préserver une interface fluide.
- Ne pas ajouter de dépendance lourde pour un effet visuel.
- Virtualiser les longues listes si nécessaire.
- Éviter les animations coûteuses et les recalculs inutiles.

## Validation obligatoire
- Lancer réellement l'application après modification.
- Capturer les écrans modifiés.
- Vérifier plusieurs tailles de fenêtre.
- Comparer les captures au DESIGN.md.
- Ne jamais considérer une compilation réussie
  comme une validation visuelle.

## Périmètre
- Ne pas modifier Android pour une tâche Desktop.
- Préserver les contrats API et les règles de sécurité.
- Ne pas introduire de régression fonctionnelle.
