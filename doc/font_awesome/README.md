# Font Awesome Assets

**Current bundled version:** Font Awesome Free **7.3.1** (Desktop archive)

- **License:** SIL OFL 1.1 (fonts), CC BY 4.0 (icons)
- **Bundled font files** (`myExpenses/src/main/res/font/`):
  - `fa_solid_900.otf` (from `otfs/Font Awesome 7 Free-Solid-900.otf`)
  - `fa_brands_400.otf` (from `otfs/Font Awesome 7 Brands-Regular-400.otf`)
- **Generated data files** (`myExpenses/src/main/res/raw/`):
  - `fa_icons.tsv` — icon key, 4-digit hex unicode, brand flag (`0` = solid, `1` = brands)
  - `fa_categories.tsv` — category ID and comma-separated icon keys
  - `fa_labels.tsv` — display labels for categories (`category:<id>`) and icons

## Updating Font Awesome

1. Download and unpack the latest **Font Awesome Free for Desktop** archive from <https://fontawesome.com/download>.
2. Run the generator script from the repository root:
   ```bash
   ruby doc/font_awesome/generate_fa_assets.rb /path/to/fontawesome-free-X.Y.Z-desktop
   ```
3. If the script prints a warning about removed/renamed canonical icon keys, add fallback mappings to `LEGACY_ICON_ALIASES` in `myExpenses/src/main/java/org/totschnig/myexpenses/viewmodel/data/IconInfo.kt` so existing user databases, backups, and cloud sync data continue to resolve.
4. Update the bundled version noted in:
   - This file (`doc/font_awesome/README.md`)
   - `myExpenses/src/main/res/xml/project_dependencies.xml`
   - `README.md`
5. Run the icon unit tests (`FontAwesomeIconsTest`) and visually verify icon rendering in Compose and legacy Views (`FontDrawable`).

## Localizing Icon & Category Labels

Default English labels live in `myExpenses/src/main/res/raw/fa_labels.tsv`. To add a translation for a language (e.g. Italian), place a complete translated file at `myExpenses/src/main/res/raw-it/fa_labels.tsv`.

> **Note:** Android replaces raw resource files as a whole per locale rather than merging individual keys. Localized `fa_labels.tsv` files should therefore retain every key from the default file (keeping brand names and single alphanumeric characters verbatim).
