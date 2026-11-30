# Storage Backend

> **Version:** 1.0.8 · **Config:** `config.json` → `storage` section (`main.json` in split-config mode)

---

## Overview

Almost everything NeoEssentials persists (moderation records, economy balances, homes/warps/spawn, kits, chat state, holograms, shops, permissions, the dashboard's own accounts, and the Auction House) goes through a single pluggable **DataStore** abstraction instead of each manager writing its own bespoke JSON file. One config setting picks the backend for the whole mod:

```json
"storage": {
  "type": "json",
  "autoMigrate": true,
  "mysql": { "host": "localhost", "port": 3306, "database": "neoessentials", "username": "neoessentials", "password": "", "useSSL": false, "poolSize": 10 }
}
```

### Config Reference

| Key | Type | Default | Description |
|---|---|---|---|
| `storage.type` | string | `"json"` | Backend to use: `json`, `yaml`, or `mysql`. Any other value falls back to `json`. Restart required after changing it. |
| `storage.autoMigrate` | boolean | `true` | On first boot with an empty collection, import that manager's existing legacy JSON data automatically and losslessly. Set `false` only if you want a fresh, empty store. |
| `storage.mysql.host` | string | `"localhost"` | MySQL server hostname or IP. |
| `storage.mysql.port` | integer | `3306` | MySQL server port. |
| `storage.mysql.database` | string | `"neoessentials"` | Database name. Every collection is a table in this database. |
| `storage.mysql.username` | string | `"neoessentials"` | MySQL username. |
| `storage.mysql.password` | string | `""` | MySQL password. |
| `storage.mysql.useSSL` | boolean | `false` | Use SSL for the MySQL connection. |
| `storage.mysql.poolSize` | integer | `10` | Maximum concurrent connections in the connection pool. |

Point every server in a network at the same `storage.mysql` database to share bans, economy, permissions, etc. in real time.

If `type` is `mysql` but the connection fails at boot, the mod automatically falls back to the JSON backend instead of failing to start. Fix `storage.mysql.*` and restart to pick MySQL back up. The server log shows an error when this happens.

### Where Data Lives

| Backend | Location |
|---|---|
| `json` (default) | One file per collection: `neoessentials/store/<collection>.json` |
| `yaml` | One file per collection: `neoessentials/store/<collection>.yml` |
| `mysql` | Every collection is a table in the configured MySQL database |

---

## How Migration Works

Each manager keeps its old bespoke JSON file(s) around and, on first boot after updating, checks whether its DataStore collection is still empty. If it is (and `autoMigrate` is enabled), it imports the legacy file(s) once, losslessly, preserving IDs, history, and audit trails where applicable. From then on it reads and writes exclusively through DataStore. **Legacy files are never deleted automatically**. They are simply no longer written to, so you can always cross-check or roll back manually if needed.

No external driver setup is needed for any backend. The `json` and `yaml` backends need nothing extra, and the MySQL JDBC driver, the MySQL connection pool (HikariCP), and the YAML parser (SnakeYAML) are all bundled inside the mod jar. There is nothing to download or configure for them.

Switching `storage.type` later (for example from `json` to `mysql` for a multi-server setup) re-triggers this same import path for any collection that's empty in the new backend. You can migrate from JSON straight to MySQL in one step, not just from legacy files to JSON first.

---

---

## Collections by System

| System | Collections | Wiki page |
|---|---|---|
| Moderation | `player_bans`, `ip_bans`, `mutes`, `ip_mutes`, `kicks`, `warns`, `notes`, `reports`, `jails`, `jail_locations`, `freezes`, `vanishes` | [Moderation System](ModerationSystem) |
| Economy | `economy_balances`, `pay_toggles`, `transaction_history`, `item_worth` | [Economy System](EconomySystem) |
| Kits | `kits`, `kit_cooldowns`, `kit_usages` | [Kit Management](KitManagement) |
| Teleportation | `warps`, `player_warps`, `spawn`, `playerdata_homes` | [Teleportation System](TeleportationSystem) |
| Chat | `afk_data`, `ignore_lists`, `chat_formats` | [Chat System](ChatSystem) |
| Holograms | `holograms` | [Hologram System](HologramSystem) |
| Shops | `chest_shops`, `npc_shops` | [Utility Systems](UtilitySystems) |
| Auction House | `auction_listings`, `auction_expired` | [Utility Systems](UtilitySystems) |
| Permissions | `permission_groups`, `permission_users`, `permission_meta`, `permission_aliases` | [Permission System](PermissionSystem) |
| Localization | `language_overrides` | [Localization System](LocalizationSystem) / [Custom Languages](CUSTOM_LANGUAGES) |
| Utility | `motd_profiles`, `motd_meta`, `resource_packs` | [Utility Systems](UtilitySystems) |
| Web Dashboard | `dashboard_users`, `dashboard_registrations` | [Web Dashboard](WebDashboard) |

`playerdata_homes` stores one record per player (id = UUID) rather than the old one-file-per-player layout under `neoessentials/playerdata/homes/<uuid>.json`. The old layout migrates automatically the same way as every other collection. Other per-player data types follow the same `playerdata_<type>` naming scheme.

---

## Notes on Specific Systems

- **Permissions** (`permission_groups`/`permission_users`) preserve group inheritance, priorities, temp permissions, contextual permissions, and per-node conditions exactly as before. This is the one system where `save()` replaces the *entire* current state rather than writing one record at a time, since deleting a group or resetting a user has to actually remove its record from the backend, not just stop referencing it.
- **Auction House** (`auction_listings`/`auction_expired`) no longer opens its own dedicated database file (`auctionhouse.db`). It now uses the same backend as everything else. A listing keeps the same numeric ID when it moves from active to expired, matching the previous behavior. The one-time import of a legacy `auctionhouse.db` file has been removed along with SQLite support. A pre-DataStore `auctionhouse.db` file is no longer read or migrated.
- **Vanish**: the "who can see vanished players" viewer-priority toggle is intentionally session-only (not persisted). Only the vanished state itself survives a restart.
- **Mail** (`/mail`) is the one system not yet migrated onto DataStore. It still persists directly to its own file, `config/neoessentials/mail_data.json`, regardless of `storage.type`.

---

*Back to [Wiki Home](Home)*
