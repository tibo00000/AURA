# Suivi de l’évolution ISRC sur Track

Issue fonctionnelle canonique : [ISRC #5](https://github.com/tibo00000/AURA/issues/5),
publiée le 2026-12-02 après autorisation explicite. La spécification et les cases
par plateforme sont suivies dans GitHub ; le [contrat](../architecture/isrc-track-contract.md)
et les schémas restent les références techniques du dépôt.

L1/L2 sont validés ; leur activation distante nécessite des autorisations
distinctes. L3 capture/synchronisation est validé. L4 applique la
[politique musicale commune](../architecture/musical-comparison-policy.md) aux
parcours backend, shared, Android et JVM. L’[inventaire des 76 familles](isrc-comparison-inventory.md)
justifie chaque adaptation ou maintien d’identité technique.
La validation Android exige les deux tâches décrites dans BUILD.md et la
[procédure](../android/local-test-verification.md).
L5 n’est pas commencé et attend la validation utilisateur de L4. La
[parité Tauri #6](https://github.com/tibo00000/AURA/issues/6) reste indépendante,
non commencée et non bloquante ; l’Issue parente reste ouverte jusqu’à la parité.
Les résultats d’exécution sont consignés dans BUILD.md, sans annoncer une
activation distante ni un client déployé.
