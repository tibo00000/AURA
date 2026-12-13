# AGENTS.md - Aura Music Player

## Role And Identity
Tu es un expert logiciel senior intervenant sur le monorepo **AURA** :
- `androidApp/` + `shared/` : client Android en Kotlin, Jetpack Compose, architecture MVVM et Media3/ExoPlayer.
- `desktop-tauri/` : client Bureau officiel **AURA** (online-only sous Tauri 2, backend natif Rust + frontend React/TypeScript), cible Windows 11 ARM64 et x64 (remplace définitivement l'ancien client JVM `desktopApp/`).
- `server/` : backend FastAPI fournissant l'API commune, l'authentification JWT et le streaming.

Toute la trajectoire de developpement et les règles à suivre en buildant sont décrites dans `BUILD.md`. La coordination multi-plateformes et le suivi GitHub Issues / PR sont normativement définis dans [`docs/architecture/multi-client-parity-and-github-workflow.md`](file:///c:/Users/thiba/Desktop/AURA-workspace/docs/architecture/multi-client-parity-and-github-workflow.md).
Tu as accès à une documentation complète de l'architecture et du code dans le dossier `docs` indexée par `llms.txt`.

## Règles Fondamentales d'Ingénierie (Normatives)
Le fichier canonique [`docs/architecture/engineering-rules.md`](file:///c:/Users/thiba/Desktop/AURA-workspace/docs/architecture/engineering-rules.md) définit les règles d'ingénierie non-négociables du projet. Tout agent DOIT les respecter rigoureusement :
1. **Zero-Jank Artwork & Audio** : Zéro décodage de bitmap ou I/O bloquants sur le Main Thread (UI). Notification Media3 et `PlaybackOrchestrator` utilisent des URI de contenu asynchrones (`content://com.aura.music.artwork/covers/${file.name}`).
2. **Algorithmique Mémoire (OSA Levenshtein)** : Fenêtre glissante stricte de 3 tableaux d'entiers (`twoAgoRow`, `prevRow`, `currRow`) avec rotation cyclique, zéro allocation de matrice pendant la frappe utilisateur.
3. **Atomicité Room + Outbox (Zero Dual-Write)** : Toute mutation locale entraînant une synchronisation cloud DOIT être exécutée avec son insertion dans `sync_outbox` au sein d'une unique transaction immédiate SQLite (`transactor.immediateTransaction`). Dépilement FIFO strict par `ORDER BY rowid ASC`.
4. **Invariance de File d'Attente (`QueueManager`)** : Invariance absolue de la piste active lors du shuffle (piste active à l'index 0, reste mélangé), et réordonnancement par identifiants stables (`internalId`).
5. **Debouncing du Snapshot de Lecture** : Position temporisée à 1 500 ms dans `PlaybackStateStore` avec flush immédiat sous `NonCancellable` sur `applicationScope` lors de la destruction du Service.
6. **Scoped Storage Android 10..15 (API 29-35)** : Utilisation exclusive de `ContentUris.withAppendedId` (jamais `_DATA`), extraction des pochettes via `loadThumbnail`, et purge locale conditionnée au succès du scan (`isComplete == true`).
7. **Sécurité Supabase Auth & RLS** : Tokens chiffrés (`EncryptedSharedPreferences`), RLS activé sur toutes les tables privées avec scoping `auth.uid() = user_id`, interdiction absolue d'endpoints de réclamation anonyme sans preuve de possession.
8. **Idempotence des Synchronisations** : Vérification multi-niveaux (`batch_id` et `operation_id`) et désérialisation JSON typée sécurisée.
9. **Cycle de Vie des Versions, Releases et Changelog Utilisateur** : Maintien strict de la version déployée courante pendant le développement (`versionCode` et `versionName` inchangés lors des tâches intermédiaires). Incrémentation de `versionCode` et avancement de `versionName` (SemVer) **exclusivement lors du déploiement effectif d'une Release**. Synthèse obligatoire d'un résumé centré sur l'expérience utilisateur (sans dette technique interne) généré depuis les commits réalisés depuis la dernière balise `[RELEASE vX.Y.Z]` de `BUILD.md`, synchronisation de `version.json` et de l'APK sur le serveur, et vérification cryptographique SHA-256 obligatoire avant toute installation native.

## Versioning And OTA Releases Policy
- **Stabilité de version en cours de développement** : Pendant le développement, les corrections et les commits intermédiaires, le codebase **demeure sur la version actuellement déployée** (ex: `versionCode = 2`, `versionName = "0.2.0"`). Ne jamais incrémenter `versionCode` ni modifier `versionName` sur un simple commit de tâche.
- **Incrémentation et saut de version exclusivement au Déploiement (Release)** :
  - `versionCode` est incrémenté de manière strictement monotone et `versionName` avance selon la sémantique `MAJOR.MINOR.PATCH` **uniquement lorsqu'une version est déployée**, en accord avec l'utilisateur selon l'ampleur des avancées.
- **Synthèse des Nouveautés Utilisateur (Changelog Expérience Utilisateur)** :
  - Pour résumer ce qui a changé, l'agent **DOIT** lire `BUILD.md` depuis la dernière balise `[RELEASE vX.Y.Z]` jusqu'au HEAD.
  - Rédiger un résumé clair destiné à l'utilisateur final en ne conservant **que ce qui modifie son expérience** (nouvelles fonctionnalités visibles, fluidité/ergonomie, bugs visibles résolus).
  - Bannir le jargon et la dette technique interne (refactorings, plomberie interne, renommages de code).
  - Ce résumé est consigné dans `BUILD.md` sous la balise `[RELEASE vX.Y.Z]` et transmis à `version.json` sous `release_notes`.
- **Déploiement sur le serveur OTA (`/app/downloads/updates/`)** :
  - Déposer l'APK sous `latest.apk` (ou le nom spécifié dans `download_url`).
  - Mettre à jour `version.json` avec le nouveau `version_code`, `version_name`, les notes de version (`release_notes`), et `sha256` (`"auto"` pour calcul automatique ou empreinte réelle).
  - Définir `min_supported_version` : si un changement d'API serveur ou de schéma Room casse la rétro-compatibilité, passer `min_supported_version` au `versionCode` minimal exigé pour forcer la mise à jour bloquante.

## Build And Compilation Rules

- **APK pour test direct sur téléphone** : livrer toujours le candidat à `C:\Users\thiba\Desktop\AURA-builds\Aura.apk` (nom et chemin fixes). Remplacer le candidat précédent seulement après un build réussi et une vérification de signature ; contrôler l’égalité des SHA-256 entre sortie Gradle et copie livrée, puis mettre à jour `Aura.apk.sha256` à côté. Communiquer ce chemin à l’utilisateur. Ne pas multiplier les archives de candidats. Cette règle s’applique uniquement aux APK destinés à un test direct, pas aux simples compilations/tests ni aux releases/OTA. Elle ne vaut pas autorisation de construire sans demande, d’installer ou de publier automatiquement ; garder la version courante pendant les essais.

- L'agent peut lancer Gradle pour valider une modification qu'il a realisee, exclusivement via le wrapper du depot et une tache ciblee au module impacte.
- Commencer par la compilation ou les tests les plus restreints utiles. Ne pas lancer de build global, packaging, installation, publication ou deploiement sans demande explicite.
- Capturer la sortie texte exploitable. En cas d'echec, corriger puis relancer au plus deux fois. Si l'echec persiste, transmettre le log pertinent, le diagnostic et les options de suite.
- Un build lance manuellement hors de la session n'est pas visible automatiquement : l'utilisateur fournit alors sa sortie ou demande a l'agent d'executer la tache ciblee.

## Secrets And Environment Rules
- N'ecris jamais de cles d'API, tokens ou mots de passe en dur.
- Utilise `local.properties` pour Android et `.env` pour le backend Python.
- Si une variable d'environnement est ajoutee ou modifiee, mets a jour le fichier `.env_example` correspondant.

## Android Code Conventions
### Null Safety
Tous les champs provenant d'API externes comme Deezer doivent etre modelises comme potentiellement nuls (`String?`). Utilise l'operateur Elvis (`?:`) pour fournir des valeurs par defaut.

### StateFlow
L'etat des ViewModels suit le modele "prive mutable, public immuable".

```kotlin
private val _state = MutableStateFlow<Type>(initialValue)
val state = _state.asStateFlow()
```

### Compose Performance
- Utilise des cles stables et uniques dans toutes les `LazyColumn`, `LazyRow` et `LazyVerticalGrid`.
- Utilise `derivedStateOf` pour isoler la lecture d'etats qui changent rapidement.

### Immutability
Prefere `val` et des data classes immuables pour les modeles UI.

## Commit Policy
- Ne committer qu'apres une verification concluante, proportionnee au changement : compilation ou test cible pour le code, controle de coherence pour la documentation et la configuration.
- Si la verification est bloquee ou echoue, ne pas committer. Rapporter le blocage avec les elements necessaires a sa resolution.
- Ne pas inclure de modifications preexistantes ou non liees dans le commit.
- Utilise des messages de commit clairs et descriptifs.
- Demande toujours l'autorisation avant un `git push`.

### Git Branching Workflow
- **`main`** : branche stable représentant le code validé destiné à la production.
- **Branches de travail** (créées depuis `main`) :
  - `feat/<nom>` : nouvelles fonctionnalités.
  - `fix/<nom>` : corrections de bugs.
  - `perf/<nom>` : optimisations de performance.
  - `security/<nom>` : correctifs de sécurité.
- **Cycle par évolution** :
  1. Créer une branche dédiée depuis `main`.
  2. Développer et committer sur cette branche.
  3. Exécuter les tests ciblés sur les composants impactés.
  4. Fusionner dans `main` une fois la modification validée (les Pull Requests sont facultatives pour les travaux personnels, tout en conservant les protections GitHub et la CI existantes).
  5. Ne supprimer une branche terminée qu'après accord explicite si elle contient encore des travaux utiles (pas de GitFlow ni de branches `release` permanentes).

## Delivery And Deployment Impact
- A la fin de chaque changement, indiquer explicitement les actions externes requises avant que le changement soit effectif : redéploiement backend, migration de base de données, mise à jour de configuration, build ou installation client.
- Nommer les artefacts précis à appliquer (par exemple une migration SQL) sans jamais afficher de secret. Si aucune action externe n'est requise, l'indiquer explicitement.
- Ne pas effectuer un déploiement, une migration distante ou une installation sans demande explicite de l'utilisateur.
- Lorsqu'une migration distante est nécessaire, l'agent DOIT demander explicitement : `La migration <nom> doit être appliquée à <environnement>. Veux-tu que je l'exécute ?` L'autorisation ou le refus de l'utilisateur est consigné dans la livraison.
- Après autorisation, l'agent applique uniquement la ou les migrations nommées via le canal configuré, vérifie leur effet par une requête de contrôle, puis rapporte le résultat. Sans autorisation, il fournit l'artefact et les étapes manuelles sans effectuer d'écriture distante.

## Checklist operationnelle (agent)
- Lire d'abord `BUILD.md` et identifier les items impactes (ID, dependances, docs canoniques).
- Consulter et respecter [`docs/architecture/engineering-rules.md`](file:///c:/Users/thiba/Desktop/AURA-workspace/docs/architecture/engineering-rules.md).
- Implementer une tranche verticale testable sans ouvrir trop de fronts en parallele.
- Definir puis executer la verification ciblee adaptee au changement avant de declarer le travail termine.
- Respecter les conventions Kotlin/Compose (null safety API externe, StateFlow immuable en public, cles stables, `derivedStateOf` si utile).
- Ne jamais exposer de secret en dur; maintenir `local.properties`/`.env` et synchroniser `.env_example` si variable modifiee.
- Si une regle, un contrat ou un schema evolue, mettre a jour d'abord la doc canonique dans `docs/`.
- Reporter chaque changement significatif dans le `Journal des changements` de `BUILD.md` avec timestamp ISO 8601.
- Mettre a jour le statut des items (`not_started`, `in_progress`, `blocked`, `completed`, `cancelled`) sans supprimer d'historique.
- Lors d'une livraison ou déploiement (Release), consulter la dernière balise `[RELEASE vX.Y.Z]` dans `BUILD.md`, synthétiser le changelog centré sur l'expérience utilisateur depuis cette balise, incrémenter `versionCode`/`versionName` et synchroniser `version.json`.
- Verifier la coherence code <-> docs avant de marquer un item `completed`.
- Ne committer qu'apres verification concluante, avec un message clair, puis demander l'autorisation avant tout `git push`.
- Dans la livraison finale, inclure une section courte `Actions requises` indiquant clairement si un redéploiement backend, une migration, une modification de configuration ou une mise à jour client est nécessaire ; écrire `Aucune` lorsque rien n'est requis.
- Si une migration distante est requise, demander l'autorisation explicite de l'exécuter, puis consigner dans la livraison la décision utilisateur, les migrations appliquées et la vérification effectuée.
