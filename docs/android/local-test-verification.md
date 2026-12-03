# Vérification locale Android et benchmark de recherche

## Objectif
Vérifier obligatoirement les comportements fonctionnels et le coût de recherche,
en séparant le benchmark de l’état accumulé par les tests Android/Robolectric.
Les règles de compilation, de relance et de commit d’AGENTS.md restent applicables.

## Vérification requise
Depuis la racine du checkout, avec JAVA_HOME pointant vers un JDK compatible avec
les bibliothèques natives de test (JDK x64 pour cet environnement Windows ARM64) :

```powershell
.\gradlew.bat "-Dorg.gradle.java.home=$env:JAVA_HOME" :androidApp:testDebugUnitTest --max-workers=1
```

Cette commande exécute les tests fonctionnels puis finalise obligatoirement par
`testDebugSearchScalability`, dans un processus JVM de test distinct. La tâche
fonctionnelle exclut uniquement `LocalSearchEngineTest.testScalability50kTracks` ;
la tâche dédiée inclut exactement cette méthode du même fichier source.
Aucun autre test n’est déplacé ou désactivé. Un échec fonctionnel ou de performance
rend la vérification globale non concluante. Ne pas utiliser `-x` ou ignorer les
échecs pour valider un changement.

Le benchmark dédié s’exécute à chaque invocation, sans réutiliser un résultat
UP-TO-DATE ou FROM-CACHE. Il conserve le classpath, le JDK, les propriétés système
et le budget mémoire de la tâche fonctionnelle. Un seul fork est utilisé par tâche ;
la tâche dédiée suit les tests fonctionnels. Aucun échauffement artificiel, GC
forcé ou changement du moteur de recherche n’est introduit.

Les assertions restent dans leur fichier source inchangé : 50 000 pistes,
indexation strictement inférieure à 3 000 ms, recherches strictement inférieures
à 250 ms, résultats non vides et vérifications fonctionnelles conservées.

## Diagnostic ciblé
```powershell
.\gradlew.bat "-Dorg.gradle.java.home=$env:JAVA_HOME" :androidApp:testDebugSearchScalability --max-workers=1
```
Cette commande seule ne valide pas un changement : la suite fonctionnelle reste
obligatoire. Les rapports XML/HTML des deux tâches sont séparés sous
`androidApp/build/test-results/` et `androidApp/build/reports/tests/`.

Comparer les révisions avec le même JDK, SDK, budget mémoire et niveau de
parallélisme. Compiler avant de mesurer, employer des processus neufs, alterner
l’ordre des révisions et conserver toutes les mesures, y compris les échecs.
Une mesure chronométrique ne prouve pas à elle seule une régression du moteur.

## Limites de relance et périmètre
La séparation de processus ne modifie aucun seuil et ne remplace aucun contrôle
fonctionnel. Un échec conserve les règles de deux relances au plus après correction,
de journalisation des résultats et d’interdiction du commit en échec.
Une nouvelle intervention explicitement autorisée est une tranche distincte ;
les résultats antérieurs restent dans BUILD.md et les journaux locaux.
Aucun packaging, installation, déploiement ou changement de version n’est impliqué.
