# AURA

Lecteur musical personnel avec bibliothèque, favoris, playlists et recommandations.
Android associe fichiers locaux et cloud privé sur VPS ; les clients Bureau
partagent le backend FastAPI et leurs contrats documentés dans `docs/`.

Le client Android utilise Kotlin, Jetpack Compose, Room et Media3. Les références
produit sont indexées dans [llms.txt](llms.txt). Les règles de réalisation et de
livraison se trouvent dans [BUILD.md](BUILD.md) et [AGENTS.md](AGENTS.md).

Pour le stockage Android, les deux tâches sont gérer les fichiers du VPS et gérer
les copies du téléphone. Le nettoyage local conserve les fichiers cloud, les
fiches de bibliothèque, métadonnées, favoris et playlists ; les téléchargements
automatiques restent protégés. Contrat :
[Stockage Android](docs/android/screens/cloud-sync.md).
