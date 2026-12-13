# AURA Documentation Map

Ce dossier contient la source de verite documentaire du projet AURA.

## Conventions
- La documentation de reference vit en Markdown.
- `llms.txt` est l'index semantique de haut niveau.
- `llms-full.txt` est la concatenation canonique des documents ci-dessous.
- Chaque fichier doit couvrir un seul sujet et annoncer explicitement ses dependances.
- Les noms de fichiers doivent rester stables afin de limiter les changements dans l'index semantique.
- Les regles de redaction et de maintenance sont definies dans `docs/documentation/style-guide.md`.

## Ordre canonique de concatenation
1. `AGENTS.md`
2. `BUILD.md`
3. `docs/adrs/001-machine-friendly-docs.md`
4. `docs/adrs/002-android-native-client.md`
5. `docs/adrs/003-backend-fastapi-supabase.md`
6. `docs/adrs/004-provider-adapter-strategy.md`
7. `docs/adrs/005-mcp-bridge.md`
8. `docs/adrs/006-online-search-backend-only.md`
9. `docs/adrs/007-desktop-client-cmp.md`
10. `docs/adrs/008-desktop-tauri-online-only.md`
11. `docs/architecture/engineering-rules.md`
12. `docs/architecture/multi-client-parity-and-github-workflow.md`
11. `docs/architecture/isrc-track-contract.md`
12. `docs/architecture/musical-comparison-policy.md`
13. `docs/architecture/metadata-conservation.md`
14. `docs/architecture/weekly-discovery.md`
15. `docs/planning/isrc-feature-issue.md`
16. `docs/planning/isrc-comparison-inventory.md`
17. `docs/planning/isrc-tauri-parity.md`
18. `docs/documentation/style-guide.md`
19. `docs/product/vision.md`
20. `docs/product/navigation.md`
21. `docs/product/user-flows.md`
22. `docs/domain/entities.md`
23. `docs/domain/data-relationships.md`
24. `docs/domain/playback-model.md`
25. `docs/domain/playback-user-flows.md`
26. `docs/domain/provider-architecture.md`
27. `docs/android/app-architecture.md`
28. `docs/android/local-persistence.md`
29. `docs/android/local-test-verification.md`
30. `docs/android/metadata-editor.md`
31. `docs/android/room-schema.md`
32. `docs/android/room-relationships.md`
33. `docs/android/navigation.md`
34. `docs/android/ui/design-system.md`
35. `docs/android/ui/components.md`
36. `docs/android/ui/component-states.md`
37. `docs/android/ui/screen-composition.md`
38. `docs/android/ui/ui-performance.md`
39. `docs/android/player/architecture.md`
40. `docs/android/player/queue-rules.md`
41. `docs/android/player/states-and-events.md`
42. `docs/android/screens/home.md`
43. `docs/android/screens/home-layout.md`
44. `docs/android/screens/search.md`
45. `docs/android/screens/search-layout.md`
46. `docs/android/screens/library.md`
47. `docs/android/screens/library-layout.md`
48. `docs/android/screens/favorites-layout.md`
49. `docs/android/screens/playlists.md`
50. `docs/android/screens/playlists-layout.md`
51. `docs/android/screens/player.md`
52. `docs/android/screens/player-layout.md`
53. `docs/android/screens/artist.md`
54. `docs/android/screens/artist-layout.md`
55. `docs/android/screens/album.md`
56. `docs/android/screens/album-layout.md`
57. `docs/android/screens/downloads.md`
58. `docs/android/screens/downloads-layout.md`
59. `docs/android/screens/settings.md`
60. `docs/android/screens/cloud-sync.md`
61. `docs/android/screens/cloud-sync-layout.md`
62. `docs/desktop/app-architecture.md`
    - `docs/desktop/tauri-architecture.md`
    - `docs/desktop/tauri-install-and-test.md`
    - `docs/desktop/screens-layout.md`
    - `desktop/DESIGN.md`
63. `docs/server/architecture.md`
64. `docs/server/api-contract.md`
65. `docs/server/sync-conflict-resolution.md`
66. `docs/server/sync-batch-api.md`
67. `docs/server/api-sync-flows.md`
68. `docs/server/jobs.md`
69. `docs/server/database-postgres.md`
70. `docs/server/postgres-relationships.md`
71. `docs/server/storage.md`
72. `docs/server/providers/deezer.md`
73. `docs/server/providers/streaming-bridge.md`
74. `docs/server/security-and-secrets.md`
75. `docs/mcp/overview.md`
76. `docs/mcp/resources.md`
77. `docs/mcp/use-cases.md`
78. `docs/ops/logging-observability.md`
79. `docs/ops/env-vars.md`
80. `docs/ops/hosting-strategy.md`
81. `docs/ops/security-lot1-intervention.md`
82. `docs/ops/security-lot3-candidate.md`
83. `docs/ops/security-lot3-preflight.md`
84. `docs/ops/ota-deployment-guide.md`
85. `docs/ops/security-lot5-local-validation.md`
86. `docs/ops/security-lot5-candidate.md`
87. `docs/ops/security-lot5-window-decisions.md`
88. `docs/android/screens/mix-detail.md`

## Rythme de mise a jour
- Toute creation ou suppression d'un document impose une mise a jour de `llms.txt`.
- Toute modification de structure impose une regeneration de `llms-full.txt`.
- Les documents produit et domaine doivent etre valides avant de documenter une implementation detaillee.
- Toute modification documentaire doit respecter `docs/documentation/style-guide.md`.

## Outils de verification

- `server/scripts/verify_security_lot1_local.py` : sonde hors ligne Auth, streaming synthétique et journaux Uvicorn ; procédure et limites dans `docs/server/security-and-secrets.md` et `docs/ops/logging-observability.md`.

- `server/scripts/test_user_isolation_postgres.py --download-cancellation` : assertions PostgreSQL jetables des lots2/3, sans réseau distant ni données réelles ; contrat et limites dans `docs/server/jobs.md`.

- `server/tests/test_sec0032_regressions.py`, `test_download_admission_recovery.py` et `test_download_cache_provenance.py` : reproductions F1–F6, supervision, concurrence et provenance du cache ; invariants et limites dans `docs/server/jobs.md` et `docs/server/storage.md`.

- `server/ops/sec0033/` : contexte allowlisté, recette hors réseau et vérification embarquée du candidat autonome SEC-003 ; contrôles R1/R2 dans `server/tests/test_sec0033_robustness.py`.

- `server/ops/sec0034/` : préflight stdin à sortie expurgée et comptages SQL READ ONLY, sans exécution distante implicite ; tests préparatoires dans `server/ops_tests/test_sec0034_preflight.py`.

- `server/ops/sec0052/` : contrôles de sauvegarde et de restauration, historique SQLite et validation synthétique du backend. La [procédure de déploiement](ops/security-lot5-candidate.md) indique les configurations et commandes à utiliser.
