# Mesures d'écoute AURA — version 1

Collecte Android indépendante du profil et de la sélection des mix. Aucun ancien
pourcentage ou indicateur de skip n'est réinterprété comme mesure fiable.

Une tentative commence au premier état réellement `isPlaying`, sur l'identifiant
de la piste cible et son occurrence de file. Pause/reprise et changement de source
audio de la même occurrence ne créent pas une nouvelle écoute. Une répétition
naturelle crée une tentative distincte. Un changement de compte clôt l'ancienne
tentative sans l'attribuer au nouveau compte. Les écoutes sans compte restent
locales et ne sont jamais réclamées lors d'une connexion ultérieure.

Le temps joué est mesuré avec une horloge monotone et l'avancement audio constaté,
hors pause, suppression et buffering. Le pourcentage (0 à 100, null si durée
inconnue) correspond à l'union des portions réellement jouées ; une recherche
dans le morceau ne couvre pas les secondes sautées et réécouter une portion ne
double pas son pourcentage. La vitesse de lecture est prise en compte.
Une écoute qualifiée nécessite `min(30 secondes, durée/2)` de temps réellement
joué, ou 30 secondes si la durée est inconnue. Une lecture complète nécessite
une écoute qualifiée, une fin naturelle et au moins 90 % de couverture. Les tentatives et les écoutes
qualifiées restent deux compteurs distincts.

Un skip correspond à une sortie manuelle du morceau (suivant, précédent vers un
autre titre, sélection de file). Retour à zéro, seek, erreur, arrêt du service,
buffering, changement de compte ou réassignation audio ne sont pas un refus de
recommandation. Le pouce bas conserve son comportement indépendant.

Room 14 ajoute un journal privé `listening_attempts`, sans modifier les pistes,
ISRC, crédits, ressources audio ou appartenance à la bibliothèque. Checkpoint
local toutes les cinq secondes et aux frontières pause/seek ; clôture et insertion
de l'outbox dans une seule transaction immédiate. Après un arrêt brutal, seule la
dernière mesure persistée est clôturée comme interrompue, sans temps inventé.
La destruction du service capture le dernier état avant libération du lecteur et
confie la persistance à l'application sous `NonCancellable`.

Les tables serveur existantes `listening_sessions`, `playback_events` et
`history_items` sont réutilisées. Les identifiants `listen-v1:` et les types
`listen_v1_*` distinguent les mesures des anciennes données. Une session contient
le temps joué (une session par tentative) ; un événement terminal contient pourcentage et motif, et un
événement qualifié unique permet de compter les écoutes. L'historique final
référence cette session. Les IDs sont stables et les retries idempotents.
Les détails de couverture, pauses et seeks restent aussi disponibles localement.
Pas de nouvelle migration PostgreSQL ni de jeton dans le journal.
Le champ legacy `liked_during_playback` n'est pas exploité par ces mesures v1 ;
les favoris et les pouces restent des signaux indépendants.
Le transport est `/me/sync/push-batch` existant, pas l'ancien contrat de projet
`/me/stats/batch`. Un fixture commun `contracts/fixtures/listening-v1.json` est
comparé à la vraie outbox Room puis consommé par les tests du service backend.

Les nouvelles opérations sont d'abord `stats_pending` dans l'outbox et deviennent
`pending` lorsque la politique réseau des statistiques l'autorise. Elles sont
alors dépilées par `rowid ASC`, avec le parent session avant ses événements. Les
autres mutations ne sont pas bloquées pendant cette attente réseau. Toutes les
opérations portent le propriétaire capturé lors de l'écoute ; elles ne sont
jamais envoyées avec le compte suivant. Les compteurs locaux portent seulement
sur ces nouvelles mesures, par compte, sans modifier la création des mix.
