# NeoEssentials — Changelog

Starting from **v1.0.6** — earlier history (v1.0.5.x and before) is not carried over.

**Minecraft 1.21.1 – 1.21.11 · NeoForge 21.1.179+**

---

## [1.0.9] — 2026-12-01

### Changed
- **2026-12-20** ([`41e31cfde`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/41e31cfde)): Dashboard login is now one command: `/dashboard` gives a one-time link, and the website's "Log in with Minecraft" asks you to click [Confirm] in chat. Accounts are made automatically, a password is optional, and existing accounts carry over with their hand-set roles. `/linkaccount` and `/dashboardlogin` are removed, and `/dashboardregister` only points to `/dashboard`.
- **2026-12-20** ([`b8af86a31`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b8af86a31)): `/dashboard link` and `/dashboard login` now work the same as `/dashboard`.
- **2026-12-12** ([`2a169a11a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2a169a11a)): New look for the built-in web dashboard: the ZeroG "Ground Station" theme with a Night/Day switch, sidebar icons kept, player initials when a head can't load. All features work exactly as before.

### Fixed
- **2026-12-20** ([`b8af86a31`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b8af86a31)): The built-in dashboard's login link page showed a blank page. It now opens the dashboard, logged in.
- **2026-12-20** ([`41e31cfde`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/41e31cfde)): When a player had several Discord roles mapped to dashboard roles, the lowest one was picked. The highest one is now used.
- **2026-12-20** ([`41e31cfde`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/41e31cfde)): Dashboard accounts made through Discord login had no way to log in again. They can now log in with Minecraft.
- **2026-12-20** ([`41e31cfde`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/41e31cfde)): Messages to players pointed to `/dashboard url`, which only admins can run. They now point to `/dashboard`.
- **2026-12-15** ([`28092b047`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/28092b047)): Fixed animated, spinning or hovering holograms piling up copies of themselves, over 1,000 entities on some servers (issue #121). Leftover copies in existing worlds are cleaned up automatically as their chunks load.
- **2026-12-15** ([`28092b047`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/28092b047)): The jail wand stick can now be turned off with `moderation.jailSettings.wandEnabled: false` (issue #121), and disabling the `jailwand` command turns the stick off too. Left-clicking with it no longer triggers twice, and players without permission no longer get a message when clicking blocks with a stick.
- **2026-12-15** ([`28092b047`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/28092b047)): Spinning holograms no longer vanish for half of every turn; the text now reads from both sides.
- **2026-12-15** ([`28092b047`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/28092b047)): Fixed the default `Rainbow` animation dropping letters. Existing servers keep their current `animations.json`.
- **2026-12-13** ([`7f1d6e5f8`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/7f1d6e5f8)): Looking up a player's balance (dashboard lookup or `/balance <player>`) no longer creates an economy account for them, so lookups and typos stop adding fake accounts to the totals and leaderboard.
- **2026-12-12** ([`53284c694`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/53284c694)): Fixed `[AFK]` sticking to player names in join/leave messages, command output and the console even when nobody was AFK (issue #100). `afk.enabled: false` now actually turns the AFK system off, and leftover tablist scoreboard teams are cleared at server start, so existing worlds lose the stuck tag on the next restart.
- **2026-12-07** ([`0579f1846`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/0579f1846)): Removed em dashes from in-game messages in every language, starting with `/rtp`'s teleport countdown and the RTP biome picker's "Any Biome" button (about 70 messages, now using normal punctuation or a plain hyphen). Existing servers update automatically on next start; customized messages are kept.
- **2026-12-05** ([`f3ef108c8`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/f3ef108c8)): Cleaned up the dashboard audit's remaining low-severity backlog: removed dead code (an unused Discord config field, an unreachable legacy login path, duplicate unused auth routes) and added 3 features the internal dashboard backend already supported but its UI never exposed (server name/version in the header, a player's report history, teleport-to-coordinates).
- **2026-12-05** ([`d245afbf8`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d245afbf8)): The `/api/logging/*` fix claimed below on 2026-12-03 wasn't actually in that commit; this is the real fix. The dashboard's request/error/performance logging endpoints now actually record real traffic instead of always returning empty.
- **2026-12-03** ([`7fa78637e`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/7fa78637e)): A cross-app audit of the dashboard API, internal UI, and external web dashboard found and fixed 14 bugs. **Security**: an admin-only endpoint was leaking real session tokens (session hijacking risk), and a hologram management route could be mutated via a plain GET request that bypassed its admin check. Backup restore silently wrote to the wrong directory and never actually restored anything. Several dashboard-account "tab" permissions were unconditionally blocked regardless of grant. Also fixed a chat-log display bug that doubled player names on both dashboards, a Discord setting that silently failed to save, non-deterministic in-game permission sync for multi-role Discord users, missing permission checks on several admin pages in the internal dashboard, and a blank-player-name bug on the Economy page.
- **2026-12-02** ([`846e70c75`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/846e70c75)): A documentation audit found and fixed 36 stale/incorrect claims in the wiki and REST API docs, and surfaced a real bug: `/language override` admin overrides were only ever read by the dashboard's translation API, never by in-game chat/command messages, so setting one had no visible effect in-game. The in-game message pipeline now checks the override store too.
- **2026-12-02** ([`98e4b57f1`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/98e4b57f1)): **Security**: `GET /api/economy/{username}` had no auth check at all, letting any dashboard session read any player's balance; now admin-gated like the POST handler. A permission-adapter fallback path collapsed an internal explicit deny into "no opinion," letting the registry default re-grant a permission an admin had explicitly revoked (same bug class previously fixed on the pure-internal path). A sixth audit pass also fixed: sign-shop and NPC-shop lifetime revenue/sales counters resetting to 0 on every restart; `/powertool` bindings wiped on every restart; the MySQL storage backend returning stale or deleted data immediately after its own write; `/permissions group rename`/`clone` silently dropping priority, temp grants, contextual permissions, conditions and meta; the resourcepacks dashboard endpoint 403'ing a tab-granted read-only user on every GET; resourcepack assignment doing a full rewrite instead of a single write; case-sensitive item/mob spawn blacklists silently ignoring casing/whitespace mismatches; book-type detection in `/enchant` that could never match; `PlayerDataStore.delete()` always returning true regardless of outcome; and an unused, unsalted password hash removed from the dashboard registration system. Also reconciled several stale docs/config entries: removed 3 never-implemented AFK permission nodes and fixed a stale AFK node name, registered the previously-documented-but-missing `{neoessentials_tps}` placeholder, fixed a stale `/hologram refreshinterval` comment (real command is `/hologram setrefresh`), and corrected comments describing `permissions.useExternalPermissions`'s normal state to match its actual shipped default.
- **2026-12-01** ([`a4642dc7`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a4642dc7)): **Security**: fixed a Zip Slip vulnerability in the dashboard's backup restore where a crafted archive could write files outside the intended backup directories. Cloud-storage (Google Drive/Dropbox/OneDrive) OAuth tokens are now encrypted at rest instead of stored as plaintext JSON. The dashboard login endpoint is no longer exempt from the per-IP rate limiter.
- **2026-12-01** ([`a4642dc7`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a4642dc7)): Fixed several race conditions in the dashboard's analytics, leaderboard, and Discord-events endpoints that could throw errors or return bad data under concurrent dashboard requests.
- **2026-12-01** ([`a4642dc7`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a4642dc7)): The JSON storage backend no longer rewrites its entire collection file on every single save, fixing a per-second, per-listing main-thread write under the Auction House and reducing scheduled-task overhead the same way.
- **2026-12-01** ([`a4642dc7`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a4642dc7)): Several per-player caches (PvP notification throttling, chat anti-spam tracking, shop-sign click cooldowns) are now cleaned up on logout instead of growing for the life of the server process.
- **2026-12-01** ([`a4642dc7`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a4642dc7)): Corrected several documentation mismatches: `economy.json` now documents the `startingBalance` key it already supported, the dashboard's custom-group tab permission list was missing 4 valid tab ids, and `permissions_nodes.txt` listed anti-spam and dashboard permission nodes that didn't match what the mod actually checks.
- **2026-12-01** ([`a4642dc7`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a4642dc7)): Removed several unused legacy code paths found during a full-codebase audit, including a non-functional duplicate resource-pack system and in-app help text describing the already-removed database browser feature.
- **2026-12-01** ([`a4642dc7`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a4642dc7)): Display/log-only coordinate text in a few commands and placeholders used truncation instead of floor for negative coordinates (cosmetic only; actual teleport destinations were already correct).
- **2026-12-01** ([`8a17a28b`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/8a17a28b)): Removed a dead PermissionsEX integration that never actually worked (PermissionsEX is a Bukkit/Spigot plugin, not a NeoForge mod, so it could never run alongside this mod) along with its unused tab-completion helper and leftover translation strings.
- **2026-12-01** ([`f3270812`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/f3270812)): A second audit pass found and fixed more issues. The dashboard's teleport-cancel-on-move/damage settings and server-wide warp cap were silently write-only; both now actually take effect. Split-config mode was silently dropping the pvp, spawn-mob, and crate-permission config sections. The MySQL storage backend now backgrounds its writes instead of blocking the main thread. Fixed two dashboard endpoints that weren't admin-gated like their sibling routes, a hologram animation timing thread-safety issue, and several more unbounded per-player caches that now clean up on logout. The dashboard's server log viewer no longer reads the entire log file on every poll. Removed more confirmed-dead code and fixed the dashboard's translation API to respect admin language overrides.
- **2026-12-01** ([`b986c3cf`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b986c3cf)): **Security**: a dashboard user granted only the "tasks" tab could escalate to full console command execution; now correctly restricted to true admins. `/warn` and related commands were missing the staff-protection check every other moderation command has, now fixed. A third audit pass also fixed a reload bug that silently emptied all kits until a restart, a scoreboard thread-safety issue, and wired up the dashboard whitelist feature (previously had no real effect). Fixed misattributed usernames in two dashboard handlers, a full-rewrite performance issue in the jail system, more unbounded per-player caches, more dead code, a permission gap in crate key lookups, an inconsistent WebSocket auth check, a command-blocklist typo, and doc fixes.
- **2026-12-01** ([`585583c0`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/585583c0)): **Security**: a fourth audit pass found three more dashboard privilege-escalation paths in the same vulnerability class as the previous round's task-scheduler fix (sudo command execution, server stop/restart/reload, and self-granted admin permissions, each reachable via an ordinary tab-write grant), plus a related gap letting a tab grant read or delete other players' private warps. All now correctly require true admin. Also fixed `/vault convert` duplicating balances instead of transferring them, a CSV shop-import bug where multiple new admin shops collapsed onto one identifier, permission conditions that silently ignored `OR` and failed open, and a main-thread-blocking issue in the permission system's save path. Several smaller fixes included as well.
- **2026-12-01** ([`c4a4ab86`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c4a4ab86)): A fifth audit pass fixed the Discord role sync feature silently demoting a manually-set permission group, contradicting its own never-demotes guarantee. A read-only dashboard account could view private per-player data (homes, health, stats, playtime, weather) that should have required admin. The YAML storage backend no longer blocks the main thread on every save, matching other backends' existing fix. A public API other mods register economy/permission/chat providers into is now thread-safe. Several smaller fixes included as well.
- **2026-12-01** ([`768d5b80`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/768d5b80)): Found and fixed 4 issues during live dashboard/in-game dynamic testing. `GET /api/player/homes/{name}` returned a 500 instead of a 404 for an unknown or offline player. `GET /api/files/browse` (and its read/download/delete/listBackups siblings) returned a generic 403 instead of a 400 when the required `path` query parameter was missing. `/jail`'s "no locations set" enforcement message had a formatting bug (missing period, double space) from passing a raw sentence where a translation key was expected. A permission or economy balance granted by player name before that player's first-ever join could silently resolve to the wrong UUID and never apply once they actually connected; the shared name-to-UUID lookup now computes the same UUID the real login path would assign.

---

## [1.0.8] — 2026-11-05

### Added
- **2026-11-18** ([`b29ea684`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b29ea684)) — Global (`/setwarp`) warps can now be capped per-player via `warpSettings.maxGlobalWarpsPerPlayer` (`-1` = unlimited, default), with `neoessentials.warp.limit.global.<amount>`/`.unlimited` permissions to exempt specific groups from a restrictive default.
- **2026-11-19** ([`1b4a8357`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1b4a8357)) — `customJoinMessage`/`customQuitMessage` in `chat.json` can now be a per-group object (`{"default": "...", "group:vip": "...", ...}`) instead of a single string, falling back to `default` for any group with no override.

### Fixed
- **2026-11-17** ([`e38e90ed`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e38e90ed)) — Chat → Discord relay could go completely silent with no error or warning — disabling chat channels left nothing for the per-channel Discord toggle to read (now defaults to on instead), and Mc2Discord/SDLink's own native chat relay was being wrongly trusted to cover the message after NeoEssentials had already canceled the underlying chat event for its own formatting, which also blocks the bridge mod's native relay from seeing it. NeoEssentials now always sends chat itself in that case.
- **2026-11-17** ([`5ca173c2`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/5ca173c2)) — `docs/API.md` wrongly documented the dashboard API's default ports as 8090/8091 — the mod's actual shipped `config.json` default is 8080/8081. Docs now match.
- **2026-11-19** ([`bf515e4b`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/bf515e4b)) — Chat → Discord relay could still go silent via Mc2Discord even after the previous fix — its own `sendChatMessage` API only delivers to a channel subscribed to `"chat"`/`"minecraft"` in `mc2discord.toml`, sending to nobody if none are. Now detected at startup with a warning telling you to add that subscription, or set an explicit `discord.channelId` in NeoEssentials' own config to skip Mc2Discord's routing entirely.
- **2026-11-19** ([`1b4a8357`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1b4a8357)) — `/vanish` only hid the player themselves; vanilla's join/leave broadcast, NeoEssentials' own custom join/quit message, and its Discord relay call all still fired regardless. All three are now suppressed for a vanished player (a mc2discord channel subscribed to `player_connect`/`player_disconnect` still relays natively on its own, independent of this fix).
- **2026-11-20** ([`b940e3a0`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b940e3a0)) — The real remaining cause behind continued "mc2discord incompatible" reports on #78: NeoEssentials cancels the vanilla chat event for every message (to apply its own formatting), which blocks a bridge mod's own native relay for ALL chat, not just global/staff — so NeoEssentials' own per-channel `discord.enabled` became the only path left for chat to reach Discord. `local` (the default channel plain, unprefixed chat lands in) shipped `discord.enabled: false`, so even a fully correct bridge-mod setup still saw no chat reach Discord unless players used `!` for global. `local.discord.enabled` now defaults to `true`, with existing configs migrated forward automatically unless already customized.
- **2026-11-20** ([`629fc6c0`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/629fc6c0)) — **Security**: typing a chat channel's configured prefix directly (e.g. `@message` for the default staff channel) bypassed that channel's permission check entirely — any player could post into permission-gated channels, including the private staff Discord relay, with no permission at all. Also closed a gap where staff holding ban/jail/freeze/kick permissions could target other staff or admins with no immunity check — a staff member now needs the matching `.override` permission to act on a target holding `.exempt`. Ban/tempban/banip/tempbanip reasons are now sanitized the same way kick/jail/freeze reasons always were.
- **2026-11-20** ([`2e5fdcd9`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2e5fdcd9)) — **Security**: an NPC shop sale could leave a player with both the sale price and the un-sold items if a failed item-removal's rollback was itself rejected — items are now removed and confirmed before any money changes hands. A similar gap in the chest-shop buy-refund path could leave a buyer who paid with neither item nor refund; both refund paths now use the same guaranteed-settlement fallback the seller-payout path already had. Also fixed a race between the dashboard's shop-price CSV import and live shop trading.
- **2026-11-20** ([`02080170`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/02080170)) — `/neoessentials-permissions` and `/neoe-perms` now check the registered `neoessentials.permissions.list` permission instead of raw vanilla op status. `/spawn`, `/setspawn`, `/setspawnhere` and `/spawninfo` no longer throw an error when run from the server console. The permission API's internal backend setters are now guarded against being silently replaced by another mod after initialization.
- **2026-11-20** ([`b3bb3e3e`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b3bb3e3e)) — **Security**: the bundled dashboard's player-data endpoints (live location, inventory, health, profile, and the online-players list) only required a logged-in session, not an admin one — any self-registered viewer-role dashboard account could read any player's exact live location, inventory and health, including vanished staff. Those endpoints now require admin, and vanished players are masked from the online list, the join/leave events feed, and per-player lookups for any non-admin session.
- **2026-11-20** ([`e9ef032c`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e9ef032c)) — A delayed teleport (home/warp/spawn/tpa — anything with a warmup) no longer completes if the destination becomes unsafe, or the player gets frozen/jailed, during the warmup. Fixed a race between the dashboard's rules editor and in-game `/rules` edits. Loosened an overly broad reason filter that rejected any ban/kick/jail/freeze reason containing a plain `%` character. Several per-player caches are now cleaned up when a player disconnects instead of growing unbounded over server uptime.
- **2026-11-20** ([`837fbc1a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/837fbc1a)) — `/kit` no longer charges you before confirming the kit is actually available — a failed claim previously still took your money with no refund. `/pvp toggle` now has a short combat-tag cooldown (default 15s) so you can't opt out mid-fight to dodge a loss, and a PvP-blocked hit no longer applies knockback or on-hit enchant effects even though it already dealt no damage. Votifier vote rewards are now deduplicated so a replayed vote can't farm rewards repeatedly.
- **2026-11-20** ([`c0f7a949`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c0f7a949)) — The dashboard's external resource-pack registration now validates the URL and hash before pushing the pack to players, instead of accepting whatever was typed into the form.
- **2026-11-24** ([`4673ac89`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4673ac89)) — Denying a permission node (e.g. `-neoessentials.anvil` on a group) could be silently ignored if that node defaults to allowed when nothing is configured (true for most nodes) — the permission system couldn't tell "denied" apart from "nothing configured" internally, so its registry-default fallback re-granted it anyway. Only nodes that default to denied were actually blocked by a negation before this fix.
- **2026-11-30** ([`9a0c7386`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/9a0c7386)): **Security**: fixed a CurseForge-flagged issue where the mod downloaded database driver JARs from the internet at runtime and could run an external command on the server's machine. Built-in SQLite storage support has been dropped entirely; `storage.type` now supports only `json` (default), `yaml`, or `mysql`. The MySQL driver is now bundled in the mod jar instead of being downloaded on first use. The dashboard's database browser and the one-time legacy `auctionhouse.db` import (both built on the removed SQLite driver) have been removed. `/backup` no longer runs an admin-configured external shell command, it still runs `save-all`. The Cloudflare Tunnel dashboard feature has been removed entirely.

---

## [1.0.7] — 2026-10-16

### Added
- **2026-10-17** — Build 5 ([`c73d350d`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c73d350d4f870af1526567ec1645645f2e877091)) — `/chestshop hologram move` now also works with no arguments (moves it to wherever you're standing), plus a new `/chestshop hologram movepos <signX> <signY> <signZ>` that does the same without needing to look at the sign. Max offset from the sign raised from ±4.5 to ±16 blocks.
- **2026-10-24** — Build 14 ([`28d8ec7a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/28d8ec7a2728f2f2726ee65a2a9c13ac52f17d79)) — `/dashboardregister` now shows a clickable link to the paired external dashboard's own `/register` page when one is configured, instead of only the in-game token flow. Internal-only servers are unaffected. Relates to #75.
- **2026-10-30** — Build 15 ([`b0c203ef`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b0c203ef310a935618ffd4faefea431588a1a9fa)) — The mod can now run the internal (bundled) dashboard behind its own Cloudflare Tunnel, mirroring the external dashboard's existing Docker setup. New `/dashboard tunnel enable <token>|disable|status` commands and `webDashboard.tunnel.*` config launch and supervise an already-installed `cloudflared` connector as a subprocess tied to the dashboard's start/stop lifecycle.
- **2026-11-02** — Build 16 ([`86dafcba`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/86dafcbae6771cc7697a8ca5f42a66118645a7d1)) — Per-group dashboard permissions — an in-game permission group can now be given granular dashboard access instead of only the 4 fixed roles. New `webDashboard.groupPermissions` config maps a group to a list of `{tab, access}` grants (read/write per tab); a player's role syncs to this automatically from their primary in-game group. Supported on both the internal and external dashboards.

### Fixed
- **2026-10-17** — Build 5 ([`c73d350d`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c73d350d4f870af1526567ec1645645f2e877091)) — `/tp` silently required real vanilla op status instead of any NeoEssentials permission (even a full wildcard admin got "Unknown or incomplete command") — it collided with vanilla's own `/tp`, whose permission check Brigadier's command-merging kept instead of ours.
- **2026-10-18** — Build 10 ([`81c7a57a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/81c7a57a3226783c4b3da7e385c638a5284d9851)) — Reduced hologram scheduler overhead with no behavior change — dimension lookups are cached once per cycle instead of rescanned per hologram, and static (non-animated) lines no longer re-run a string search on every animation tick.
- **2026-10-20** — Build 11 ([`76d1901f`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/76d1901f7b451af60aa3549ff2d5997fc52fb88f)) — Dashboard "Reset password" now actually shows the generated temporary password in its toast instead of a generic "Password reset for X." message. Fixes #75.
- **2026-10-24** — Build 12 ([`efdf37cf`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/efdf37cf3d86496e5aba3addd538e8a5b4cc5666)) — `/dashboardregister complete` no longer takes a password argument (it leaked into the server console log like any command does) — it now generates a one-time temp password and shows it in chat instead. Fixes #75.
- **2026-10-30** — Build 15 ([`795c2bef`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/795c2bef6f0e41b8dc9174c645f57b4cd6451c6a)) — Polished the internal dashboard's login page to match the external dashboard's design pass — the login card now uses the shared `dash-card` panel styling and `hover-lift` interaction instead of a plain bordered box.
- **2026-10-30** — Build 15 ([`3e2addca`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3e2addca8af1ef94b082bbf67652ed89c2827aea)) — The "config splitting available" notice could repeat in a joining admin's chat on every server restart instead of showing once. It's now console-only — the unconditional console log lines already covered the same information every boot without that fragility.
- **2026-11-02** — Build 16 ([`4bb675e4`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4bb675e425f86cb6b1f6fc894e059fda1dbb5bbb)) — Fixed the same unloaded-chunk-at-border teleport bug (issue #72) at 6 remaining call sites in `RandomTeleportManager`/`MiscTeleportManager` — switched a raw `(int)` cast to `Math.floor()`.
- **2026-11-02** — Build 16 ([`5ef902cd`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/5ef902cd6e561603192f1c3950789d371e8f7810)) — Fixed an error on every server start from kit loading running before vanilla's item-component system was ready — now only loads after the server has fully started.
- **2026-11-02** — Build 16 ([`875f8f57`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/875f8f577ee2674a8dfe5f31c419f73bdcc14173)) — Mute/AFK/advancement messages to Discord could skip mention-sanitization and truncation that chat already got, since each bridge adapter built its own message string separately. These now go through shared, always-sanitized helpers.
- **2026-11-03** — Build 19 ([`4988ecf1`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4988ecf1c5d8d9bcc60bb08320641efa4c0bd3d2)) — Security: `GET /api/auth/discord?username=` and the legacy minecraft-type login minted a real dashboard session from a bare username with no proof of ownership — up to full Admin impersonation. Replaced with an in-game confirm flow (`/dashboardlogin <code>`); no session mints until the real player confirms it.
- **2026-11-03** — Build 19 ([`92f4c2dd`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/92f4c2dda30804eed3003f0544ad6dd613c9d7ee)) — Editing a hologram's lines/frames while visible could throw or briefly show garbage text — the backing lists had no synchronization between the command thread and the animation scheduler. Switched to `CopyOnWriteArrayList`.
- **2026-11-03** — Build 19 ([`e4fe4103`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e4fe4103fb0867e578ec79d6ee67466886e237c1)) — ~16 manager singletons could silently construct two separate instances under concurrent dashboard/main-thread access. All now synchronize their `getInstance()`.
- **2026-11-03** — Build 19 ([`e986ddfc`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e986ddfc669b7840ae4ff7e56d92941cc1c62e5b)) — A failed storage write during a ban, mute, balance change, or permission edit was silently swallowed, reporting success while the change existed only in memory. Every persistence call now checks and surfaces the real result.
- **2026-11-03** — Build 20 ([`2cce5f8c`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/2cce5f8cbea07b38f96ca0d831222c63f07e8ecd)) — Security: a CUSTOM-role dashboard user granted write access to the "users" or "apikeys" tab could self-promote to full Admin or mint a durable non-expiring API key, via a stale admin-only path list. Both paths are now always admin-gated regardless of tab grants.
- **2026-11-03** — Build 20 ([`50f2acff`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/50f2acffe374eb3c9a86f36a2f9373d0d81cd201)) — The dashboard's run-command endpoint and its stats sampler/player-statistics endpoint read and mutated live world state off dashboard HTTP threads, racing the main tick loop — now correctly marshal onto the main thread. Also fixed directory deletes claiming a backup was made when none was.
- **2026-11-03** — Build 20 ([`7caecb9a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/7caecb9a4c52146c6a8378f58217036ab09cb12a)) — Config saves (crates, leaderboard, scoreboard, teleport/warps, cloud storage) silently swallowed write failures the same way storage writes did before Build 19 — "saved" responses now check the actual result.
- **2026-11-03** (Build 21, [`74f327a9`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/74f327a9)): Freeze/unfreeze, command autocomplete, and server statistics were the last dashboard handlers still touching live server/player state off the dashboard's own HTTP threads, the same hazard already fixed for their sibling handlers in Build 20. They now correctly marshal onto the main thread.
- **2026-11-04** (Build 25, [`610b4bfb`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/610b4bfb)): `/effect` built its potion effect with an unregistered holder, which silently broke that player's data saves (every autosave/logout) until the effect was cleared, rolling back progress made in between. Now uses the registered holder for the effect instead. Also fixed `/effect` ignoring its own config toggle.
- **2026-11-04** ([`e3ea3d51`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e3ea3d51)): `/ptime`, `/pweather`, `/spawnmob`, and `/unlimited` each had their own config toggle but ignored it, same bug as `/effect` above. All four now respect their config toggle.
- **2026-11-04** ([`d2eb1b63`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d2eb1b63)): 24 more commands had the same unused-toggle bug (fireball, tree, break, ice, bottom, tpaall, broadcastworld, firework, nuke, antioch, kittycannon, beezooka, itemdb, potion, info, rest, backup, broadcast, time, weather, kill, gamemode, tpo, tpoffline, condense, showkit, powertoollist, customtext, payconfirmtoggle, ciconfirmtoggle, item, rtoggle, me, tptoggle, gc, lightning, skull, itemname, itemlore, remove, loom, cartography). All now respect their config toggle.
- **2026-11-04** ([`8990b634`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/8990b634)): `/world`, `/spawner`, `/recipe` had the same bug, and `/warpinfo` had it worse (registered from the mod's bootstrap directly, bypassing its toggle and the teleportation module switch entirely). All now respect their config toggle.
- **2026-11-04** ([`fcf4f24b`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/fcf4f24b)): `/potion add` built its stored effect with an unregistered holder, silently breaking the held item's own save once it entered a serialized inventory slot - same bug as `/effect` had. Also fixed the dashboard's player-effect endpoint, which had the identical bug and was never touched by the earlier `/effect` fix since it's reached through the REST API instead of the command.
- **2026-11-04** ([`d76d6782`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d76d6782)): **Security** - a dashboard database-browser REST API (including a raw-SQL `/query` endpoint) had no authentication at all and was never wired up to the dashboard's HTTP server, so it was unreachable - but if it had ever been registered without the gap being caught, anyone could run arbitrary SQL against every plugin database with no login required. Added the admin-only check every other dashboard endpoint uses, closed a table-name SQL-injection path, rejected stacked SQL statements, and registered it through the normal auth middleware so it's now an actually-secured feature.
- **2026-11-04** ([`e08de38b`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e08de38b)): **Security** - five more dashboard handlers had the identical bug: no auth, never registered, covering resource-pack upload/delete, scheduled-task CRUD/execution, server log access, and a full raw player-data dump with wide-open CORS. All now have proper auth and are registered. Also split a dead duplicate ban-management handler's one unique feature (whitelist) into its own `WhitelistHandler`, and fixed its session lookup, which had been recording "admin" as the audit-trail username for every change regardless of who was actually logged in.
- **2026-11-04** ([`8e550dca`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/8e550dca)): 17 more manager singletons (including `ModerationManager` and `DatabaseManager`) had the same unsynchronized `getInstance()` race already fixed for ~16 others back in Build 19. All now synchronize their `getInstance()`.
- **2026-11-04** ([`cdeac9b4`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/cdeac9b4)): **Security** - Votifier V2's vote-signature check used a plain string comparison, leaking a timing side-channel that could help brute-force the signature without the real shared token. Switched to a constant-time comparison.
- **2026-11-04** ([`3bd89034`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3bd89034)): `/effect` never got the self-vs-others permission split every other admin-targetable command has, so any player with the base permission could apply or clear effects on anyone. Added `neoessentials.effect.others`. Also documented `ptime`/`pweather`/`spawnmob`/`unlimited`'s existing `.others` tiers, previously missing from the permission reference.
- **2026-11-04** ([`b3b490f1`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/b3b490f1)): Added dashboard tab permissions for resource packs, server logs, scheduled tasks, and whitelist management, so admins can grant staff access to them without making them full Admin. The database browser and raw player-data dump stay admin-only.
- **2026-11-04** ([`a99a19bd`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a99a19bd)): Added an opt-in blacklist and per-entity permission system for `/spawnmob`, mirroring `/item`'s existing permission-based item spawning. Both off by default, so nothing changes unless a server enables them.
- **2026-11-04** ([`ff33e702`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/ff33e702)): Added an opt-in per-crate permission for `/crate open`, letting admins restrict specific crates to specific ranks even if a player holds a key. Off by default. Also registered and documented the previously-unregistered base crate permissions.
- **2026-11-04** ([`3055fe80`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3055fe80)): Added an opt-in per-enchantment-type permission for `/enchant`, letting admins reserve enchantments like Mending for VIP ranks. Off by default.
- **2026-11-04** ([`a71ec7a6`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a71ec7a6)): `/item` and `/give` silently never enforced the item-spawn blacklist/permission system, despite it being documented as blocking dangerous items from any command. Both now enforce it. `/give` also gained `neoessentials.give.others`.
- **2026-11-04** ([`0c2913be`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/0c2913be)): Crate rewards had the exact same blacklist-bypass bug as `/item`/`/give` above - a blocked reward item is now withheld with a chat notice and a server-log warning instead of being handed out unconditionally.
- **2026-11-04** ([`6dcb7eab`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/6dcb7eab)): The dashboard's "Give item" player action had the same blacklist-bypass bug as `/item`/`/give` above - it now returns an error instead of silently handing out a blocked item.
- **2026-11-04** ([`77a81816`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/77a81816)): The dashboard's "Spawn mob" player action had the same blacklist-bypass bug, this time against `spawnmobSettings.mob-spawn-blacklist`/`permission-based-mob-spawn` - it now returns an error instead of silently spawning a blocked entity type.
- **2026-11-04** ([`8dae3a68`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/8dae3a68)): `/tp <player> <target>` (forcibly teleporting another player) had the same self-vs-others permission gap already fixed for `/effect`/`/give` - added `neoessentials.teleport.tp.others`.
- **2026-11-04** ([`d5591d75`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d5591d75)): Added an opt-in per-effect-type permission for `/potion add`, mirroring `/enchant`'s existing per-enchantment permission - letting admins reserve effects like Instant Damage for staff. Off by default.
- **2026-11-05** ([`926b97c1`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/926b97c1)): Added the same opt-in per-effect-type permission for `/effect`, on top of its existing self-vs-others split. Off by default.
- **2026-11-05** ([`c704200a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c704200a)): The dashboard's "Apply effect" player action had the same blacklist-bypass bug as the dashboard give/spawn-mob actions above - checked against the target player since the dashboard has no in-game sender.
- **2026-11-05** ([`d26cae1b`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d26cae1b)): `/unlimited` could make any blacklisted item (bedrock, TNT, etc.) permanently infinite with no check at all - the helper meant for this existed but was dead code. Now wired in.
- **2026-11-05** ([`590246fa`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/590246fa)): **Security** - the dashboard's per-player NBT dump endpoint built a file path from a raw URL segment with no UUID validation, allowing path traversal to read arbitrary `.dat` files outside the playerdata directory. Now validated before use.
- **2026-11-05** ([`13c33bd6`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/13c33bd6)): `/nick` rejected valid nicknames using `&#RRGGBB` hex color codes with "Invalid nickname format" - the length check counted raw markup instead of visible characters. Fixes #77.
- **2026-11-05** ([`c21cf049`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c21cf049)): Follow-up to #77 - a hex-colored nickname set successfully but rendered as nothing in chat (worked fine in tab list). A premature `&`-to-`§` conversion in several places broke the hex-color parser downstream. Fixed everywhere it occurred.

---

## [1.0.6] — 2026-08-27

### Added
- **2026-10-09** — Build 87 ([`786492e9`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/786492e93cd10a24ac9d4ab0444d62b10e4d0008)) — The NPC shop window now shows your live balance on a gold ingot (bottom-right slot), refreshed after every buy/sell — previously only in the title, which couldn't update while the window was open.
- **2026-10-09** — Build 86 ([`d82acad1`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d82acad1c93bd92b9e91ea20a69a2749b19ca151)) — Fixed `/npcshop additem` and NPC shop listings not recognizing modded items with no `worth.yml` entry (e.g. `mekanism:osmium_ingot`) — now falls back to the item registry.
- **2026-10-09** — Build 85 ([`a7208a94`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/a7208a94fe1830740627b461d85e325c2cbaf451)) — Modded ids work in `/npcshop additem`, `addcommand` and `entitytype`; `entitytype`'s `<ai>` is optional.
- **2026-10-08** — Build 84 ([`6a3dc7be`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/6a3dc7be7e8be88a7b9e738507ff043c85f32abb)) — Easier shops: `/npcshop` accepts shop names or `this`, new `additemhand` and `editlisting ... price`, 1-based slots, shift-click stacks and balance in the NPC shop window, second-click confirmation above `shop.confirmAbove`, and fuller `/chestshop info` for command signs.
- **2026-10-07** — Build 83 ([`4ab8fcaa`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4ab8fcaafb4a911f7a8e6f178e1282a333a8ffe9)) — Command shops: sell commands from NPC shops (`/npcshop addcommand`, `/npcshop editlisting`) or `[Command]` Admin Shop signs (`/chestshop command ...`). Runs as console or the buyer, `{player}`/`{uuid}` placeholders, optional permission node, and the buyer is never charged for a command that can't run.
- **2026-10-06** — Build 82 ([`814b32ea`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/814b32ea6d2a3eb405b6083a84b7343c68610bce)) — The `[NE]` message prefix is now configurable via `general.messagePrefix` (`""` removes it).
- **2026-09-16** — Build 77 ([`1c4cc11c`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1c4cc11caf760ddaefb9ca2dfe3e14f4b59f440f)) — Valued permission nodes — groups can now hold a `"meta"` map (node -> value) for permission systems expecting a number/string instead of a plain grant, wired into NeoForge's Permission API for `INTEGER`/`STRING` node types. Used to give the rank ladder progressively higher FTB Chunks (`ftbchunks.max_claimed`/`max_force_loaded`) claim limits per tier — only effective if a mod queries limits through NeoForge's Permission API rather than its own separate config.
- **2026-09-16** — Build 76 ([`6233db30`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/6233db30f89fabfb28f37af0ab85ce82d9ca2e18)) — Added a `guest -> member -> vip -> vip+ -> mod -> admin -> owner` permission group ladder with progressively higher `/home` limits, plus playtime-based auto-promotion (guest -> member after 24h, configurable). `permissions.json` is no longer a one-time seed — every group it defines is now re-applied on every reload/restart, so editing the file and reloading actually takes effect.
- **2026-09-16** — Build 75 ([`6f9a1e6e`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/6f9a1e6e1a9c7b020308fa9fd223ff49d926538f)) — Third-party command permission gate — map an arbitrary command path (including a specific subcommand) from another mod, or a vanilla command, to a NeoEssentials permission node via `command_permissions.json`. Deepest configured path wins; denial uses the same message NeoEssentials' own commands show; permission-node changes on already-covered commands apply live via `/neoe reload`, no restart needed.
- **2026-09-16** — Build 74 ([`1b1dda8f`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/1b1dda8fdcf2764b976ba3a3674729eba0b78876)) — `/back` is now a bounded in-memory undo-stack (default 10, `teleportation.backSettings.maxBackHistory`) instead of remembering only the single most recent death/teleport location — chaining `/tpa`, `/spawn`, `/home` lets `/back` walk back through each hop in turn. Purely in-memory, cleared on disconnect/restart (no more disk persistence).
- **2026-09-15** — Build 70 ([`059dc153`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/059dc1534146b3f6a6ff12f4694164e43049064a)) — Fixed /spawn and /home instability near chunk borders (issue #72) — teleport preloading was silently loading the wrong chunk right at a border on the negative side, causing a false "unsafe location". Also added a PvP system — `/pvp on|off|toggle`, server-wide switch plus mutual per-player opt-out, newbie protection, and safe-zone integration.
- **2026-09-09** — Build 69 ([`3d3f059a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/3d3f059ad1bdf769b64a0938384afe19627dcfda)) — NPC shops can now use any registered entity type (vanilla or modded) with an AI on/off toggle — `/npcshop entitytype <id> <type> <ai>` converts an existing shop in place. AI-enabled Mobs keep their normal animations but are leashed to their spawn point; AI-disabled Mobs are frozen like the classic ArmorStand.
- **2026-09-08** — Build 68 ([`9e8ec571`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/9e8ec57143651437df86479a9b812dbfa6b05b8d)) — Fixed doubled rank prefixes in Discord — NeoEssentials' own Discord messages (chat/join/leave/mute/AFK/advancement/PMs, all three adapters) now resolve the prefix from the permission system directly instead of the vanilla scoreboard team, so they can never double regardless of a bridge mod's own native relay. Verified live against a real Discord server.
- **2026-09-07** — Build 67 ([`9ef44cb0`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/9ef44cb00aa1cc860dafed32712737c19917ea89)) — Wider Discord event coverage: Mc2Discord now relays AFK/private messages and reads its avatar URL from config instead of hardcoding it; DCIntegration now relays advancement/mute/AFK when routed to an explicit Discord channel (all additive-only, confirmed safe against DCIntegration's own native advancement relay via bytecode).
- **2026-09-07** — Build 66 ([`4282e36a`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4282e36a5b4860ec472387129788c688e6ee7cdb)) — SDLink/Mc2Discord's native-relay conflict warnings (previously console-only) are now also exposed via the dashboard's Discord status API, for admins configuring integration through it.
- **2026-09-07** — Build 65 ([`c7cc2bd2`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c7cc2bd22e025a3408004d565efa7d952ac8e33c)) — Rich Discord embeds for SDLink's join/leave/mute/AFK/advancement events when routed to an explicit Discord channel — each now has its own `discordEmbedTemplate.<event>` override with sensible defaults, matching what chat messages already got. Set an event's `enabled` to `false` to keep plain text for just that event.
- **2026-09-07** — Build 64 ([`7f95b97d`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/7f95b97d710e709438b93e65913d11a451e57c8d)) — SDLink's native-relay conflict detection now parses `simple-discord-link.toml` with a real TOML parser instead of a best-effort text scan; long chat/PM/mute/AFK/advancement text sent to Discord is now truncated before sending across all three bridge-mod adapters.
- **2026-09-07** — Build 63 ([`4e920427`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/4e9204274fc358ea72ede6a3908e1f46fe5a180b)) — Discord role → permission group sync — new `discordrolesync.json` maps Discord role IDs to permission groups, synced via DCIntegration (highest-priority group wins on multiple matches, re-checked on a timer and on join, only grants/upgrades, never demotes, internal permission manager only).
- **2026-09-07** — Build 62 ([`d1ccffca`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d1ccffca71a30a06d1aa95c4c14b953d387a4520)) — Mc2Discord native relay conflict detection — NeoEssentials now reads `config/mc2discord.toml` on startup and checks whether Mc2Discord's own channel subscriptions already relay chat/join/leave/advancement events natively, suppressing its own default-route send for that event type to avoid posting it twice. Explicit per-channel overrides still always send.
- **2026-09-07** — Build 61 ([`8ccf84d9`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/8ccf84d91f95ce87d97deb1414f74bfed7e5f879)) — Generic Discord webhook relay — a new `webhookUrl` field alongside `channelId` lets NeoEssentials post events straight to a Discord webhook over plain HTTPS with no bridge mod installed at all. Chat/advancement messages impersonate the sending player. Takes effect immediately on `/neoe reload`, no restart needed.
- **2026-09-07** — Build 60 ([`e7a908bc`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e7a908bc77afcd69e0f9aeb2df46336b6b26a6ff)) — Per-event Discord channel routing for join/leave/mute/AFK/advancement/private-message events (new `discordEventChannels` config section) — previously only chat could route to a specific Discord channel. Works with SDLink, Mc2Discord, and DCIntegration (which additionally gained join/leave routing for the first time).
- Sidebar scoreboard system — `/scoreboard` with config-driven boards, conditions,
  animation, group/player overrides, a toggle command, and a dashboard endpoint.
- General leaderboard system — `/leaderboard` (`/lb`), with `money`/`kills`/`mob_kills`/
  `playtime` boards and `{leaderboard_<board>:<rank>:name|value}` placeholders.
- Leaderboard boards are now config-driven (`leaderboard.json`) — register any vanilla
  per-player stat (blocks mined, mobs killed, distance, etc.) as a board via config, plus
  "custom" point-total boards (`/leaderboard admin set|add|reset|create|delete`) and a
  `LeaderboardAPI` for other mods to register their own boards.
- `/leaderboard hologram create <board> <id> [lines]` — generates a ranked leaderboard
  hologram in one command; the lines keep updating live on their own.
- Leaderboards can now rank non-players — a new `shop_sales` board ranks sign/chest and NPC
  shops by total revenue, shown by shop name instead of a player name.
- Per-board `refreshInterval` in `leaderboard.json` (was a fixed 60s for every board).
- Leaderboard styling: automatic per-rank medal/color placeholders (`:medal`/`:rankcolor`),
  per-board `entryFormat`/`headerFormat` chat templates, and a new paginated GUI viewer
  (`/leaderboard <board> gui`) with real player heads and per-board icons.
- `/tpr`/`/rtp` can open a biome-select chest GUI instead of teleporting instantly — opt-in
  via `randomTeleportSettings.mode: "gui"` (default unchanged). Lists every biome the
  dimension can generate (modded biomes included automatically), plus a "Random — Any Biome"
  button; picks a real spot in that biome or shows a clear error if it can't find one within
  the server border. Icons default to that biome's sapling/dedicated block; admins can pin
  biomes to fixed slots and/or override icons via `biomeMenuItems`.
- Votifier vote listener — its own TCP port, both V1 (RSA) and V2 (NuVotifier-compatible)
  protocols auto-detected, per-site reward config (commands/crate keys), offline vote queueing,
  vote party, and `/vote`/`/votes`/`/voteparty` commands.
- Crates — weighted reward-pool crates with a key balance system, opened via `/crate open` or
  a physical block, three opening animations (roulette/sequential/instant), and full admin
  commands to define crates/rewards in-game. Votifier can grant crate keys per vote site.
- `/crate admin setblock` now auto-creates a hologram above the block (named `crate_<crateId>`,
  findable in tab-completion), fully customizable via any `/hologram` subcommand.
- Left-clicking a physical crate block now opens the no-cost reward-odds preview (shift+click to
  still break it).
- `/crate key giveitem <player> <crate> <amount>` gives real, tradeable physical crate key
  items — no virtual balance required to redeem one.
- Tablist `header`/`footer` frames can now be written as their own JSON array of lines instead
  of hand-escaping `\n` inside one long string — e.g. `["Line 1", "Line 2"]` as one frame.
- Crate key item names now support `{animation:NAME}`/gradients/rainbow, not just `&`-codes —
  matching what already worked in the crate's hologram text (a snapshot per-item, since a held
  item can't be live-repainted the way a hologram can).
- Crates now support separate display names for chat and the key item —
  `chatDisplayName`/`crateKeyDisplayName` (`crates.json`), plus `/crate admin
  setchatname`/`setkeyname`, both falling back to `displayName` if unset. Previously an animated
  `displayName` flashed a different random snapshot frame in every chat message with no way to
  opt chat out of it specifically.
- `/crate keys [player]` now lists every registered crate on its own line, including ones you
  have zero keys for, instead of only comma-joining the crates you actually held keys for.
- Fixed the console being flooded with `PermissionManager is null` warnings on servers using an
  external permission adapter with no prefix/suffix support (e.g. FTB Ranks) — that's the
  expected state there, not a failure, and no longer logs a warning.
- Hologram refresh/animation tick rates were hardcoded — now configurable via
  `hologram.refreshInterval`/`animationInterval` in `config.json`, same convention as tablist/
  scoreboard's `refreshInterval`. Applies with `/neoe reload`.
- New per-board `refreshMultiplier` in `scoreboard.json` (default 1) lets one board cycle its
  animation frames slower than the rest without touching the global refresh rate. Default
  `refreshInterval` for tablist/scoreboard/hologram tightened from 20 to 10 ticks (smoother out
  of the box) — only affects fresh installs, existing configs are untouched.

### Fixed
- **2026-10-07** — Build 83 ([`c91589b2`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/c91589b2ba047a62201c61db50a7a53e79947465)) — Config upgrade backups are now kept in `config/neoessentials/backups/` (newest 5 per file) instead of piling up next to the configs.
- **2026-10-06** — Build 80 ([`d541d052`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/d541d052a255cd1648f372ead6d6683606fb6889)) — Custom join/quit messages (`customJoinMessage`/`customQuitMessage`) now replace vanilla's "X joined/left the game" message instead of showing alongside it. Leaving them at `"none"` keeps the vanilla message.
- **2026-10-05** — Build 78 ([`6f8a2a85`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/6f8a2a857ab7b277370a5455bb535a7a7165e1c8)) — Fixed a stale [AFK] tag surviving logout/login (issue #73): AFK state resets on login, and `@s` names in `/tellraw` no longer keep a stale [AFK] tag.
- **2026-10-05** — Build 78 ([`5e8f8bf4`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/5e8f8bf458e88b4c7a182f9572993d6eaaca5d0e)) — Holograms no longer force-load chunks nobody is near; animated holograms in unloaded chunks were reloading their chunk and re-creating their entities every tick, causing heavy lag.
- **2026-09-06** — ([`e0b60fb9`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/e0b60fb95f3b916a046b3925cf2d519fd35272ed), docs only) — Documented `nametagSettings.enabled: false` in `tablist.json` as the fix for Discord chat-bridge mods (e.g. SimpleDiscordLink) showing the rank prefix twice. In-game chat is unaffected; no code change needed.
- **2026-09-06** — Build 59 ([`ffaa874f`](https://github.com/ZeroG-Network-PTY-LTD/NeoEssentials/commit/ffaa874f416187d0ec7b9845bbf42d80d9fa3f09)) — Fixed a player's name showing as literal `HNAME<name>/HNAME` in chat instead of a clean clickable name when a chat-format template wrapped `{neoessentials_username}` in `<gradient:...>`/`<rainbow>` (the common way to give an FTB Ranks/LuckPerms rank a colored name). Fixes #70.
- The startup admin-notice chat block (bug-report links, config split available, etc.) is now
  gated by a dedicated `neoessentials.admin.notice` permission node instead of a hardcoded
  OP/wildcard check, and all pending notices render as one combined block. Also removed the
  "LEGACY DATA FILE(S) NO LONGER READ" notice entirely.
- FTB Ranks servers can now use `"group:<rank>"` chat-format keys and the
  `{ftbranks_prefix}`/`{ftbranks_suffix}`/`{ftbranks_rank}`/`{ftbranks_group}` placeholders —
  these never actually worked on FTB Ranks before (only LuckPerms). Group now resolves from the
  player's highest-power rank; prefix/suffix come from that rank's `ftbranks.name_format` value.
  Also fixed `"group:<name>"` keys being case-sensitive against the (always-lowercased) resolved
  group name, which affected every permission backend, not just FTB Ranks.
- `/permissions group <group> setprefix|setsuffix` no longer shows a raw "unexpected
  error" when the internal permission manager isn't active (e.g. an external permissions
  plugin like LuckPerms is in use) — it now explains why instead.
- `{luckperms_group}`/`{luckperms_primary_group}`/`{ftbranks_rank}`/`{ftbranks_group}`
  placeholders no longer resolve to an empty string when LuckPerms/FTB Ranks is actually
  active — `prefix`/`suffix`/`displayname` variants were unaffected.
- Nicknamed players (`/nick`) now keep their permission-group prefix/suffix in the tab list —
  a nickname used to silently drop it the instant it was set, on any group.
- `PermissionAPI.getPrefix()`/`getSuffix()` now fall back to the internal permission system
  when LuckPerms/FTB Ranks has no opinion, matching `getGroupWeight()`/`getPrimaryGroup()`'s
  existing behavior. FTB Ranks servers previously got no prefix/suffix at all through this
  mod, ever; LuckPerms groups with no `prefix`/`suffix` meta set now fall back to an internal
  one too instead of showing nothing.
- Five more places had the identical internal-manager-only bug (found by auditing every
  remaining call site): the public `NeoEssentialsAPI` group lookup, the `{group}` placeholder,
  per-group tablist column bucketing, chat badge group gating, and player tags all silently
  fell back to `""`/`"default"` under LuckPerms/FTB Ranks — now fixed the same way.
- Config-version upgrades (the merge that adds new default keys/boards to an existing config
  on update) were silently failing on Windows — fixed. Also fixed new default boards (like
  `shop_sales`) not reaching an already-upgraded install even after that fix.
- `/tpr`/`/rtp` could lag or crash a server, especially without pre-generated terrain — it was
  force-generating far more chunks per teleport than necessary (an unneeded 9-chunk safety
  grid for RTP specifically, plus a 10-chunk burst refilling the background cache right after
  every teleport). Both fixed; new `prewarmBatchSize` config caps the refill burst, and lower
  default range/attempts reduce worst-case cost on fresh servers. `/tpr` also now announces
  its warmup delay and that moving cancels it — that already worked, it just wasn't visible.
- Splitting your config (`/neoe config split`) silently dropped web dashboard settings and your
  storage backend choice entirely — neither was ever registered in the split-config section
  list, so both always fell back to defaults after splitting (dashboard settings, and storage
  reverting to `"json"` even if you had SQLite/MySQL configured). Both fixed — `webDashboard`
  now gets its own `dashboard.json`, `storage` now lives in `main.json`. See the Split Config
  wiki page if you already hit this — your original values are recoverable from
  `config.json.backup`.
- Right-clicking a physical crate block ran the whole open flow twice per click (duplicated
  "no keys" message, could double-consume keys) — fixed.
- A crate with no rewards configured yet silently ate a key and reported the misleading "no
  keys" error instead of "no rewards configured" — fixed; the key is no longer spent unless a
  reward actually exists.
- Tab-completion was silently missing on ~25 command arguments across 16 files (crate/hologram/
  home/board/group names, item ids, player targets, etc.) — full audit, all fixed.
- A crate's `&`-coded display name showed up as literal text (e.g. `&7Common Crate`) instead of
  being colored, in chat, GUI titles, and the key item's name — fixed mod-wide (every command
  reply built via `MessageUtil`, not just crates).
- `{server_name}` is now a plain, independently-configurable name (`general.serverName`), no
  longer tied to any MOTD — a new `{server_motd}` placeholder covers the "show the actual
  configured MOTD" case instead.
- `/neoe reload` silently did nothing for the scoreboard system (only tablist was fixed for
  this before) — scoreboard.json edits now actually take effect on reload.
- Some inventory-utility client mods' "pull items from the open GUI" button could steal (and
  duplicate) items straight out of `/crate preview`/the opening reveal GUI — an initial fix
  missed the exact method these mods use to blank the slot; now every mutation path on the
  container is locked down, closing it regardless of which mod is doing the pulling. Confirmed
  (via Quark) that some mods don't even need a mutation method — they just read and copy the
  item — so both crate GUIs now also mark every displayed item and sweep it out of your real
  inventory if it ever ends up there, regardless of how it got there. The preview's close/prev/
  next buttons and filler panes were missed by the first pass of that marking; fixed too.
- Physical crate key items were never actually giveable, and even a key item obtained some
  other way still required virtual balance to redeem — both fixed (see `/crate key giveitem`
  above).
- A malformed config file (e.g. a stray brace from a manual edit) could crash the entire server
  repeatedly — a JSON parse error now falls back to defaults for whatever that file drives
  instead of taking the server down.
- A nicknamed player still showed their real IGN in tab to anyone who joined the server after
  the nickname was set — every join now re-syncs everyone's nickname overrides, not just the
  joining player's own.
- `/neoe reload` (and `/scoreboard reload`) could kick every player seeing the sidebar
  scoreboard with a fatal "Network Protocol Error" — fixed.
- The permission system couldn't recover from a failed boot init without a full restart (kept
  logging `PermissionManager is null` all session) — `/neoe reload` now re-initializes it from
  scratch when that happens instead of failing the same way forever.
- The "config splitting available"/"legacy data files" admin notices nagged on every single
  restart forever — each now shows once per install instead of once per session.
- Closing the crate GUI immediately after using a pull-mod extraction button could still win the
  race and keep the item — closing now sweeps a few more times over the next ~4 seconds instead
  of just once, closing the timing window entirely.
- `/crate admin create` didn't say where the new crate went — now points to
  `config/neoessentials/crates.json`.
- `/scoreboard reload` never refreshed `animations.json` — only `/tablist reload` did. Editing
  an animation and reloading via the scoreboard command left the old frames showing (raw
  `{animation:...}`/gradient text, unformatted) until a `/tablist reload` also happened to run.
- `/eco give|set|take`/`/pay` never invalidated the leaderboard "money" board (only `/baltop`'s
  own cache), so a balance change could leave a scoreboard "richest player" line stale for up
  to 60s — fixed. `/baltop` and `/leaderboard <board>` also both misreported "no data" on the
  very first call ever, even with real data present — fixed.
- The economy system had no way to recover if it never finished initializing at boot (silently
  stopped persisting balances for the rest of that session) — `/neoe reload` now retries it,
  same as the permission system's existing self-heal.
- `/pay` and `/eco give|take` crashed on every use whenever `security.enableInputValidation`
  was turned off — a validator returned the wrong type in that bypass path — fixed.
- `{animation:NAME}`/gradient/rainbow tags never resolved in chat — every command reply used a
  color-code-only parser that didn't know those tags existed, so they showed as raw literal text
  (reported for a crate's name showing `{animation:animation}` unresolved when opened). Fixed
  mod-wide at the shared message-building code, not just for crates. Note: a sent chat message is
  a permanent snapshot of whichever animation frame was current the instant it was sent — chat
  has no live-update channel like tablist/scoreboard/holograms do, so there's no
  `intervalMs`/`refreshInterval` equivalent for it.
- Crate GUI titles and a crate key's lore/hover text now also resolve animation/gradient tags,
  matching the key's name (fixed earlier) — same one-time-snapshot behavior.
- Confirmed, not a bug: crate keys (`/crate admin setkey`) already support any vanilla or modded
  item, full NBT/data included — no fixed item list.
- An animation frame's gradient/rainbow tags were silently stripped in chat unless
  `chat.richText.enabled` was separately turned on (off by default) — tablist/hologram always
  rendered them regardless of that setting. Fixed — animation gradients/rainbow now always render
  in chat too; the config still gates a player typing raw gradient tags themselves.
- `/neoe reload` never actually reloaded `leaderboard.json` (only the dedicated `/leaderboard
  reload` did) — every sibling system's refresh interval already worked via `/neoe reload` except
  this one. Fixed.
- `{animation:NAME}` froze on its first frame forever, mod-wide (holograms, scoreboard, chat,
  crate keys), on any server with the tablist module disabled — the only thing that ever advanced
  the animation clock was tablist's own tick handler, which never ran once tablist was off. No
  hologram/scoreboard interval setting could fix this since the clock itself never moved. Fixed —
  animations now advance every tick regardless of whether tablist is enabled.
- Renamed `hologram.refreshInterval` (`config.json`) to `hologram.pollIntervalTicks` — it was
  easy to confuse with each hologram's own, separate, seconds-based `refreshInterval`
  (`/hologram setrefresh`), which is the one that actually controls how often placeholders
  refresh. Lowering the old key below that value did nothing visible. Existing values carry over
  automatically on upgrade.
- Hologram animations advanced in visible bursts ("jumpy"/slow) no matter how low the animation's
  own `frameDuration` was set, even though the same change applied instantly and smoothly in
  tablist/scoreboard — hologram refresh and animation ticking shared one background thread, so a
  slow refresh cycle delayed the next animation tick behind it. Fixed — they now run on
  independent threads. Also promoted a silently-swallowed hologram render error to a visible
  warning.
- Crate rewards/keys with saved item components (custom name, lore, enchantments) could silently
  lose that data on server start due to a startup ordering race between two separate listeners.
  Fixed — crate loading now always happens after the fix that binds the registry access it needs.
- Hologram animations could still burst under load even after the thread split above — the
  scheduler caught up on a delayed cycle by firing back-to-back instead of skipping. Fixed by
  switching to a schedule that waits from when the previous cycle finished, so it can never
  build a backlog to burst through.
- A color-only `{animation:NAME}` (a gradient cycling hex stops over the same literal words —
  the most common animation shape) could freeze on its first frame forever in holograms
  specifically, even with the fixes above. The change-detection compared plain text, which a
  color-only change never affects, so it never saw a change to react to. Fixed.

---
