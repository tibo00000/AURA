# ISRC sur Track : contrat commun, stockage et identité musicale multiplateforme

Statut : spécification validée ; brouillon d'Issue GitHub à publier uniquement
après autorisation explicite. Aucun ticket distant créé.

## Besoin utilisateur

Améliorer les rapprochements musicaux et les suggestions entre catalogues grâce
aux ISRC déjà disponibles, en conservant toutes les pistes, éditions et occurrences.

## Décisions produit et contrat

Référence : [contrat commun](../architecture/isrc-track-contract.md).

- `Track.isrc` nullable, normalisé et indexé sans unicité ; aucune entité Recording.
- Aucun changement d'identifiant technique, fusion ou suppression automatique.
- Favoris par trackId, répétitions volontaires en playlist autorisées.
- ISRC cible indépendant de l'audio choisi et stable au remplacement.
- Comparateur commun pur, sans réseau ; contradictions et choix utilisateur explicites.
- Codes valides égaux : forte preuve ; différents : enregistrements distincts.
  Sans code : replis historiques conservés.
- Mix : nouveauté par enregistrement, codes différents admis malgré titre/artiste
  égaux, un représentant par ISRC dans les mélanges automatiques avec favoris.
- Migration additive et enrichissement progressif via les infrastructures existantes.

## Suivi par plateforme

- [ ] Backend : contrats facultatifs (L1), exposition/conservation et SQL existant (L2).
- [ ] Android/shared : stockage Room et projections (L1), capture/sync (L3).
- [ ] Backend/Android/JVM : comparaisons musicales pertinentes (L4).
- [ ] Backend/Android : enrichissement limité et reprenable (L5).
- [ ] Desktop Tauri : [ticket de parité indépendant](isrc-tauri-parity.md), à lier.
- [ ] Docs : contrat, schémas, fixtures communes, matrice de parité et validation.

L1 seul autorisé à l'implémentation. L2 attend la validation explicite de L1.
Tauri ne bloque aucun lot backend/Android ; l'Issue parente reste ouverte jusqu'à
la parité livrée. Aucun déploiement, migration distante, installation, changement
de version ou push implicitement autorisé.

## Acceptation commune

Fixtures `contracts/fixtures/isrc.json` : absent/null/invalide, normalisation,
conservation et conflits, mêmes codes entre fournisseurs/albums, codes différents
sur live/studio, choix utilisateur et occurrence liée à un autre audio.
Contrats compatibles dans les deux sens ; migration locale non destructive ;
identifiants, favoris, occurrences, fichiers et comportement technique conservés.
