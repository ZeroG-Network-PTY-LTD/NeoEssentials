# Storage Backend

> **Version:** 1.0.7 · **Config:** `config.json` → `storage` section

---

## Overview

Almost everything NeoEssentials persists (moderation records, economy settings, homes/warps/spawn, kits, chat state, holograms, shops, permissions and the dashboard's own accounts) goes through a single pluggable **DataStore** abstraction instead of each manager writing its own bespoke JSON file. One config setting picks the backend for the whole mod:

```json
"storage": {
  "type": "json",
  "autoMigrate": true,
  "sqlite": { "file": "data.db" },
  "mysql": { "host": "localhost", "port": 3306, "database": "neoessentials", "username": "neoessentials", "password": "", "useSSL": false, "poolSize": 10 }
}
```

| Key | Default | Description |
|---|---|---|
| `type` | `"json"` | Backend to use: `json`, `yaml`, `sqlite`, or `mysql` |
| `autoMigrate` | `true` | On first boot with an empty collection, import that manager's existing legacy JSON data automatically and losslessly |
| `sqlite.file` | `"data.db"` | SQLite database filename (under `neoessentials/store/`) |
| `mysql.*` | — | Connection details for a shared MySQL database — point every server in a network at the same database to share bans, economy, permissions, etc. in real time |

If `type` is `mysql` but the connection fails at boot, the mod automatically falls back to the JSON backend instead of failing to start — fix `storage.mysql.*` and restart to pick MySQL back up.

Point every server in a network at the same `storage.mysql` database to share bans, economy, permissions, etc. in real time.

If `type` is `mysql` but the connection fails at boot, the mod automatically falls back to the JSON backend instead of failing to start. Fix `storage.mysql.*` and restart to pick MySQL back up. The server log shows an error when this happens. The economy and the auction house do not fall back: they stay off until MySQL is reachable, so they never run on different data than other servers share. See [Economy System](EconomySystem#data-storage).

### Where Data Lives

| Backend | Location |
|---|---|
| `json` (default) | One file per collection: `neoessentials/store/<collection>.json` |
| `yaml` | One file per collection: `neoessentials/store/<collection>.yml` |
| `mysql` | Every collection is a table in the configured MySQL database |

---

## How Migration Works

Each manager keeps its old bespoke JSON file(s) around and, on first boot after updating, checks whether its DataStore collection is still empty. If it is (and `autoMigrate` is enabled), it imports the legacy file(s) once — losslessly, preserving IDs, history, and audit trails where applicable — and from then on reads/writes exclusively through DataStore. **Legacy files are never deleted automatically**; they're simply no longer written to, so you can always cross-check or roll back manually if needed.

Switching `storage.type` later (e.g. from `json` to `mysql` for a multi-server setup) re-triggers this same import path for any collection that's empty in the new backend — so you can migrate from JSON straight to MySQL in one step, not just from legacy files to JSON first.

The bank is the exception. Its ledger and auction lots are not moved when you switch (see the Economy System page, "Data storage"). If you switch to `mysql` while the file ledger in `neoessentials/bank/ledger` has transactions and the MySQL bank is still empty, the economy stays off and says why, so nobody is put back to the starting balance. Set `storage.type` before the first start with the new version.

## Dev-Environment Caveat: `sqlite`/`mysql`/`yaml` Backends Need the Built Jar

The `sqlite`, `mysql`, and `yaml` backends depend on bundled libraries (`sqlite-jdbc`, `mysql-connector-j` + HikariCP, and SnakeYAML respectively) that are shaded into the mod via JarJar. NeoForge's Gradle `runServer` dev task loads each mod through a per-mod module classloader that only sees dependencies from the **packaged** mod jar (`build/generated/jarJar/...`), not the plain Gradle classpath — so running `./gradlew runServer` with `storage.type` set to anything other than `json` will fail to load the driver class (`ClassNotFoundException`) and log an error, even though the dependency is correctly bundled for a real install.

This only affects local development via `runServer` — installing the built mod jar on an actual server resolves the bundled dependency normally, same as it always has for `sqlite-jdbc` (used directly by the Auction House before this release). If a manager's one-time legacy-file migration hits this in a dev session, it logs the error and continues normally on whichever backend is actually active — nothing crashes, and the migration will succeed once run from a real packaged jar.

---

## Collections by System

| System | Collections | Wiki page |
|---|---|---|
| Moderation | `player_bans`, `ip_bans`, `mutes`, `ip_mutes`, `kicks`, `warns`, `notes`, `reports`, `jails`, `jail_locations`, `freezes`, `vanishes` | [Moderation System](ModerationSystem) |
| Economy | `bank_pay_toggles`, `bank_pay_confirm`, `bank_item_prices`, `bank_last_active`, `bank_names`, `bank_imports` | [Economy System](EconomySystem) |
| Kits | `kits`, `kit_cooldowns`, `kit_usages` | [Kit Management](KitManagement) |
| Teleportation | `warps`, `player_warps`, `spawn`, `playerdata_homes`, `playerdata_back_locations` | [Teleportation System](TeleportationSystem) |
| Chat | `afk_data`, `ignore_lists`, `chat_formats` | [Chat System](ChatSystem) |
| Holograms | `holograms` | [Hologram System](HologramSystem) |
| Shops | `shop_signs`, `shop_npcs`, `shop_imports` | [Economy System](EconomySystem) |
| Crates | `crate_imports` | [Crates](neoecrates) |
| Permissions | `permission_groups`, `permission_users`, `permission_meta`, `permission_aliases` | [Permission System](PermissionSystem) |
| Localization | `language_overrides` | [Localization System](LocalizationSystem) / [Custom Languages](CUSTOM_LANGUAGES) |
| Utility | `motd_profiles`, `motd_meta`, `resource_packs` | [Utility Systems](UtilitySystems) |
| Web Dashboard | `dashboard_users`, `dashboard_registrations` | [Web Dashboard](WebDashboard) |

`playerdata_homes` and `playerdata_back_locations` are one record per player (id = UUID) rather than the old one-file-per-player-per-type layout under `neoessentials/playerdata/<type>/<uuid>.json` — both old and new per-player layouts migrate automatically the same way as every other collection.

---

## Notes on Specific Systems

- **Permissions** (`permission_groups`/`permission_users`) preserve group inheritance, priorities, temp permissions, contextual permissions, and per-node conditions exactly as before. This is the one system where `save()` replaces the *entire* current state rather than writing one record at a time, since deleting a group or resetting a user has to actually remove its record from the backend, not just stop referencing it.
- **Economy, auction house and crates** keep their main data outside these collections. Balances are a ledger of transactions (`neoessentials/bank/ledger/`, or the `ne_bank_*` tables with MySQL). Auction lots are in `neoessentials/auction/lots/journal.jsonl`, or the `ne_auction_lots` table with MySQL. Crate keys, rewards and crate blocks are in the local journal `neoessentials/crates/journal/`, also with MySQL. See [Economy System](EconomySystem#data-storage).
- **Old economy collections** (`economy_balances`, `pay_toggles`, `transaction_history`, `item_worth`, `chest_shops`, `npc_shops`, `auction_listings`, `auction_expired`, `crate_keys`, `crate_blocks`, `crate_block_holograms`, `crate_history`) are only read once, at the first start of the new economy, and never written again. They stay as the backup. See [First start: import of the old data](EconomySystem#first-start-import-of-the-old-data).
- The old `auctionhouse.db` file (from before DataStore) is not read or migrated.
- **Vanish**: the "who can see vanished players" viewer-priority toggle is intentionally session-only (not persisted). Only the vanished state itself survives a restart.
- **Mail** (`/mail`) is the one system not yet migrated onto DataStore. It still persists directly to its own file, `config/neoessentials/mail_data.json`, regardless of `storage.type`.

---

*Back to [Wiki Home](Home)*
