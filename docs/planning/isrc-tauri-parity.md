# [Parité Desktop Tauri] Propager Track.isrc et appliquer la comparaison musicale commune

Statut : ticket validé, brouillon local. La revue automatique du 2026-12-02 a
refusé la publication de détails internes sans autorisation explicite de partage
avec GitHub. Aucun ticket distant créé. Ce contenu est prêt à relire.

Issue parente : [ISRC sur Track](isrc-feature-issue.md), à lier après publication.
Labels proposés : `enhancement`, `cross-platform`.

## Besoin et contrat commun

Appliquer le [contrat ISRC](../architecture/isrc-track-contract.md) aux clients
Desktop Tauri. `isrc?: string | null`, normalisé, facultatif, sans unicité,
Recording, fusion ou suppression. Préserver références techniques, éditions et
occurrences. L'ISRC cible reste stable lors d'un remplacement audio.

Même code valide : preuve forte d'identité ; codes différents : enregistrements
distincts. Contradictions explicites, décisions utilisateur de liaison ou de
distinction préservées. Sans code valide : replis historiques. Comparateur pur,
sans réseau. Favoris par trackId, répétitions volontaires en playlist conservées.
Nouveauté du mix par enregistrement ; un mélange automatique avec favoris évite
plusieurs représentants du même code.

## Plateformes et dépendances

- [ ] Backend : référencer le contrat facultatif et les API de l'Issue parente.
- [ ] Android/shared : reprendre les fixtures communes de l'Issue parente.
- [ ] Desktop Tauri : réaliser et vérifier les tâches ci-dessous.
- [ ] Docs : actualiser la matrice de parité et l'Issue après vérification.

T dépend de L1 stable et des API L2 disponibles. Backend et Android ne dépendent
pas de T. Aucune exception permanente à la parité. Les travaux Tauri en cours ne
sont ni déplacés, ni fusionnés, ni réinitialisés pour ce lot.

## Tâches Desktop Tauri

- [ ] Ajouter `Option<String>` facultatif/defaulté dans les modèles Rust
  `SyncFileItem`, `CloudTrack`, `TrackSummary` et les mappers bootstrap/recherche.
- [ ] Ajouter `isrc?: string | null` aux types TypeScript, préserver les conversions.
- [ ] Distinguer `source_metadata.isrc` de l'ISRC du Track audio lié à une occurrence.
- [ ] Adapter recherche et rapprochements à la spécification musicale ; conserver
  toutes les éditions et les références d'origine.
- [ ] Reprendre `contracts/fixtures/isrc.json` : format/conservation L1, identité L4.
- [ ] Garder trackId/internalId, clés UI, favoris, snapshots, tickets, cache et
  autorisations ; le clic lit la ressource effectivement choisie.
- [ ] Tests Rust/TS et contrôle de types ciblés, sans packaging ou installation
  implicite ; renseigner BUILD et le suivi GitHub.

## Acceptation

- [ ] Serveur omettant isrc et client ignorant isrc : fonctionnement compatible.
- [ ] Même ISRC Spotify/Deezer : rapprochement fort, références conservées.
- [ ] Même ISRC sur deux albums : deux éditions restent disponibles.
- [ ] Codes valides différents, même titre/artiste : pas de faux doublon.
- [ ] Code absent/null/invalide : repli historique sans crash ni effacement.
- [ ] Contradiction référence/ISRC : état explicite sans écrasement silencieux.
- [ ] Lien audio confirmé ou remplacement : ISRC cible et choix utilisateur conservés.
- [ ] Queue, stream, cache et authentification : aucune régression.
