# Settings Screen

## Présentation Android validée le 8 décembre 2026

Une liste compacte remplace les blocs : Mon compte (connexion et raccourci
« Synchroniser maintenant »), Cloud AURA (« Fichiers sur ton VPS »), Sur ce
téléphone (« Fichiers disponibles hors ligne »), Données
mobiles (« Recherche et synchronisation »), Accès YouTube, Vérifier les ISRC.
Le pied de page conserve la version, les nouveautés et la recherche de mises à jour.
Les détails YouTube et mises à jour s’ouvrent dans un sous-écran avec Retour.
L’import manuel de session YouTube reste replié derrière « Autre méthode ».
Le bac à sable, les métriques Room/MediaStore et le scan manuel disparaissent de
cette page ; les fonctions internes de scan restent disponibles au cycle normal.

Synchronisation et catalogue sont activés automatiquement. La synchronisation
distante exige toujours un compte authentifié. Les anciens interrupteurs ne sont
plus exposés. Au démarrage, les anciens réglages sont normalisés : données mobiles
autorisées seulement si **les deux** anciennes politiques valaient `any_network`,
sinon `wifi_only`. Une seule action met ensuite à jour les deux champs historiques
ensemble ; aucun changement de schéma ni de contrat serveur n’est nécessaire.
Normalisation et changements de préférence avec outbox sont atomiques dans une
transaction SQLite immédiate. Les réglages entrants sont normalisés à l’identique.

La règle commune couvre recherche/enrichissement, synchronisation des mutations,
écoutes et snapshot de reprise. « Synchroniser maintenant » ne contourne plus
la restriction réseau. `wifi_only` exige un réseau Internet Wi-Fi ou Ethernet
non facturé ; un réseau mobile annoncé non facturé ne suffit pas. `any_network`
exige un réseau connecté. Recherche et synchronisation utilisent le même contrôle.
Les acquisitions audio, le streaming et les actions de gestion des fichiers VPS
conservent leurs parcours propres ; ce réglage ne prétend pas les piloter.
Ces règles remplacent les interrupteurs et la séparation réseau antérieurs sur
Android. Les autres clients et le contrat serveur restent compatibles.
