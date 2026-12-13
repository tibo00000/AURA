# Suivi de parité Tauri — ISRC

Ticket validé et publié après autorisation explicite :
[Parité Desktop Tauri #6](https://github.com/tibo00000/AURA/issues/6),
lié à l’[Issue fonctionnelle #5](https://github.com/tibo00000/AURA/issues/5).
Statut d’implémentation Tauri : `not_started`.

Le ticket suit les modèles Rust/TypeScript, les mappers bootstrap/recherche,
les fixtures et comparaisons musicales. Son contrat est défini dans
[ISRC sur Track](../architecture/isrc-track-contract.md). L’ISRC cible de
l’occurrence reste distinct du Track utilisé pour l’audio.

T dépend du contrat L1 stable et des API L2 disponibles. Backend et Android ne
dépendent pas de T ; aucune exception permanente à la parité. Les travaux du
checkout Tauri sont conservés sans modification, déplacement, fusion ou reset.
La livraison Tauri, ses tests et sa mise à jour de statut relèvent de ce ticket.

Les DTO L3 Android/shared prennent en charge `isrc_conflict` facultatif/nullable
et `reason` facultatif/nullable. La transition conserve la cible connue lorsqu’un
résultat hérité omet le code ; une contradiction est placée en `needs_review`.
La parité Rust/TypeScript reprend ces règles et les fixtures communes sans
nécessiter de code partagé Kotlin/Rust. La disponibilité distante des API L2
reste à vérifier lors du développement du ticket.

## Adaptations de comparaison

Reprendre les cinq résultats `strong`, `approximate`, `distinct`, `conflict`,
`unknown` de la [politique](../architecture/musical-comparison-policy.md), avec
les décisions explicites prioritaires. Les fixtures `comparison_policy`,
`automatic_representatives` et `novelty_policy` complètent la normalisation L1.
Les index sont multivalués ; une clé faible sans code ne joint pas deux ISRC distincts.
La cible conserve son ID/ISRC et la queue son internalId ; la ressource audio
équivalente utilise son vrai ID pour l'accès authentifié. L'équivalence ne vaut
pas preuve de téléchargement/sauvegarde du fichier cible ni favori groupé.
`known_tracks` facultatif est décrit dans le contrat API pour les clients exposant
la découverte. Les occurrences source_isrc restent séparées de l'audio choisi.
Les familles C12, U37–U41 et la partie Tauri de C14/A07 sont suivies dans #6 ;
aucun code Rust/TypeScript n'est inclus dans L4. La matrice canonique ISRC se
trouve dans `docs/architecture/isrc-track-contract.md`.

## Réserves L4 et adaptations L4.1

La relecture L4 a révélé une admission A→B limitée aux playlists et des
constructions synchrones/répétées d'index dans les interfaces Android/JVM.
L'intervention L4.1 corrige ces parcours sans toucher au checkout Tauri.
La livraison fonctionnelle définitive reste soumise à validation utilisateur.

Le ticket #6 doit reprendre les garanties suivantes dans ses propres mécanismes :
- Identité/métadonnées/pochette/album/ISRC/favori/historique de la cible A ;
  ID réel de B pour accès, éviction et opérations physiques.
- Provenance interne, occurrence stable et session toujours contrôlées ;
  équivalence musicale sans autorisation implicite de ressource.
- Remplacement explicite de A prioritaire, sans modifier l'ISRC cible ;
  remplacement/inaccessibilité de B et changement de compte invalidant la liaison.
- Restauration depuis les cibles, puis nouvelle résolution des droits et ressources.
- Index multivalués partagés par leur vue, calculés hors UI ; pas de construction
  par ligne/recomposition, ni de publication d'un résultat obsolète/d'un autre compte.
- Tests d'intégration cible/ressource et mesures à grande bibliothèque propres au client.

L'implémentation Kotlin (révision mémoire de source, préférences locales) n'impose
pas un schéma Rust/TypeScript identique. Le contrat fonctionnel est commun.
Aucun regroupement visuel par ISRC n'est inclus ; T reste `not_started`, ouvert
et indépendant. Aucun changement de D3, des favoris ou des statistiques.

## Parité de l’enrichissement L5

Le contrat de résolution existant accepte isrc_only facultatif (défaut false),
pour réutiliser un code connu ou résoudre une référence Deezer exacte sans
recherche textuelle. Le rattrapage Android sépare ses états de la transition
historique, reprend après interruption, respecte les réglages réseau et affiche
analysés/ISRC ajoutés sans bloquer la lecture. Le ticket #6 doit reprendre le
contrat et cette expérience selon les infrastructures Tauri existantes, sans
importer les tables Room ou imposer le calendrier Android. T reste non commencé.

## Complément : pistes sans référence catalogue

L'utilisateur autorise le rapprochement automatique strict puis une revue
persistante des cas restants. Critères communs dans le contrat ISRC : titre
complet/qualificatifs, artiste complet, album connu, durée proche, candidat
unique non tronqué et détail exact confirmé. Pas de certification audio.
Le choix manuel d'un enregistrement ou « Laisser sans ISRC » conserve toutes
les autres informations et évite les nouvelles propositions automatiques.
Android inventorie une seule fois après L5 ; les décisions locales ne sont pas
une nouvelle API cloud. Tauri devra définir son équivalent pour les cibles
en ligne selon ses infrastructures ; aucun scanner local n'est exigé.
Ce complément est publié pour backend/Android en 0.10.0/code16. Ticket #6 indépendant,
non commencé et non bloquant ; aucun fichier Rust/TypeScript modifié.

## Correctif de revue et historique — candidat local

Le backend de recherche projette une durée inconnue à 0 pour les clients anciens ;
les clients doivent aussi accepter omission/null sans perdre tous les résultats.
Une durée inconnue ne permet pas un rapprochement automatique strict.
Le contrat de correction personnelle ajoute un remplacement explicite gardé par
ancien ISRC/révision ; les écritures ordinaires conservent les codes connus.
Android prévoit le passage temporaire, la revue des éléments déjà traités, le
snapshot du choix futur et l'indicateur « Titre différent ». L'ancien choix exact
n'est pas connu lorsque seul le code a été enregistré. Tauri devra reprendre ces
garanties selon ses infrastructures ; aucun schéma Room ne lui est imposé.
Développement et publication Tauri restent indépendants, non commencés.

## Contrôle rétrospectif des ISRC — candidat local

Le contrat facultatif `lookup_isrc` et le résultat `catalogue_track_id` permettent
un contrôle en lecture seule des codes déjà attribués. Distinguer « Votre choix »
(snapshot véritable) de « Retrouvé par ISRC » (édition actuelle du catalogue).
Le badge et le filtre « Titres différents » servent à la revue, sans correction
automatique ; mémoriser les résultats et borner les requêtes. Les anciens clients
et le mode `isrc_only` historique restent compatibles. Aucun registre Room imposé
à Tauri. Complément de #5/#6, Tauri toujours `not_started`, non bloquant et préservé.

## Publication backend et Android 0.12.0

Publiés après autorisation le 6 décembre 2026, signature et SHA publics vérifiés.
Le contrat lookup_isrc et la correction personnelle sont disponibles côté backend ;
les snapshots de choix/contrôles restent locaux au client Android. Reprendre les
garanties fonctionnelles et distinguer le vrai choix du résultat catalogue actuel.
Suivi #5/#6 ; Tauri reste not_started, indépendant et non bloquant. Aucun code ni
travail local Rust/TypeScript modifié ou intégré dans cette publication.
