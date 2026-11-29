# NeoEssentials FAQ

Common questions and troubleshooting across NeoEssentials and its web dashboards. Each section
links to the full page for that system. Commands are listed in the [Commands Reference](CommandsReference).

---

## General

**What is NeoEssentials?**
A NeoForge server essentials mod (Java 21, Minecraft 1.21.1 to 1.21.10, NeoForge 21.1.179+). It covers
economy, moderation, chat, teleportation, kits, permissions, holograms, shops, an auction house,
tablist customization, leaderboards, and a built-in web dashboard. It is the kind of feature set
EssentialsX covers on Bukkit/Spigot, but for NeoForge.

**Is there a Fabric or Forge (non-Neo) version?**
Not from this project. There are three development branches, one per supported Minecraft minor line:
`1.21.x` (the primary branch, Minecraft 1.21.1 to 1.21.10), `26.1.x` (Minecraft 26.1 to 26.1.2), and
`26.2.x` (Minecraft 26.2). A single jar can't work across those API boundaries, so features are ported
between branches by hand and can drift out of sync.

**Where do I report bugs or ask questions?**
On the Discord server linked on the [Wiki Home](Home).

---

## Installation & Config Files

**How do I install it?**
Drop the jar into `mods/`, start the server once to generate `config/neoessentials/`, then
configure and restart.

**What config files exist?**
By default everything lives in one `config.json`. Split config mode (`/neoe config split`) breaks it
into smaller files, for example `main.json`, `dashboard.json`, `commands.json`, `chat.json`,
`teleportation.json`, `moderation.json`, `items.json`, `afk.json`, `tablist.json`, `scoreboard.json`,
`leaderboard.json`, and `security.json`. See [Split Config System](SplitConfigs) for the full map.

**How do config files get updated when I update the mod?**
Every config file has a `_configVersion` number. On boot, if the file on disk is older than the
version the jar expects, the mod merges in any new keys and keeps your existing values. You don't need
to delete and regenerate config files after an update.

**Do I need to restart after changing a config?**
Usually yes. `/neoe reload` refreshes config values, translations, and many in-memory managers
(kits, homes, warps, permissions, and so on). It does **not** add or remove already-registered
commands, and it does not re-run one-time startup setup for some subsystems such as resource packs or
Discord integration. Module and command toggles only take effect after a full server restart.

---

## Modules & Commands (Enable/Disable)

**How do I turn off a whole feature, like the shop system or auction house?**
The `config.json` → `modules` section has one boolean per major subsystem:
`economyEnabled`, `permissionsEnabled`, `kitsEnabled`, `teleportationEnabled`, `moderationEnabled`,
`chatEnabled`, `webDashboardEnabled`, `hologramsEnabled`, `shopEnabled`, `auctionHouseEnabled`,
`vaultEnabled`, `tablistEnabled`, `scoreboardEnabled`, `resourcePacksEnabled`, `playerTagsEnabled`,
`discordIntegrationEnabled`, `votifierEnabled`, and `cratesEnabled`. Set any of them to `false` to
disable that subsystem (restart required).

**How do I disable just one command?**
The `commands` section has one boolean per command, for example `"tempban": true`. Set it to `false`
to remove that command while the rest of its module stays on. In split mode this lives in `commands.json`.

**Why did my web dashboard stay off after I re-enabled it?**
The dashboard's on/off state is controlled by two keys: `webDashboard.enabled` and
`modules.webDashboardEnabled`. Either one being `false` turns it off. Restart the server after changing either.

---

## Storage

**Where does the mod store its data (bans, balances, homes, and so on)?**
Through a pluggable storage system, selected by `storage.type` in `config.json` (or `main.json` in split mode):

- `"json"` (default): one file per data collection
- `"yaml"`: the same layout, easier to edit by hand
- `"sqlite"`: a single embedded database file
- `"mysql"`: a shared database, so several servers in a network can see the same bans, mutes, and balances

It covers moderation, economy, kits, homes, warps, spawn, jail/freeze/vanish state, chat state,
holograms, shops, permissions, dashboard accounts, and the Auction House. See [Storage Backend](Storage).

**I switched `storage.type` and my data looks empty.**
Restart the server first. With `storage.autoMigrate` (default `true`), old data is imported into the new
backend on first boot. Old files are never deleted, only no longer written to. Check the log for
"migrated N record(s)" lines to confirm the import ran.

**I get `ClassNotFoundException: org.sqlite.JDBC` when running `gradlew runServer`.**
This only happens in the Gradle development environment, because NeoForge's dev-mode classloader
isolates each mod's bundled dependencies. The packaged jar on a real server works. SQLite and MySQL
need no extra library mod, since `sqlite-jdbc` and MySQL Connector/J are bundled inside the jar.

---

## Moderation

**What punishment types does the mod support?**
Bans (player and IP), mutes (player and IP), kicks, warnings, staff notes, and player reports. Each has
a history and an audit trail, showing who reversed a ban or mute and when. See [Moderation System](ModerationSystem).

**Can players report others or leave notes when no staff are online?**
Yes. `/report <player> <reason>` is open to everyone by default, and the report waits in the queue for staff.
Staff review it later with `/reports` and `/reviewreport`. `/note`, `/notes`, and `/removenote` are staff-only
notes on a player's record and are not shown to the player.

**Can the public look up bans without logging in to the dashboard?**
Yes. `/api/public/moderation/lookup/{name}` and `/api/public/moderation/recent` are unauthenticated REST
routes that return a player's ban, mute, kick, and warn history plus a recent-activity feed. They never
expose IP bans, IP mutes, staff notes, or reports. Turn them off with
`webDashboard.securitySettings.publicModerationLookupEnabled: false`.

---

## Web Dashboard (The Mod's Built-In Dashboard)

**What is it?**
A built-in HTTP server that the mod runs itself. It needs no external software. The defaults are
HTTP port `8080` and WebSocket port `8081`. It is separate from the standalone NeoEssentials-Dashboard
Laravel app described below.

**Why does `http://server:8080/` show nothing or only the API?**
`webDashboard.mode` defaults to `"external"`. In that mode only the REST API under `/api/*` is served.
To serve the bundled dashboard UI, set `webDashboard.mode` to `"internal"` (or `"both"`, which does the same
thing and is intended for when an external app also uses the same API). See [Dashboard Connectivity](DashboardConnectivity).

**How do I turn it on, or start it without restarting?**
Both `webDashboard.enabled` and `modules.webDashboardEnabled` must be `true`. `webDashboard.autoStart`
(default `false`) controls whether it starts on boot. If it's off, run `/dashboard start` (needs
`neoessentials.admin.dashboard`). The other subcommands are `stop`, `restart`, `status`, `url`, `pair`,
`unpair`, and `tunnel`.

**How do I get a dashboard account?**
- In-game: `/dashboardregister start`, then `/dashboardregister complete <username>`. The temporary
  password is generated on the server and shown only to you. It is never typed as a command argument.
  If Simple Discord Link is installed, `/dashboardregister discord` is also available.
- The `admin` account is created on first boot with a random temporary password printed once to the
  server log. You must change it on first login.
- An existing admin can create an account from the dashboard's Users page.
- Discord OAuth, if configured, creates an account on first login.
- Once you have an account, link a Minecraft account from its Settings page, then run
  `/linkaccount <code>` in-game.

**What can the dashboard do?**
Overview (stats, TPS, memory), Players (per-player controls for game mode, permissions, economy,
moderation history, freeze/vanish/jail, items, effects, sudo, and more), Economy, Warps, Kits,
Holograms, Discord, dashboard account management, Backups, Commands/console, Logs, Permissions,
a public player-lookup page, and an account Settings page for password change, Minecraft account linking,
and Discord status.

**Does it have account-security options?**
Yes. `/apikey create` shows the token as a click-to-copy chat component. The paired external dashboard's
token is encrypted at rest in `config.json`. `webDashboard.roleSync` is off by default. When turned on, it
grants or revokes a linked player's dashboard `ADMIN` role based on their in-game permission or group.

**Is the REST API documented?**
Yes, on the [Web Dashboard](WebDashboard) page. All routes except the public moderation lookups require a
Bearer token (`Authorization: Bearer <sessionId>`). Routes that change data also need moderator or admin role.

**`/dashboardregister` says "Unknown command".**
That was a registration bug in older builds. Update to a current build and restart the server.

---

## The Separate NeoEssentials-Dashboard (Laravel) App

**What is the difference from the built-in dashboard?**
`NeoEssentials-Dashboard` is a separate project with its own repository. It is a Laravel, Inertia and React app
that runs on its own (for example with `php artisan serve`, default `127.0.0.1:8000`). It talks to the
mod's built-in dashboard API from outside, using a shared service-account login rather than per-visitor
Minecraft-linked sessions. It is an alternative frontend on the same API, not a replacement for the mod's own server.

**Does it have its own accounts?**
Yes. The app has its own login for who can use its pages. Its "Mod dashboard accounts" section manages the
mod's accounts as an admin feature. These are two separate user systems.

**Is there a public player-lookup page?**
Yes, at `/lookup`. It needs no login from either the app or the mod's API. It has a search box and a
recent-activity feed.

---

## Permissions

**Which permission systems are supported?**
NeoEssentials' own internal permission manager is the default. LuckPerms or FTB Ranks are used instead if
either is installed (auto-detected). `/permissions` (alias `/pex`) manages groups and nodes when using the
internal system. See [Permission System](PermissionSystem).

**`/help <command>` shows a permission node, but granting it didn't let my moderator use the command.**
`/help` shows the real permission node for every command in current builds. If you still see a mismatch,
check your build version first. Then check the node in [Commands Reference](CommandsReference) and in
[Permission System](PermissionSystem).

**A moderator has the right node, but `/tp` still fails.**
Current builds only need the permission node for `/tp`. Vanilla operator status is not required.

---

## Economy

**What backs the in-game economy?**
Player balances, a pay toggle (opt out of receiving `/pay`), and per-item sell prices ("worth"). All are
stored through the same storage system described above. A Vault API bridge is available for other mods
that expect a Vault economy provider. Turn it off with `modules.vaultEnabled`. See [Economy System](EconomySystem).

---

## Known Limitations

- Module and command toggles only take effect after a full server restart. `/neoe reload` does not add or remove commands.
- The `sqlite` and `mysql` storage errors described above only appear in the Gradle dev environment.
- Some command subcommand permissions are documented as "not re-verified" on the Commands Reference page.
  Check them with `/help` in-game if a player reports an unexpected denial.

---

*Back to [Wiki Home](Home)*
