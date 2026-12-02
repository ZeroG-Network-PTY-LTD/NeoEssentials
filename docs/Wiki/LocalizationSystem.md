# NeoEssentials: Localization System

> **Version:** 1.0.4+build.16 · **Last verified:** 2026-11-29
> Added / overhauled in build.62 · Language config setting added in build.187 (build numbers below build.16 predate the NeoForge 26.1 port's build-counter reset)

---

## Overview

NeoEssentials ships a fully featured, server-side localization system. Every in-game message is driven by translation keys stored in language JSON files. Server admins can:

- **Set the active language** with one command, `/language set <code>`, or one line in `config.json`. No file renaming needed.
- **Override individual messages** without editing any bundled file.
- **Add or swap entire languages** by dropping a `.json` file in the custom language directory.
- **Validate coverage** of any language file against the English base.
- **Regenerate** a language file from the JAR while preserving user edits.

All tooling is exposed through the `/language` in-game command (OP level 4).

---

## Choosing the Active Language

**In-game (recommended):** `/language set <code>` (or the bare shortcut `/language <code>`) validates the code against the currently deployed language files, writes it to `config.json`, and reloads translations immediately. No restart or separate reload step is needed.

```
/language set fr_fr
```

**Manually:** Set the server language in `config.json` under the `localization` section:

```json
"localization": {
  "language": "fr_fr"
}
```

Reload in-game after a manual edit: `/neoessentials reload`

**Available built-in language codes:**

| Code | Language |
|------|----------|
| `en_us` | English (US), default |
| `fr_fr` | French |
| `de_de` | German |
| `es_es` | Spanish |
| `pt_br` | Portuguese (Brazil) |
| `zh_cn` | Chinese (Simplified) |
| `nl_nl` | Dutch |
| `pl_pl` | Polish |
| `ru_ru` | Russian |

> **Fallback:** Any key not present in the configured language file automatically falls back to `en_us`. You will never see a raw translation key in-game.

---

## Config Keys

Both keys live under `config.json` → `localization`.

| Key | Type | Default | Description |
|---|---|---|---|
| `localization.language` | string | `en_us` | Language code to load. Must match a file in the custom language directory (see [File Locations](#file-locations)). Changed by `/language set` or by hand. |
| `localization.preserveCustomTranslations` | boolean | `false` | When `true`, the deployed language file is never touched at startup: new keys from a newer mod version are not merged in automatically, and the automatic repair of corrupted `§` formatting entries is skipped. Use this if you maintain a heavily edited file and do not want the mod to change it. To pick up new keys later, run `/language regenerate <code>` yourself. |

---

## File Locations

| File | Purpose |
|------|---------|
| `neoessentials/languages/custom/<language>.json` | Active language file. Auto-deployed from the JAR when first selected, and auto-merged on updates (e.g. `fr_fr.json` when `"language": "fr_fr"`). |
| `neoessentials/languages/custom/en_us.json` | Fallback English file (always present) |
| `neoessentials/languages/custom/<code>.json` | Any additional custom or community language files |
| `neoessentials/languages/templates/<code>_template.json` | Auto-generated templates for translators (created by `/language template`) |
| `neoessentials/languages/overrides.json` | **Legacy** admin message overrides file. Only read for a one-time migration into the DataStore (see [Admin Overrides](#admin-overrides)). |

---

## How the System Works

### Startup / Boot

1. The configured code is read from `localization.language` in `config.json` (default: `en_us`).
2. The language file is looked for at `neoessentials/languages/custom/<code>.json`.
3. If not found (first run), it is deployed from the JAR's bundled `<code>.json`.
4. If the deployed file's `_langVersion` is **older** than the current JAR version, **new keys are merged in** without overwriting existing values. This merge is skipped when `localization.preserveCustomTranslations` is `true`.
5. If a non-English file has fewer than half the keys of `en_us`, the English merge is forced even if its version number looks current. Missing keys are then filled from `en_us`.
6. Admin overrides are loaded from the active DataStore (`language_overrides` collection). They currently only take effect for the web dashboard's translation API (`/api/i18n/translate`); they are NOT consulted by in-game chat/command messages (`MessageUtil`).

Translations are also reloaded by `/language reload`, `/language set`, `/language regenerate`, and `/neoessentials reload`.

### Key Resolution Order (highest → lowest priority)

The in-game message path (`MessageUtil`) resolves keys from the language files only:

```
1. Configured language file  (e.g. fr_fr.json when "language": "fr_fr")
2. en_us fallback  (for keys not covered by the configured language)
3. Human-readable fallback  (generated from the key name)
```

Admin overrides (DataStore, set with `/language override`) are a separate lookup. They currently only take effect for the web dashboard's translation API (`/api/i18n/translate`) and are not part of the in-game order above.

### Human-Readable Fallback

If a key is not found in any file, instead of showing the raw key string (`commands.neoessentials.home.not_found`), the system strips common prefixes and converts dots/underscores to spaces:

```
commands.neoessentials.home.not_found → "Home not found"
neoessentials.moderation.player_only_command → "Moderation player only command"
```

This ensures players always see readable English even if a key is missing.

---

## Version Tracking

Each language file contains a `_langVersion` metadata key:

```json
{
  "_langVersion": "23",
  ...
}
```

On startup, if the deployed file's version is lower than the code's `CURRENT_LANG_VERSION`, new keys are merged automatically and the file version is bumped to the current value.

The shipped `en_us.json` currently carries `_langVersion` `"23"`. The code constant `MessageUtil.CURRENT_LANG_VERSION` is `25` at the time of writing. The two are expected to match, see [Developer Notes](#developer-notes).

---

## `/language` Command Reference

All subcommands require OP level 4.

### Information & Management

| Command | Description |
|---------|-------------|
| `/language list` | List all custom language files loaded |
| `/language reload` | Reload all language files and overrides from disk |
| `/language stats` | Show statistics (loaded languages, missing keys tracked, active overrides) |
| `/language info` | Show the in-game command summary |
| `/language set <code>` | Set the active server language and reload translations immediately |
| `/language <code>` | Shortcut for `/language set <code>` |

### Templates & Missing Keys

| Command | Description |
|---------|-------------|
| `/language template <code>` | Generate a translator-ready template for language `<code>` |
| `/language exportmissing` | Export all runtime-tracked missing keys to a JSON template file |
| `/language clearmissing` | Reset the missing-keys tracker |

### Validation & Regeneration

| Command | Description |
|---------|-------------|
| `/language validate <code>` | Compare `<code>.json` against `en_us.json`; shows coverage %, missing keys, and extra keys |
| `/language regenerate <code>` | Re-deploy `<code>.json` from JAR, merging user translations, auto-backup to `.bak` |

**`/language validate` example output:**
```
═══ Language Validation: fr_fr ═══
Total base keys: 1058
Translated keys: 987
Coverage: 93%
Missing keys: 71
Extra keys (not in base): 3
First 10 missing key(s):
  - commands.neoessentials.teleport.request.sent
  - commands.neoessentials.teleport.request.received
  ...
Run /language regenerate fr_fr to update the file from JAR.
```

Coverage is colored red below 50%, yellow from 50% to 89%, and green at 90% and above.

### Admin Overrides

Override any message key permanently. Overrides are persisted through the active **DataStore** (see [Storage Backend](Storage)) in the `language_overrides` collection. With the default `json` backend that's `neoessentials/store/language_overrides.json`; with `mysql` it's a table in the configured database. Overrides survive reloads.

> **Storage note:** `neoessentials/languages/overrides.json` (the old flat file) is only read for a **one-time legacy migration**. If the DataStore has no override document yet and `storage.autoMigrate` is enabled, any overrides found in that file are imported once, and the DataStore becomes authoritative from then on.

| Command | Description |
|---------|-------------|
| `/language override set <key> <value>` | Set a message override. The key is a single word (no spaces); the value can contain spaces. |
| `/language override get <key>` | Show the current override for a key |
| `/language override remove <key>` | Remove a single override |
| `/language override list` | List all active overrides |
| `/language override clear` | Remove all overrides |
| `/language override reload` | Reload overrides from disk |

**Example: customize the server's welcome message:**
```
/language override set neoessentials.server.welcome §aWelcome to MyServer! Type /help to get started.
```

> **Caveat:** This override currently only changes the value returned by the web dashboard's translation API for `neoessentials.server.welcome`. It does not change the welcome text players see in-game, because in-game messages do not read the override store yet.

---

## Creating a Custom Language

1. Generate a template:
   ```
   /language template zh_tw
   ```
   This creates `neoessentials/languages/templates/zh_tw_template.json`.

2. Translate all values in the template (replace `[TRANSLATE] English text` with your translation). Keep `{0}`, `{1}` placeholders exactly as-is. They are substituted at runtime with player names, counts, etc.

3. Add metadata at the top of your file:
   ```json
   {
     "_nativeName": "繁體中文",
     "_englishName": "Traditional Chinese",
     "_languageCode": "zh_tw",
     "_author": "YourName",
     "_version": "1.0",
     ...
   }
   ```

4. Save the file as `neoessentials/languages/custom/zh_tw.json`.

5. Set it active with `/language set zh_tw`, or in `config.json`:
   ```json
   "localization": {
     "language": "zh_tw"
   }
   ```

6. Run `/neoessentials reload` (or `/language reload`).

7. Verify coverage with `/language validate zh_tw`.

---

## Bundled Language Files

The following languages are bundled in the JAR and can be activated with `/language set` or `config.json`:

| Code | Language |
|------|----------|
| `en_us` | English (base) |
| `fr_fr` | French |
| `de_de` | German |
| `es_es` | Spanish |
| `pt_br` | Portuguese (Brazil) |
| `zh_cn` | Chinese (Simplified) |
| `nl_nl` | Dutch |
| `pl_pl` | Polish |
| `ru_ru` | Russian |

---

## Developer Notes

### Adding a New Translation Key

1. Add the key + English value to `src/main/resources/data/lang/en_us.json`.
2. Use the key via `MessageUtil.localize("your.new.key", arg0, arg1...)` in Java.
3. Increment `_langVersion` in `en_us.json` and `CURRENT_LANG_VERSION` in `MessageUtil.java`. Keep the two values equal.
4. On the next server start, the new key is automatically merged into all deployed language files (unless `preserveCustomTranslations` is `true`).

> **Known mismatch (as of 2026-11-29):** `MessageUtil.CURRENT_LANG_VERSION` is `25`, but the shipped `en_us.json` has `_langVersion` `"23"`. Bring the two values into line when the next key is added.

### Key Naming Convention

```
commands.neoessentials.<category>.<action>    (command feedback messages)
neoessentials.<category>.<action>             (system / non-command messages)
```

Examples:
- `commands.neoessentials.teleport.home.not_found`
- `commands.neoessentials.moderation.ban.success`
- `neoessentials.moderation.ban_message`
- `neoessentials.error.no_server`

### `MessageUtil` API

```java
// Simple lookup with args. If the key is missing, the humanized key is returned.
String msg = MessageUtil.localize("commands.neoessentials.home.not_found", homeName);

// With an explicit English fallback (use when you're certain of the English text).
// This is a separate method, not an overload of localize(), on purpose.
String msg = MessageUtil.localizeOrDefault("commands.neoessentials.home.not_found", "Home ''{0}'' not found.", homeName);

// As a Component (for sendSuccess / sendFailure)
Component comp = MessageUtil.component("commands.neoessentials.home.not_found", homeName);

// Convenience coloured components. These prepend the branded tag from general.messagePrefix.
Component success = MessageUtil.success("commands.neoessentials.home.set", name);
Component error   = MessageUtil.error("commands.neoessentials.home.not_found", name);
Component warning = MessageUtil.warning("commands.neoessentials.home.limit_reached", max);
Component info    = MessageUtil.info("commands.neoessentials.home.list_header", count);

// Check whether a key exists in the loaded translations
boolean has = MessageUtil.hasTranslation("commands.neoessentials.home.not_found");

// Re-read language files and overrides (what /language reload calls)
MessageUtil.reloadTranslations();
```

> The old `localize(String key, String fallback, Object... args)` overload was removed. Java resolved ordinary calls like `localize(key, someName)` to it, silently shifting every argument. Use `localizeOrDefault` for an explicit fallback.

---

## Troubleshooting

| Problem | Fix |
|---------|-----|
| Language not changing after config edit | Run `/neoessentials reload`. The language is re-read on every reload. |
| Message shows raw key (e.g. `commands.neoessentials.xyz`) | The key is missing from `en_us.json`. Add it and bump `_langVersion`. |
| Message shows human-readable fallback instead of proper text | Same as above, the key is missing. The humanizer is a safety net, not the final output. |
| Bundled language file not updating | Run `/language regenerate <code>`. |
| Override not showing in-game | Overrides currently only affect the web dashboard's translation API (`/api/i18n/translate`), not in-game chat/command messages. No reload command (`/language override reload`, `/language reload`, `/neoessentials reload`) will make an override appear in chat or commands until `MessageUtil` is wired to consult the override store. Overrides live in the DataStore, so use `/language override set/get/remove` rather than hand-editing `overrides.json` (which is legacy-import-only). |
| Language file corrupted | Delete it and run `/language regenerate <code>` to redeploy from JAR. |
| Language falls back to English for some messages | That key isn't translated in the language file yet. Run `/language validate <code>` to see missing keys. |
| New keys from an update are not appearing | Check whether `localization.preserveCustomTranslations` is `true`. If so, run `/language regenerate <code>` yourself. |

---

*Last updated: 2026-11-29*
