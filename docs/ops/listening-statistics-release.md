# Collecte d'écoute réelle — 0.12.2

## Périmètre

Base main `f48fbfbc`, après 0.12.1/code19. La mise à jour Android commence la
collecte demandée pour disposer de données avant une future évolution des mix.
Le profil AURA et la sélection backend ont été comparés à la base : inchangés.
Les mesures ne servent pas encore au classement ni à l'exclusion de candidats.

Collecte au niveau du lecteur natif du service, y compris arrière-plan,
notification et Android Auto. Temps monotone effectivement joué, couverture
unique (0–100 %, null si durée inconnue), tentatives, écoutes qualifiées,
fins naturelles, lectures complètes, skips et motifs sont distingués. Pauses et
seeks restent disponibles localement. Un skip ne vaut jamais refus explicite.
La durée en pause/buffering et les portions sautées ne sont pas ajoutées.

Room 13→14 additive ; checkpoints locaux de cinq secondes, sans écritures
périodiques pendant une pause inchangée. Fermeture et outbox atomiques, IDs stables,
récupération des interruptions sans temps inventé. Aucune réécriture des anciennes
valeurs fixes, ni modification de piste, crédit, ISRC, audio ou visibilité.
Les écoutes déconnectées sans compte restent locales ; aucune réclamation à la
connexion. L'époque de compte et les IDs d'occurrence empêchent les transferts.

Les tables serveur et la route authentifiée de sync existantes sont réutilisées.
Les mesures attendent en `stats_pending` la politique réseau des statistiques,
puis rejoignent l'outbox FIFO. Aucun changement de configuration, redéploiement
backend ou SQL distant. Le client JVM conserve la migration additive, sans nouveau
collecteur JVM ; le client Tauri est hors périmètre et ses travaux sont préservés.

## Vérification

- Calculs : pause, buffering, seek vers la fin, relecture d'une portion, vitesse,
  durée inconnue et démarrage à mi-titre.
- Journal : vraie migration physique depuis Room 13, conservation ISRC/favori /
  visibilité, rollback transactionnel injecté, recovery, idempotence, isolation
  de propriétaire, anonymes locaux et ordre parent → événements → historique.
- Lecteur : transitions manuelles, répétitions, reconstruction de source, erreur,
  fermeture, changement de compte, provenance de découverte et cible A distincte
  de la ressource audio B.
- Contrat commun `contracts/fixtures/listening-v1.json` : comparé à l'outbox Room,
  puis consommé par le vrai service et la route HTTP authentifiée du backend.
  56 tests backend ciblés réussis sans réseau externe ; parent étranger refusé,
  retries ignorés sans double comptage. Pas de nouvelle validation SQL RLS : les
  politiques existantes et les tables privées ne sont pas modifiées.

Les premières validations ont signalé un type compilé obsolète du journal puis
une dépendance de mocking absente dans les nouveaux tests ; l'ensemble stabilisé
et le lecteur synthétique autonome ont ensuite passé les tests ciblés. Aucun
relâchement des vérifications ni ajout de bibliothèque n'a été nécessaire.

Les données fiables commencent à cette mise à jour. L'historique ancien conserve
sa valeur d'historique, sans être présenté comme une mesure de complétion réelle.
Pour les règles de qualification et les limites conservatrices de couverture,
voir [le contrat](../architecture/listening-statistics.md).

## Publication vérifiée

OTA Android 0.12.2/code20 publiée et contrôlée le 2026-12-08T18:51:19+01:00.
APK `/app/updates/aura-0.12.2.apk`, 93956204 octets, package
`com.aura.music`. Signature vérifiée, certificat SHA-256 historique :
`9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`.
SHA-256 identique en sortie Gradle, staging VPS et téléchargement public :
`84891aee2f311925ded23f08b4e68bf3667d0d770ea144816b14b841ecaba5ba`. Configuration API/Auth identique à la base publiée,
notes de version identiques au manifeste, seuil minimal 2 conservé.

Vérifications finales : 347 tests Android, benchmark 50k dédié (index 1704 ms,
préfixe 18 ms, multi-tokens 7 ms), 49 tests Shared et 32 tests JVM réussis ;
56 tests backend ciblés réussis. Build ciblé, assemblage et lint réussis
(0 erreur, 69 avertissements). Le dernier test du lecteur vérifie l'attente de
la clôture déjà en file lors de la destruction du service. Les deux tests de
migration historiques ont reçu la migration 14 dans leurs builders de test.

Le conteneur backend est resté sain, sans redémarrage ni changement d'image :
`sha256:be52a4b015b0647777517f3ef1644d1ad77f16be05fd107946d7a73c45fc7944`.
Santé publique 200 ; mix et procédure privés refusés en accès anonyme (401).
Le staging privé `/root/aura-listening-stats-0.12.2-20261208` contient le reçu
et le manifeste OTA précédent. L'ancien APK 0.12.1 reste disponible. Toute
reprise doit conserver la base Room 14 ; ne pas effacer les données ni installer
un ancien client sans prise en charge de ce schéma.

Actions requises : installer 0.12.2 via la mise à jour AURA. Aucun SQL distant,
redéploiement backend ou changement de configuration. L'installation native
n'a pas été exécutée ; l'écoute quotidienne sur téléphone reste à valider par
l'utilisateur. Les données de cette collecte ne sont pas encore utilisées pour
modifier les mix. Aucun audio réel téléchargé pour ces tests, aucun push Git.
