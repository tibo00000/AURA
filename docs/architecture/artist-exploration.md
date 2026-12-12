# Mix Exploration artistes

## Contrat

Second mix indépendant de la Découverte de la semaine : état, renouvellement,
procédure et avis propres, sous `/me/artist-exploration`. Le mix existant conserve
sa sélection et son registre. Les deux utilisent la même instance DownloadService
et sa limite globale de deux acquisitions. Trente paires audio/métadonnées
personnelles valides sont nécessaires avant publication ; les copies de découverte
restent masquées de la bibliothèque jusqu'à un ajout explicite.

## Catalogue et sélection

Le catalogue public Deezer est conservé sur le volume existant, séparé des
profils privés : artistes, publications, pistes, ISRC, popularité, dates et crédits
structurés avec leur rôle source. Aucun jeton ni URL audio temporaire n'est stocké.
Les listes paginées sont vérifiées ; une collecte incomplète ne devient jamais
une discographie exhaustive. Cache mutualisé, fraîcheur sept jours, reprise et
rafraîchissement de trois artistes au plus par semaine/compte. Les autres graines
peuvent exploiter les catalogues déjà disponibles. Un renouvellement manuel ne
réinitialise pas ce budget. L'ordonnanceur existant est réutilisé avec un registre
distinct ; premier profil connecté obligatoire, dernier profil connu app fermée.

Les métadonnées reçues par DeezerClient lors des consultations existantes sont
aussi conservées, hors thread de l'event loop ; un résumé ne rafraîchit pas la
date d'un ancien détail. Le cache conserve les champs publics utiles (y compris
UPC, genres, BPM/gain et rôles bruts), sans modifier les tags/corrections personnels.
Le volume contient `_catalogue_v1` (public) et `_artist_exploration` (privé).
Le budget de collecte d'un passage reste150 requêtes Deezer, réparties sans emprunt entre
phases : résolution20, discographies75 (25 pour chacun des trois artistes),
détails10 (deux par graine), radios10 (deux par graine), similaires15 (trois par
graine), collaborateurs20 (deux par collaborateur, dix au plus). Les hits du cache
ne consomment pas de requête. Chaque artiste progresse indépendamment et le
curseur de discographie est durable. Une collecte interrompue recharge sa couverture
partielle, reste en préparation et reprend automatiquement au prochain passage.
Les limites500 sorties/25000 pistes restent explicites : un catalogue borné n'est
jamais annoncé exhaustif et ne provoque pas de boucle infinie.

Les réserves restent bornées à75 par couche, réparties entre artistes et albums.
Les détails/admissions sont bornés à45 par passage et225 par génération ; les
références déjà examinées ne reviennent pas après reprise ou redémarrage. Tant
qu'une collecte peut progresser, les couches remplies à leur cible ne prennent pas
les places manquantes d'une autre couche. La redistribution n'intervient qu'après
épuisement de cette collecte. Deux acquisitions simultanées restent le plafond.
Les anciens échecs de cette semaine identifiés par une interruption de budget sont
repris une seule fois après activation de la correction, sans supprimer les copies
prêtes, les avis ni l'historique ; les mix prêts ne sont pas renouvelés.

MusicBrainz complète les crédits par lookup ISRC (`artist-rels`) puis, pour les
producteurs, les liens d'artiste (`url-rels`). Trois requêtes au plus par passage,
espacées d'au moins 1,1 seconde avec User-Agent identifié ; cache hebdomadaire
y compris résultats absents, reprise des enrichissements partiels. Les relations
artiste reçues sont conservées avec source, rôle et référence MusicBrainz. Seul
un lien HTTPS Deezer explicite et unique permet de proposer le producteur ; aucun
rapprochement par nom. Une panne de ce complément n'interdit pas la discographie.
Référence : https://musicbrainz.org/doc/MusicBrainz_API.

Cinq graines fiables sont classées par affinité, couverture et rotation entre
semaines. Couche A : pistes créditant ces artistes ; couche B : collaborateurs
observés ; couche C : similaires/radios. Une radio n'établit jamais à elle seule
l'appartenance à A. Cibles alternées 18/8/4 et 18/7/5, plafond quatre titres par
artiste principal et deux par publication. Les quotas sont souples en cas de
pénurie, les plafonds/exclusions restent stricts ; les décisions sont expliquées.
Les doublons utilisent la politique musicale/ISRC existante, sans changer les IDs.

## Avis et connaissance

Bibliothèque, favoris et refus sont exclus. Les refus du mix historique sont
respectés en lecture seule. Les nouvelles propositions favorisent les titres
jamais proposés ; historique et anciennes propositions ne sont pas un bannissement.
Les avis Exploration restent dans son registre : +1 promeut la copie personnelle,
-1 refuse la cible et son ISRC connu, 0 retire l'avis sans retirer la bibliothèque.
Le classement recalcule les bonus/pénalités d'album et de période depuis les avis
courants, sans accumulation ni pénalité sur tout l'artiste. Une date manquante
ne produit pas de période inventée. Les mesures d'écoute v1 restent conservées
indépendamment ; aucune ancienne complétion n'est réinterprétée.

## API et clients

GET statut, POST profil, POST `/refresh`, GET `/procedure`, GET/POST `/feedback`
et POST `/library` exigent le JWT et dérivent le compte de son sujet vérifié.
Les profils sont compatibles avec WeeklyProfile et ajoutent des poids facultatifs.
Les réponses réutilisent WeeklyMixData avec champs supplémentaires facultatifs
de couverture/couches/raison. GET ne lance pas de collecte ni d'acquisition.
Android expose deux cartes et deux routes, réutilise la page de mix et transporte
un contexte de lecture distinct. Aucun changement de version ou de schéma Room.
Parité Tauri différée explicitement pour cet essai Android ; JVM en maintenance.

## Exploitation et vérification

Une instance Uvicorn, un seul DownloadService ; aucun nouvel ordonnanceur distant,
SQL ou migration. Déploiement backend et mise à jour Android requis séparément.
Tests : pagination et reprise, complétude, persistance des crédits, isolation des
registres, quotas/plafonds après échecs, rotation, avis réversibles, reprise SQL,
publication à trente et conservation du comportement du mix historique.
