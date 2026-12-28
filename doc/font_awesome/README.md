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

Default English labels live in `myExpenses/src/main/res/raw/fa_labels.tsv`. Localized files live in `myExpenses/src/main/res/raw-<qualifier>/fa_labels.tsv` (e.g. `raw-it`, `raw-de`, `raw-fr`, `raw-ar`, `raw-es`, `raw-pt-rBR`).

> **Note:** Android replaces raw resource files as a whole per locale rather than merging individual keys. Every localized `fa_labels.tsv` must retain all keys from the default file (keeping brand names and single alphanumeric characters verbatim).

### Batch translation script

`doc/font_awesome/translate_fa_labels.rb` automates translating `fa_labels.tsv` using the Gemini, OpenAI, or Anthropic API (Ruby stdlib only, no extra gems required):

- Automatically copies brand icons (`isBrand == 1` in `fa_icons.tsv`) and single letters/digits verbatim.
- Supplies each icon's Font Awesome categories from `fa_categories.tsv` to disambiguate homographs.
- Runs incrementally and persists after every batch: re-running after a Font Awesome upgrade translates only newly added keys, and interrupted runs resume cleanly.

```bash
# Preview counts and sample payload without making API calls:
ruby doc/font_awesome/translate_fa_labels.rb --dry-run it de fr ar es pt-rBR

# Translate using Gemini (default model: gemini-2.5-flash):
GEMINI_API_KEY=... ruby doc/font_awesome/translate_fa_labels.rb --provider gemini it de fr ar es pt-rBR

# Translate using OpenAI (default model: gpt-4.1-mini) or an OpenAI-compatible endpoint (--base-url):
OPENAI_API_KEY=... ruby doc/font_awesome/translate_fa_labels.rb --provider openai it de fr ar es pt-rBR

# Translate using Anthropic Claude (default model: claude-haiku-4-5):
ANTHROPIC_API_KEY=... ruby doc/font_awesome/translate_fa_labels.rb --provider anthropic --model claude-sonnet-4-5 it de fr ar es pt-rBR
```

After generating or updating localized files, run `FontAwesomeIconsTest` to verify 1:1 key parity across all `res/raw-*/fa_labels.tsv` files.
