# Suivi de l’évolution ISRC sur Track

Issue fonctionnelle canonique : [ISRC #5](https://github.com/tibo00000/AURA/issues/5),
publiée le 2026-12-02 après autorisation explicite. La spécification et les cases
par plateforme sont suivies dans GitHub ; le [contrat](../architecture/isrc-track-contract.md)
et les schémas restent les références techniques du dépôt.

L1/L2 sont validés ; leur activation distante nécessite des autorisations
distinctes. L3 capture/synchronisation Android est implémenté et vérifié localement. La validation 50k requiert les deux tâches décrites dans BUILD.md et dans la
[procédure de vérification](../android/local-test-verification.md). L4/L5 et la [parité Tauri #6](https://github.com/tibo00000/AURA/issues/6)
restent suivis dans l’Issue ; celle-ci ne se ferme pas sur la seule livraison backend.
