# Recherche Android

## Rôle et sources
Une recherche globale présente dans un même défilement les résultats de la bibliothèque et du catalogue AURA. Aucun onglet de source ni filtre par type. Le backend reste l'unique accès Android aux fournisseurs ; les contrats d'acquisition et de métadonnées sont conservés.

## Avant et pendant la saisie
- Autocorrection du clavier désactivée pour conserver les noms d'artistes et titres saisis ; les suggestions musicales de la page restent disponibles.
- Champ compact, raccourci de suivi des téléchargements et recherches récentes en lignes simples lorsque le champ est vide.
- À partir de trois caractères : cinq suggestions locales au maximum, directement sous le champ, jamais dans une bande au-dessus du clavier. Aucun appel fournisseur pendant la frappe.
- Après une recherche complète, modifier la requête réaffiche ces suggestions et masque les résultats de l'ancienne requête.
- Toucher une suggestion ou une recherche récente remplit le champ et valide la recherche. Les récentes restent stockées localement dans Room (dix entrées).
- Gboard ou le clavier Android choisi par l'utilisateur reste responsable de la saisie ; aucun clavier AURA personnalisé n'est installé.

## Validation et chargement
- La validation IME `Search` ferme explicitement le clavier et retire le focus avant la soumission. Entrée et Entrée du pavé numérique suivent ce chemin, une seule fois au relâchement. Une confirmation de composition IME reste gérée par le clavier.
- La recherche complète interroge le local et le backend en parallèle si la politique réseau l'autorise. Shimmer pendant le chargement, sans onglets ni choix supplémentaires.
- Une erreur en ligne reste non bloquante : les résultats de bibliothèque disponibles restent consultables. Un état vide commun apparaît uniquement si les deux sources sont vides.

## Résultats unifiés
- Familles `Titres`, `Artistes` et `Albums` dans un seul défilement. La famille artiste ou album passe en tête si elle correspond au meilleur résultat identifié ; sinon les titres sont prioritaires.
- Chaque famille entrelace le rang local et le rang catalogue ; le local précède l'en ligne à rang égal. Les rangs retournés par chaque source sont conservés, sans nouveau moteur de pertinence.
- Dix titres et trois artistes/albums initialement ; un unique bouton `Voir tous les résultats` expose le reste, sans changer de source.
- Artistes et albums : lignes compactes, image, nom et sous-titre ; toucher ouvre le détail existant. Les pages artiste et album ne changent pas.
- Identifiants stables et clés distinctes par famille et source dans la liste paresseuse.

## Identité et déduplication d'affichage
- Le rendu paresseux capture un instantané immuable de l'état et du résultat calculé ensemble ; historique, saisie, effacement et réponse tardive ne peuvent pas combiner deux états de recherche différents.
- Le tri commun privilégie le titre/nom exact, puis son préfixe et sa présence dans le libellé, puis la couverture des mots de la requête dans titre/artiste/album. Une correspondance exacte du catalogue précède une correspondance partielle locale ; l'ordre de source sert seulement de départage stable. Le texte sert au classement, jamais à créer une identité.
- Déduplication des répétitions du même identifiant dans chaque source.
- Un titre du catalogue est représenté par la ligne de bibliothèque d'origine si son identifiant AURA est identique ou son ISRC valide correspond à une seule ligne locale. Un conflit d'ISRC ou une correspondance ambiguë reste séparé.
- Titres, artistes et albums ne sont jamais rapprochés sur leur nom. Pour artistes/albums, seul un identifiant identique autorise à masquer la répétition ; des homonymes d'identifiants différents restent visibles.
- Cette union est strictement visuelle : aucune fusion persistante, aucun nouveau lien de ressources ou de sources, aucune réécriture de crédits, d'ISRC ou de correction manuelle.

## Actions et enrichissement
- Les lignes de bibliothèque gardent lecture, favoris, playlist, file, édition et gestion des copies existantes. La file de lecture locale garde son contexte de bibliothèque.
- Les lignes catalogue gardent leurs propres identifiants, artistes, albums, nuage et états de téléchargement existants. Un affichage ou une suggestion ne crée aucune acquisition ; l'action explicite du nuage utilise le parcours existant.
- Les menus et conditions de disponibilité existants restent applicables. Aucune action automatique n'est ajoutée par la liste commune.
- L'enrichissement d'image reste asynchrone et soumis à la politique réseau commune ; les images persistées sont reprises au retour d'un détail. Les suggestions locales ne déclenchent pas cet enrichissement.

## Code et vérification
- `SearchScreen.kt` : champ, historique, suggestions sous le champ et branchement des actions existantes.
- `ui/search/UnifiedSearchResults.kt` : union d'affichage déterministe et déduplication prudente.
- `UnifiedSearchContent.kt` : sections paresseuses, lignes compactes et état vide commun.
- `SearchInputUiTest` et `UnifiedSearchUiTest` : clavier, sources mixtes, actions, identités, ISRC, hors ligne et retour à la saisie.
- Changement Android uniquement : aucun contrat serveur, schéma Room, version, client Bureau ou migration modifié.

## Moteur de Recherche Locale Résilient (Zero-Jank Local Search Engine)
- **Normalisation & Leetspeak musical (`SearchNormalizer`)** :
  - Décomposition Unicode NFKD & ASCII folding (suppression totale des diacritiques : `é, ø, ö -> e, o, o`).
  - Translittération leetspeak protégée (`$ -> s`, `@ -> a`, `! -> i`, `3 -> e` sur tokens mixtes).
  - Préservation stricte des tokens 100% numériques (`2024`, `1999`, `24`).
  - Traitement propre des acronymes (`R&B -> rnb`) et suppression des tokens isolés de longueur <= 1.
  - Atténuation des stopwords (`the`, `a`, `feat`, `de`, `du` pondérés à x0.25).
- **Index inversé en mémoire (`LocalSearchIndex`)** :
  - Documents normalisés précalculés (`IndexedTrack`, `IndexedArtist`, `IndexedAlbum`).
  - Index inversé de préfixes de 2 à 4 lettres (`Map<String, IntArray>`) plafonné à 300 candidats par bucket.
  - Vocabulaire unique de tokens pour recherche floue sélective.
  - Mis en cache dans un `AtomicReference<LocalSearchIndex>` reconstruit uniquement sur mutation DB.
- **Réduction de Candidats & Scoring Multi-Tokens (`LocalSearchEngine`)** :
  - Étape 1 : Intersection AND prioritaire ($S_{AND}$), avec bascule automatique sur l'union OR si $|S_{AND}| < 15$ (« jamais 0 résultat »).
  - Étape 2 : Scoring biphasique borné $[0.0, 1000.0]$ avec seuil de coupure minimal (50.0).
  - Tolérance aux coquilles Damerau-Levenshtein adaptative (len < 4 : dist 0, len 4..6 : dist 1, len >= 7 : dist 2).
  - Injection dynamique de l'affinité (+30 favoris, +20 téléchargés) sans rebuild d'index.
- **Threading & Performance** :
  - Exécution exclusive sur `Dispatchers.Default` (CPU bound, < 2ms sur 50 000 morceaux).
  - Debounce de 150 ms sur la saisie en direct dans `SearchViewModel`.
