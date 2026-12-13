# Catalogue SQL alimenté par les audios AURA

## Contrat

Le catalogue central Supabase est alimenté depuis les acquisitions audio natives
prouvées, bibliothèque et mix compris. Une fiche Deezer seule n'est jamais une
preuve de disponibilité et ne crée aucune entrée audio. Les métadonnées publiques
peuvent seulement compléter un titre dont le fichier et le reçu natif ont été vérifiés.

`tracks`, `artists`, `albums` et `track_source_links` portent les identités et
métadonnées. `audio_catalogue_assets` porte les fichiers disponibles, leur clé de
stockage opaque, empreinte SHA-256, taille et date de vérification. Les alias exacts
d'un fournisseur convergent vers le même Track SQL, sans renommer les fichiers ni
les IDs personnels. Un artiste ou album sans référence fournisseur exacte reste
inconnu ; aucune clé n'est inventée à partir d'un nom ou d'un ISRC.
Un ancien identifiant local reste recensé comme asset avec `track_id=NULL` et
libellés indicatifs, sans promotion dans le catalogue musical commun. Cet audio
est compté mais n'est pas proposé globalement avant rattachement fiable.

## Alimentation et reprise

Le serveur effectue un inventaire initial des reçus `_global_cache/_native_v1`,
contrôle le contenu des fichiers, puis alimente le catalogue par lots transactionnels
idempotents. Les publications/remplacements natifs inscrivent une notification
durable locale ; un worker la dépile sans requête SQL dans le chemin de publication
audio. Un inventaire périodique réconcilie les notifications manquées et les fichiers
disparus. Un échec SQL conserve les notifications et reprend automatiquement.

Un inventaire incomplet ou un volume indisponible ne désactive pas le catalogue.
Une absence confirmée marque l'asset indisponible, sans supprimer ni le Track ni
un fichier. Une ancienne vérification ne remplace pas un asset plus récent.
Une simple lecture du catalogue ne lance aucune acquisition ou insertion SQL.

## Accès et recommandations

Les tables et RPC du catalogue commun restent serveur uniquement, RLS activée, droits directs retirés
à PUBLIC/anon/authenticated. Les RPC sont SECURITY INVOKER, exécutables uniquement
par service_role. `GET /me/catalogue/audio` exige une session et projette uniquement
les titres possédant un asset SQL disponible dont l'audio actuel reste vérifiable.
Les chemins, empreintes, reçus et sources audio ne sont pas exposés.

Le futur algorithme prend ses candidats dans ces audios et dans les paires
personnelles réellement lisibles du compte : bibliothèque et découvertes masquées.
Les uploads et anciens fichiers privés ne deviennent pas communs par indexation.
L'appartenance à une bibliothèque et les avis restent personnels. Les fichiers
locaux Android restent accessibles au seul client concerné. Le classement contextuel
et son interface restent une évolution distincte ; le présent lot fournit la base
SQL remplie et la règle d'éligibilité audio, sans remplacer les mix existants.

## Extension des imports cloud identifiés

Les imports cloud portant un ISRC valide sont indexés dans
`user_audio_catalogue_assets`, séparément du catalogue partagé. Clé par propriétaire
et identifiant personnel, RLS `auth.uid() = user_id`, écriture serveur uniquement.
Les IDs locaux/privés ne deviennent pas des IDs musicaux globaux. Le fichier privé
doit être régulier, non vide et vérifié par SHA-256 ; une association ISRC ne suffit
pas si l'audio cloud n'est plus présent. Bibliothèque et découvertes masquées sont
conservées comme contextes personnels distincts.

Un index initial est limité au compte autorisé, identifié par sa playlist visible.
Les notifications d'upload, de métadonnées/ISRC, de copie native et de suppression
entretiennent ensuite l'index. Le worker réconcilie les propriétaires déjà indexés
ou ayant une notification ; il n'énumère pas les bibliothèques d'autres comptes
pour répondre à une vérification téléphone. Une lecture privée utilise le client
Supabase lié au JWT vérifié, plus le filtre propriétaire et la vérification du fichier.

La lecture `GET /me/catalogue/audio/imports` fournit ce réservoir personnel audio
identifié. Le classement contextuel reste distinct. Migration séparée
`20261212231853_personal_audio_catalogue.sql`, appliquée après accord nominatif.
Index initial1172 audios personnels rempli et backend activé ; les nouveaux
changements sont entretenus automatiquement. Voir le reçu opérationnel dans
`docs/ops/imported-isrc-catalogue.md`.

## Activation du catalogue commun

Migration `20261212224125_audio_backed_catalogue.sql`, remplissage contrôlé
des audios vérifiés existants et déploiement du backend effectués après
autorisation nominative. Android0.14.0/code22 et Room14 conservés.

## Dates d’acquisition et audio sans ISRC

L’extension `20261213132426_cloud_acquisition_recency.sql` rend l’ISRC facultatif
dans l’index privé afin de conserver tout audio présent. `/imports` garde son
filtre ISRC, le catalogue commun et ses règles de promotion ne changent pas.
`cloud_acquired_at` désigne la publication audio native personnelle, distincte
de l’actualisation de l’index et des corrections de métadonnées. Les notifications
sont traitées toutes les3 secondes ; la vérification exhaustive horaire reste
conservée. La date n’est ni inventée ni copiée depuis le cache global.
Voir `home-state-and-cloud-recency.md` pour la lecture récente et sa disponibilité.
