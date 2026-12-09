# Système visuel AURA

La référence canonique est le [système Android](docs/android/ui/design-system.md),
avec les composants et rôles typographiques de Jetpack Compose / Material 3.

| Rôle existant | Token | Valeur |
|---|---|---|
| Fond | DeepBlack | `#050505` |
| Surface | DarkGraphite | `#1A1A1A` |
| Texte | TextPrimary | `#FFFFFF` |
| Texte secondaire | TextSecondary | `#C2C2C2` |
| Accent | BlazeOrange | `#FF6B00` |

Les listes de gestion privilégient les fonds unis, une hiérarchie sobre, les
contrôles natifs et les menus par élément. Les titres suivent les rôles Material,
les zones tactiles font au moins 48 dp, et les éléments doivent rester lisibles
avec la police agrandie. Les nuages utilisent les icônes en contour existantes.

L’extension Stockage conserve ce système, les ressources et la typographie
existants. Sa composition approuvée et sa revue sont documentées dans
[Stockage — présentation](docs/android/screens/cloud-sync-layout.md) et
[validation](docs/ops/storage-screens-validation.md). Aucun nouvel actif raster.
