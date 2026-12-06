# Revue des identifications ISRC — publication 0.12.0

Publication backend puis Android explicitement autorisée le 6 décembre 2026.
Source vérifiée : `4fcdd7fc` et `fd89984c`, base main `9e50551b` déployée en
0.11.0/code17. Nouvelle version 0.12.0/code18 ; aucun changement de dépendance.

## Expérience utilisateur

- La recherche ne se bloque plus lorsqu’un résultat n’a pas de durée.
- Retrouve tes choix d’identification et corrige un ISRC déjà attribué.
- Les anciens ISRC sont vérifiés progressivement ; un filtre signale les titres différents.
- Passe un morceau temporairement et reprends sa vérification plus tard.

Les choix futurs mémorisent le véritable résultat sélectionné. Les anciens codes
sont contrôlés par une lecture catalogue, affichée « Retrouvé par ISRC » ; une
autre édition peut présenter un titre différent. Les résultats sont mémorisés,
le réseau est borné et les corrections restent manuelles. Les informations de
la cible, les favoris et la ressource audio sont conservés.

## Validation et procédure

634 backend Linux, 340 Android fonctionnels, 40 shared, 32 JVM réussis ; benchmark
50k dédié 1217 ms (<3000), recherches 14/8 ms (<250), zéro ignoré. Résultats et
échecs intermédiaires dans BUILD.md. Compilation/signature/lint de publication
et vérifications publiques consignées ci-dessous.

Contrôle préalable des empreintes de tous les modules Python actifs contre la
base main, puis remplacement des cinq fichiers modifiés dans une image dérivée
de l’image de production existante, sans installation de dépendance. Préserver
configuration, volumes et mono-processus ; contrôler les tâches audio actives,
arrêter gracieusement l’ancien worker, vérifier santé et authentification ;
restaurer l’image précédente si le déploiement échoue.

APK com.aura.music, certificat historique inchangé, code18 ; vérifier manifeste,
configuration de production et SHA-256 avant transfert, copie distante et
retéléchargement public. Publier `/app/updates/aura-0.12.0.apk`, puis remplacer
atomiquement version.json avec notes ci-dessus et `min_supported_version=2`.
Conserver l’ancien APK et le descripteur pour les téléchargements engagés/reprise.

## Données et autres clients

Migration Room 12→13 additive automatique à l’ouverture du nouveau client :
snapshot/date de choix, anciennes décisions conservées. Aucune migration distante,
aucune réattribution ou modification de fichier audio au déploiement. Aucun nouvel
enrichissement global. Les API restent compatibles avec les anciens clients.
Tauri #6 reste indépendant, non commencé, sans modification de son checkout.

L’utilisateur installera la mise à jour OTA ; aucune installation native ni push
Git n’est compris dans cette publication.

## Résultats de publication

Publication OTA vérifiée à `2026-12-06T01:09:17+01:00` (Europe/Paris). Backend actif
`aura-api:isrc-review-0.12.0-20261206`, identifiant
`sha256:0dc89f7088fd4bbe3b256e82f4b6e600420f5528cb56811b70752c6bf5f299eb` ; ancienne image conservée
`sha256:6b8b852a1eb3dcac8a3899f7990cc646d3cc171bb074bc2b1c9cec9e0885b6ed`. Configuration, volumes, commande et autres conteneurs
inchangés ; aucune tâche audio active au basculement, aucun rollback nécessaire.
Santé HTTP 200, accès anonyme aux routes privées et au lookup HTTP 401.

Contrôle réel : recherche Bang PNL, 25 résultats dont trois durées inconnues
projetées à 0 ; lookup direct de GBDUW0000059 vers Harder, Better, Faster, Stronger
réussi sans écriture de métadonnée personnelle. Les 63 modules Python actifs ont
été comparés à main avant remplacement des cinq fichiers du correctif.

APK `/app/updates/aura-0.12.0.apk`, 93759596 octets, package com.aura.music,
code18. Certificat SHA-256 historique
`9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`.
Empreinte identique en sortie Gradle, copie locale, staging, volume OTA et
retéléchargement public :
`0dde4d04866382f38e938e38401156055397cc0f05694e599912e5af85d8c367`.

Compilation `:androidApp:assembleDebug` et `:androidApp:lintDebug` réussies au
premier lancement en 14 min 20 s ; lint : zéro erreur, 69 avertissements. Descripteur,
notes ci-dessus et seuil minimal 2 vérifiés publiquement. Les paramètres embarqués
API/Auth ont été comparés à la configuration de production sans exposition de clé.
Le script local de rédaction du rapport a rencontré un décodage Windows au lieu
d’UTF-8 ; l’encodage a été corrigé et la cohérence des notes contrôlée. Les artefacts
publiés et leurs vérifications n’ont pas été affectés.

Reçus privés, sauvegarde du descripteur et définitions Compose conservés dans
`/root/aura-isrc-review-0.12.0-20261206` ; rapports locaux ignorés dans
`reports/local/isrc-review-release/`. Conserver ce dossier : le Compose actif
référence son override. L'ancien APK reste disponible pour les transferts engagés.
Un retour d'image n'exige aucune migration SQL ; pour l'OTA, restaurer atomiquement
le descripteur sauvegardé, sans supprimer ni réinstaller les données Android.

L'écoute quotidienne et l'installation OTA restent à effectuer par l'utilisateur.
Accès au contrôle après mise à jour : Paramètres → Vérifier les ISRC → Déjà traités
→ Titres différents. Vérification progressive, cinq recherches maximum par minute,
sous la politique réseau choisie ; les résultats sont mémorisés.

## Autorisation Git après publication

Le 6 décembre 2026, l’utilisateur autorise explicitement l’intégration locale et
le push sur main après le refus initial de la revue automatique. Livraison de
référence : `ddfb4520`, précédée de `4fcdd7fc` et `fd89984c` ; main locale
`9e50551b` et distante `3fb63101` au contrôle préalable, sans divergence.
Le push reprend aussi `9e50551b`, livraison 0.11.0 déjà publiée et incluse dans
la base validée. Les vérifications du candidat et de la publication ci-dessus
restent applicables : cette synchronisation Git n’ajoute que cette trace
documentaire. Aucun nouveau build, changement de version ou déploiement requis.
Le checkout Tauri est préservé ; aucune réécriture d’historique ni suppression de
branche n’est autorisée ou nécessaire.
