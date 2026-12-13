# Page de mix Android

## Contrat validé
Écran de type playlist, sombre AURA, mosaïque de pochettes, titre et description de la méthode, lecture, mélange parmi les favoris, renouvellement et liste des titres. Les états prêt et préparation reprennent les visuels validés. `Voir la préparation` ouvre **WeeklyProcedureScreen existant**, avec ses radios, graines et titres ; aucune procédure repliable n'est ajoutée à cette page.

## Direction contract
Contrat de développement pour cette extension native, mode Operate : permettre à l'utilisateur AURA d'écouter son mix hebdomadaire et de choisir les titres à conserver.

**THESIS:** Un mix se consulte comme une playlist musicale ; son état réel détermine immédiatement les actions disponibles.

**OWN-WORLD:** Système AURA existant : fond `#050505`, surfaces graphite, accent `#FF6B00`, Outfit via les rôles Material, vraies pochettes et commandes Android natives. Aucun nouveau système visuel.

**STORY:** Reconnaître le mix, écouter ou sélectionner un titre, conserver/refuser via une bulle de choix des pouces ; si la préparation est active, suivre la progression et ouvrir son écran détaillé existant.

**FIRST VIEWPORT:** Barre de retour, mosaïque centrée de 176 dp, titre et méthode, commandes lecture/favoris/renouvellement, accès à la préparation puis début de liste. Les titres défilent ; le mini-lecteur du shell reste disponible. La préparation remplace la liste par un shimmer et désactive la lecture.

**FORM:** `seed: none (pinned)` — « c'est comme une playlist » ; « C'est bien sinon pour le mix et la préparation ». L'avis compact, sa bulle de deux pouces et le menu artiste/album reprennent le dernier choix utilisateur ; « m'emmener sur l'autre écran » épingle le renvoi de préparation.

**FINISH:** unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance

## Navigation et états
- Destination `mix/weekly` depuis le titre ou la pochette du mix à l'accueil ; retour système ou flèche vers l'accueil. Mini-lecteur et shell de navigation existants conservés.
- Le titre, la description, les informations secondaires et les pistes passent par un modèle de présentation indépendant de la méthode. Les adaptateurs hebdomadaire et Exploration artistes (`mix/artists`) réutilisent le contenu ; chacun possède son état, sa procédure et son contexte de lecture.
- Chargement initial : shimmer, sans annoncer une préparation inexistante.
- Préparation/pending confirmé : progression réelle, lecture et mélange désactivés, pas de liste de titres accessible avant disponibilité complète. Le renouvellement garde la page ouverte sur cet état.
- Prêt : trente identifiants distincts validés par le contrat existant ; sélection d'un titre ou lecture du mix, mélange existant à deux favoris pour une découverte. Le dépôt revalide la file à chaque action de lecture.
- Échec, absence de connexion ou réponse incohérente : pas de lecture ; retour, préparation et reprise/renouvellement selon disponibilité.

## Effets
Ouvrir la page ou les détails de préparation ne crée aucune intention d'acquisition supplémentaire. Les actions explicites existantes de renouvellement, ajout à la bibliothèque et avis restent seules responsables de leurs mutations. Les objets métier, identifiants, ISRC, crédits et ressources audio restent dans le dépôt existant ; le modèle de présentation ne les fusionne pas.

Une icône double pouce ouvre une bulle ancrée avec les deux choix. Après acceptation, le déclencheur affiche un seul pouce positif ; après refus, un seul pouce négatif. La bulle peut être rouverte pour changer l'avis. Le choix positif ajoute à la bibliothèque via l'avis existant ; le négatif exclut des recommandations sans effacer le fichier ni la bibliothèque et reste réversible. Les libellés accessibles nomment le titre.

Le menu `…` expose seulement `Voir l’artiste` et `Voir l’album`, avec les mêmes icônes Material `Person` et `Album` que les autres lignes de titres. Les identifiants sont lus dans le cache Room par l'identifiant exact du titre ; aucun rapprochement sur les noms. Une information absente est signalée sans inventer de destination. Aucune suppression ni ajout implicite.

## Portée
Exploration artistes garde le titre du mix, les informations utiles à l'écoute,
les actions et les lignes titre/artiste. Les compteurs de couverture, les raisons
par titre et la description de l'algorithme sont consultables dans la préparation,
sans répétition sur la page du mix. Les données de couverture et les raisons
restent disponibles dans le contrat serveur ; la sélection et les avis ne changent pas.

Présentation Android réutilisable ; schéma Room et version déployée conservés.
Le second mix ajoute les champs de couverture et les raisons de choix facultatifs.
Son avis positif est annulable sans retirer l'ajout de bibliothèque. Les API et
la sélection indépendantes sont définies dans `docs/architecture/artist-exploration.md` ;
la sélection du mix hebdomadaire reste inchangée.
