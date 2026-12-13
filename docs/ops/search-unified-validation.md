# Recherche Android unifiée — vérification locale

## Périmètre
`FIX-SEARCH-IME-001` et `AND-SEARCH-UNIFIED-001`, le 9 décembre 2026. Choix utilisateur : aucune séparation par onglets, résultats locaux et catalogue dans une même liste, suggestions AURA sous le champ. La page artiste est conservée. La nouvelle page de mix reste une proposition indépendante.

L'union d'affichage conserve les objets et actions de chaque source. Une identité fiable peut masquer une répétition du catalogue, sans modifier bibliothèque, métadonnées, crédits, ISRC, liens cloud ou associations audio. Les noms seuls ne suffisent jamais.

## Contrôles automatisés
- Trois tests Compose de saisie : action IME, Entrée/pavé numérique au relâchement, focus conservé pendant la frappe.
- Sept tests de recherche commune : entrelacement des sources, actions/identifiants de navigation, homonymes, ISRC normalisés/conflits/ambiguïtés, absence d'onglets, hors ligne/état vide, retour aux suggestions et position sous le champ.
- Suite complète : **395 tests réussis**, aucun échec ni ignoré, puis benchmark 50 000 titres : **1557 / 22 / 11 ms** (index/préfixe/multi-mots).
- Lint sur cette vérification : **0 erreur, 68 avertissements**.
- Après retrait du dernier appel réseau pendant la frappe (`getLocalSuggestions` utilisé directement), **10 tests ciblés + benchmark + assemblage réussis** à nouveau. Dernier benchmark : **1536 / 16 / 6 ms**. Les sorties restent dans `scratch/settings/search-unified-*.log` et les rapports Gradle.
- Deux erreurs de compilation intermédiaires corrigées avant validation : annotation expérimentale de l'API de test clavier et import Compose `heightIn`. Aucun test désactivé ni seuil modifié.

## Candidat de test installé
- Chemin fixe : `C:\Users\thiba\Desktop\AURA-builds\Aura.apk`, avec `Aura.apk.sha256` voisin.
- Application `com.aura.music`, **0.12.2 / code20**, Room14 inchangée.
- Taille : **94 171 557 octets**.
- SHA-256 Gradle, copie livrée et APK relu du téléphone identiques : `e63e9c82628c0d1e7a283946ec4e6483ae2845d6a5abad7fa62cec1ef957e7e6`.
- Certificat historique vérifié avant remplacement/installation : `9bdf88e7b7b10d8e3ce5e1b9232b6e8f9554e4f85f1113accf981b1705338307`.
- Reçu : `scratch/settings/search-verification.json`. Installation USB explicitement autorisée dans ce parcours de revue.

## Téléphone réel
OnePlus CPH2465, 1080 × 2400, thème sombre, `font_scale=1.0`. Champ vide/historique, suggestions locales sous le champ, puis résultats mixtes sur `Dams` observés. Des lignes locales (disponibilité/favoris) et des lignes catalogue (nuage) sont visibles dans la même section Titres, sans onglets. La loupe tactile de Gboard ferme le clavier (`mInputShown=false`). La confirmation de composition IME est laissée au clavier ; Entrée et pavé numérique sont également couverts par Compose.

Captures brutes : `.impeccable/review/search-before.png`, `search-suggestions.png`, `search-phone.png`. Copies durables dans le dossier de visuels du chat. L'afficheur peut omettre des régions statiques : les pixels du titre sont identiques entre avant/résultats, avec alpha 255 ; les PNG ne sont pas retouchés.

Aucune action de lecture, acquisition, favoris ou suppression n'a été exécutée pendant le contrôle. Seules les recherches récentes et la fermeture de la bannière de bilan ISRC relèvent des interactions habituelles de navigation. Aucun réglage système n'a été modifié. Tablette, thème clair et police agrandie ne sont pas déclarés vérifiés pour ce lot.

## Revue indépendante
Revue Impeccable native sur les trois captures : recherche sans onglets, sources entrelacées, suggestions sous le champ, validation et système visuel jugés conformes. Un unique correctif documentaire demandé : supprimer la prescription obsolète des onglets dans `docs/android/ui/design-system.md` et actualiser son Code Mapping. Correction vérifiée ; disposition finale **ship**, limitée à la résolution de ce point documentaire. Aucun nouveau contrôle tablette ou police agrandie n'est impliqué.

## Actions requises
Aucune pour tester le candidat déjà installé. Aucun redéploiement backend, SQL distant ou changement de configuration requis. La publication OTA et le push Git ne font pas partie de cette livraison.
