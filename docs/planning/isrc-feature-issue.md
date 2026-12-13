# Suivi de l’évolution ISRC sur Track

Issue fonctionnelle canonique : [ISRC #5](https://github.com/tibo00000/AURA/issues/5),
publiée le 2026-12-02 après autorisation explicite. La spécification et les cases
par plateforme sont suivies dans GitHub ; le [contrat](../architecture/isrc-track-contract.md)
et les schémas restent les références techniques du dépôt.

L1/L2 sont validés ; leur activation distante est autorisée et réalisée le
4 décembre 2026. L3 capture/synchronisation est livré. L4 applique la
[politique musicale commune](../architecture/musical-comparison-policy.md) aux
parcours backend, shared, Android et JVM. L’[inventaire des 76 familles](isrc-comparison-inventory.md)
justifie chaque adaptation ou maintien d’identité technique.
La validation Android exige les deux tâches décrites dans BUILD.md et la
[procédure](../android/local-test-verification.md).
L5 est livré avec le suivi non bloquant dans la publication Android 0.9.0. La
[parité Tauri #6](https://github.com/tibo00000/AURA/issues/6) reste indépendante,
non commencée et non bloquante ; l’Issue parente reste ouverte jusqu’à la parité.
Les résultats d’exécution, la migration appliquée et la publication backend/OTA
sont consignés dans BUILD.md ; aucune installation native automatique n’est annoncée.

## Réserve de livraison et intervention L4.1

Le commit L4 c2f0a55f est conservé. Ses suites automatisées et ses choix
architecturaux sont validés ; la validation fonctionnelle définitive est réservée
après découverte de l'admission A→B limitée aux playlists et d'index UI synchrones.
L4.1 traite l'admission, le cycle de vie et la publication asynchrone des index,
avec vérification Room/Media3 et mesures TrackLookupIndex Android 50k.
Les résultats et les échecs intermédiaires sont consignés dans BUILD.md.
L4.1 ne change ni schéma Track/API, ni D3/favoris/statistiques, ni le périmètre L5.
La validation utilisateur reste nécessaire avant L5 ; #5 et #6 restent ouverts.

## Livraison L5 et publication 0.9.0

L’utilisateur a autorisé L5 puis demandé une publication OTA à la place du
transfert USB. La migration préparée est autorisée nominativement à AURA
production et appliquée sous la version 20261204122547. Backend actif, APK
0.9.0/code15 signé et publié ; SHA public fdd143f00d82dff49460d6c5212e9c2d4e37c3b4c73a8039a196653f2398ddb9.
Vérifications : 602 backend Linux, 304 Android + benchmark obligatoire 1145/18/7 ms,
32 shared et 32 JVM réussis. L’application continue à fonctionner pendant le
rattrapage, qui respecte la politique réseau et reprend à la prochaine ouverture.
#5 reste ouvert jusqu’à la parité #6 ; Tauri demeure non commencé et non bloquant.

## Complément autorisé : pistes locales sans référence

Après essai de 0.9.0, l'utilisateur autorise l'ajout automatique des ISRC pour
les correspondances très sûres, puis la revue manuelle des autres. Le nombre
« ISRC ajoutés » ne représente pas le total de codes déjà présents ; les états
inconnus L5 ne prouvent pas l'absence de code dans le catalogue.
Critères, inventaire unique, décisions persistantes et limites réseau sont
définis dans le contrat ISRC. L'écran « Identifier les morceaux » est accessible
depuis les paramètres et la bannière. Les informations personnelles et l'audio
restent inchangés. Après accord explicite, backend et OTA 0.10.0/code16 publiés
le 4 décembre 2026 à 13:47:56Z, SHA public/signature vérifiés. Aucune nouvelle
migration ; mise à jour par l'installateur Android requise côté utilisateur.
#6 suit la parité indépendamment, sans modification Tauri.
