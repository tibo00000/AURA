# Recherche et ajustements Android

## Éléments observés sur CPH2465

Application installée0.14.0/code22, APK SHA-256
`d5ab727900352880d537af6d848e61558acba3222ee98ebaa2abb47bd6e698b3`, certificat
`9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`.
Lecture par ADB après autorisation USB, sans extraction de session ou de base locale.

Deux crashes le13 décembre à12:45 (PIDs9835/25449). Dernier : NPE
`SearchScreen.kt:311`, dans `LazyListIntervalContent`. Le résultat unifié calculé
dans une composition était nul, tandis que le contenu paresseux relisait un état
plus récent via la propriété déléguée. Le clic d'historique déclenche cette transition.

Recherche réelle « tu me regardes » avant correction : Angèle, Raoul Petite,
puis « IL EST 2H ET TU ME MANQUES » de TIF, puis la correspondance exacte de
SADAUNE GAËLLE, puis « Tulum, México ». L'alternance de source ignorait la pertinence.

Exploration artistes : description explicative, cinq lignes de couverture,
raisons sous les titres ; la liste commençait sous les commandes et le mini-lecteur.
Téléchargements :241 traitements terminés, aucun job actif observé. La barre du
code était de4dp, avec un fond peu distinct et une progression nulle affichée0%.

## Changements

Les essais par frappe injectée ont aussi montré « angele » → « unable » lors
d'une Entrée matérielle immédiate. Le champ transmet maintenant
`autoCorrectEnabled=false`, option standard [KeyboardOptions](https://developer.android.com/reference/kotlin/androidx/compose/foundation/text/KeyboardOptions).
Les essais finaux utilisent la touche Rechercher tactile observée de Gboard,
avec contrôle du texte avant/après validation ; les requêtes restent exactes.
Les suggestions musicales et le clavier système restent disponibles.

- Recherche : état immuable capturé pour la liste différée et suppression des
  assertions nullables dans le branchement des résultats ; clés stables des blocs.
- Classement d'affichage : titre/nom exact, préfixe, présence du libellé et couverture
  des mots titre/artiste/album. Calcul une fois par candidat, départage stable.
  Identité, ISRC, crédits, ressources et déduplication prudente inchangés.
- Téléchargements : bande pleine largeur de6dp, pourcentage au-dessus et transition
  de250ms ; progression absente/nulle/non finie indéterminée « Préparation… ».
  Aucun pourcentage estimé ou acquisition automatique ajouté.
- Exploration : couverture, explication de méthode et raisons retirées de la page
  de lecture, données et accès à la préparation conservés ; avis inchangés.
- ISRC : bandeau global et tests devenus sans objet supprimés ; traitement de fond,
  confirmations et accès Paramètres → Vérifier les ISRC conservés.

## Vérification

33 tests ciblés et benchmark50k réussis sous JDK21 x64. Le JDK ARM64 sélectionné
initialement ne fournissait pas Conscrypt Windows ARM64 ; aucun test n'a été ignoré
pour contourner ce problème. L'ancienne référence de test au bandeau a été retirée.
Suite complète Android :408 réussis,0 ignoré ; benchmark isolé50k : indexation
1206ms, recherche préfixe15ms et multi-mots6ms au premier passage ; validation
finale après option clavier :1070ms/10ms/6ms,408 réussis/0 ignoré. Lint :0 erreur,
68 avertissements existants ; assemblage Debug réussi. Rendus natifs contrôlés pour progression42% et Exploration sans
les explications de couverture ; tailles et style Material existants conservés.

L'utilisateur autorise explicitement la construction et l'installation d'un candidat
sur son téléphone. Version0.14.0/code22 conservée, aucun déploiement backend, SQL,
publication OTA ou push Git. L'APK de test est livré uniquement à
`C:\Users\thiba\Desktop\AURA-builds\Aura.apk` après signature et égalité SHA-256.

## Livraison et vérifications physiques

Candidat final source `df73b269014853986136d367c557d7a164fbe32c`,0.14.0/code22,
97 818 661 octets, SHA-256
`2cfb1312b335730472df2d5f04d075db5aa0ad5f4a0290d427d2e7a98dd02521`.
Certificat identique à l'application installée, signature vérifiée ; égalité SHA
sortie Gradle/copie livrée/`base.apk` installé contrôlée avant/après installation.
Reçu et preuves dans `scratch/android-search-refinement` du workspace utilisateur.

Historique : cinq retours successifs sur le premier candidat, puis à nouveau
sur le candidat final ; résultats visibles, même processus et aucun nouveau
FATAL EXCEPTION. Cas réels finaux : « tu me regardes » (trois titres exacts avant
la correspondance partielle de TIF), « angele » (artistes en tête, requête inchangée)
et « lujipeka iverson » (Iverson de Lujipeka en tête, requête inchangée).

Mix : description, compteurs de couverture et raisons absents de la page,
premier titre visible, préparation accessible. Contrôle physique à130%, puis
retour à1.0 vérifié. Les libellés existants de navigation se replient à130% ;
les commandes du mix restent lisibles. Paramètres → Vérifier les ISRC ouvre
toujours Identifier les morceaux ; aucun choix ISRC modifié.

La recherche « angele » expose trois fiches locales de même nom, avec IDs
distincts après déduplication. Elles restent visibles : le nom sert au classement,
pas à fusionner des artistes. Ce fait de données préexistant est conservé.

Les états de progression sont contrôlés par rendu Android natif Robolectric ;
aucune acquisition active n'était présente lors de l'inspection physique et aucun
job artificiel n'a été créé. Captures téléphone et rendus natifs conservés.

## Actions requises

Aucune pour les essais : candidat signé livré et installé après accord explicite.
Version0.14.0/code22 et Room14 conservées, aucune migration, configuration ou
activation backend. Publication OTA et push Git non effectués.
