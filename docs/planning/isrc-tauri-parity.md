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
