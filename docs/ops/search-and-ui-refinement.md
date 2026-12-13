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

Les essais physiques ont aussi montré une correction clavier « angele » →
« unable » à la validation. Le champ désactive maintenant l'autocorrection du
clavier pour préserver les noms musicaux ; les suggestions de la bibliothèque restent.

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
1206ms, recherche préfixe15ms et multi-mots6ms, seuils inchangés. Lint :0 erreur,
68 avertissements existants ; assemblage Debug réussi. Rendus natifs contrôlés pour progression42% et Exploration sans
les explications de couverture ; tailles et style Material existants conservés.

L'utilisateur autorise explicitement la construction et l'installation d'un candidat
sur son téléphone. Version0.14.0/code22 conservée, aucun déploiement backend, SQL,
publication OTA ou push Git. L'APK de test est livré uniquement à
`C:\Users\thiba\Desktop\AURA-builds\Aura.apk` après signature et égalité SHA-256.

Les vérifications physiques suivent l'installation du candidat signé. Les états de
progression sont également exercés par rendu Android natif Robolectric, puisque
l'inspection initiale ne montrait aucun transfert actif.
