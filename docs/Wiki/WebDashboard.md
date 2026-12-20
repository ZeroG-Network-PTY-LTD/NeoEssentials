# Web Dashboard

> **Version:** 1.0.8 · **Config:** `config.json` → `webDashboard` section (`dashboard.json` in split-config mode). The dashboard's on/off switch is controlled by **both** `webDashboard.enabled` **and** `modules.webDashboardEnabled`. Either one set to `false` disables it.

---

## Overview

NeoEssentials runs an embedded HTTP server (plus a WebSocket server for live updates) exposing a
full REST API for server monitoring and administration. There are two ways to actually use
it, controlled by `webDashboard.mode`:

- **`"external"` (the shipped default)**: the mod serves only `/api/*`. A separately-hosted
  dashboard app (the `NeoEssentials-Dashboard` Laravel project) is the actual browser UI, talking
  to this API from outside. See [API System](APISystem) and [`docs/API.md`](../API.md) for the
  full REST/WebSocket reference it's built against.
- **`"internal"` / `"both"`**: the mod serves its **own** bundled dashboard UI directly from `/`,
  with no separate app to install. The internal UI covers the same ground as the external app:
  Overview, Players (with a full per-player control page), Economy, Warps, Kits, Holograms,
  Discord, dashboard account management, Backups, Commands, Logs, Permissions, a public no-login
  player-lookup page, and an account Settings page. See
  [Account Settings & Minecraft Account Linking](#account-settings--minecraft-account-linking)
  below. `"both"` is just an explicit alias for `"internal"`, useful when you deliberately run the
  built-in UI *and* point an external app at the same API at the same time.

The account system, permission model, and moderation/economy/etc. backing data described below
are shared by both dashboards. They're the same accounts and data either one authenticates
against and reads/writes through the API.

---

## Setup

1. Make sure `webDashboard.enabled` **and** `modules.webDashboardEnabled` are both `true`. Both default to `true`.
2. Configure `port` (default `8080`) and `websocketPort` (default `8081`).
3. Start the server, then run `/dashboard start`. `webDashboard.autoStart` ships `false`, so the
   API server doesn't come up on its own unless you set `autoStart: true`.
4. Create a credential for whatever's going to call the API:
   - **An external dashboard backend (recommended path):** create an API key in-game with
     `/apikey create <label> [role]` and give the printed token to that dashboard's server
     config. See [API System → Authentication](APISystem#authentication) for the full picture.
   - **A human dashboard account:** nothing to set up. A player with `neoessentials.dashboard.access`
     runs `/dashboard` in-game, and the account is made the first time they log in. See
     [Account Login](#account-login) below.
5. Point your external dashboard app at `http://<server-ip>:<port>/api/...` (`port` from step 2)
   using the API key or session token as a Bearer token.

---

## Account Login

Dashboard accounts are tied to your Minecraft account. There is no registration step and no
password to create. Anyone with `neoessentials.dashboard.access` gets an account automatically the
first time they log in.

**Log in from the game (recommended):**

1. Run `/dashboard` in chat. (`/dashboard link` and `/dashboard login` do the same.)
2. Click the link in the chat message. It opens the dashboard, already logged in.

The link works once and expires after 5 minutes. Do not share it. If the dashboard is off or not set up
yet, the chat says so.

[screenshot: chat showing the clickable "Click here to open the dashboard" line]

**Log in from the website:**

1. Open the dashboard login page and choose **Log in with Minecraft**.
2. Type your Minecraft name and press continue. The page shows a 4-letter code.
3. If you are online, the game shows: `Someone wants to log in to the dashboard as you. Code: K7QD`
   with **[Confirm]** and **[Deny]**. The chat line also shows the first two parts of the IP address
   that asked, so you can spot a request that is not yours.
4. Click **[Confirm]** only if the code matches the one on the website. The browser logs in. Click
   **[Deny]** if it was not you. Nobody is logged in.

[screenshot: website login page showing the match code]
[screenshot: in-game chat with the Confirm and Deny buttons]

Each request expires after 120 seconds. A new request for the same player replaces the older one.

**Password (optional):** a password is only for logging in while you are **not** in the game. Nobody is
asked to set one. To set, change or remove it, open **Settings → Password** on the dashboard. Passwords
must be at least 8 characters. Removing the password is blocked if the account has no Minecraft
login, because nothing else could log you in.

**Discord (optional):** if the server has Discord login turned on, the login page shows a Discord
option too. It is never required.

**Roles:** your role comes from your permissions each time you log in:

| Permission | Role |
|---|---|
| `neoessentials.dashboard.admin` | ADMIN |
| `neoessentials.dashboard.moderator` | MODERATOR |
| `neoessentials.dashboard.manage` | OPERATOR |
| (only `neoessentials.dashboard.access`) | VIEWER |

An admin can pin a role for an account in the dashboard's **Users** page. Pinned roles are not
changed by permissions. If you lose `neoessentials.dashboard.access`, you can no longer log in, and
open sessions end at their next request.

**Existing accounts:** accounts from older versions keep working. Their hand-set roles are kept as
pinned roles. Accounts made by the old in-game registration are linked to the player's Minecraft
account the first time they log in.

**`/dashboardregister` is gone.** It only shows a message that points to `/dashboard`. Remove it from
old notes and scripts. `/linkaccount` and `/dashboardlogin` are removed too. The `/apikey` commands are
not affected.

**Other ways to get dashboard access:**

1. **API key (for an external dashboard backend, not a human)**: `/apikey create <label>
   [role]` in-game, or `POST /api/apikeys` once a first key exists. Not a login account at all.
   See [API System](APISystem) and `docs/API.md`.
2. **Default admin account**: the first time the dashboard starts with no accounts at all, an
   `admin` account is auto-created with a **random** password. The password is printed once to the
   server console/log (`Password (shown once): ...`). There is no fixed default password. Check the
   boot log if you've lost it, or reset it via `POST /api/users/{id}/password` (admin session) if you
   still have another admin account. This account has no Minecraft login, so it keeps its password.
3. **Discord-linked login (optional)**: see [Discord Auth](#discord-auth-optional) below.
4. **Admin-created accounts**: an existing admin can create accounts directly via
   `POST /api/users/create` (or whatever user-management screen the external dashboard exposes
   for it), or push-sync one from the external dashboard's own user table with
   `POST /api/users/sync`. See `docs/API.md`.

### Login API (for dashboard developers)

The full endpoint list, bodies and answers are in `docs/API.md` under "Human login".

| Route | Method | Description |
|---|---|---|
| `/api/auth/options` | GET | `{"discordLogin"}`: whether to show the Discord button |
| `/api/auth/link/redeem` | POST | Body `{"token"}`. Redeems the one-time link from `/dashboard`. |
| `/api/auth/confirm/start` | POST | Body `{"minecraftName"}`. Returns `{requestId, matchCode, expiresIn}`. |
| `/api/auth/confirm/status?requestId=<id>` | GET | Returns `pending`, `denied` or `expired`. On `confirmed` it sets the `sessionId` cookie and returns the session. |
| `/api/auth/login` | POST | Username (or Minecraft name) and password login. Refused for accounts with no password. |
| `/api/auth/password` | POST / DELETE | Set, change or remove your password. Needs a session sent as `Authorization: Bearer` and a JSON body. |

### Discord Auth (Optional)

If a supported Discord companion mod (**Simple Discord Link**, **Mc2Discord**, or **DCIntegration**) is installed, players can link
their Discord account, and the dashboard can source their Discord identity and roles from it. The mod is fully
optional. Dashboard login works without it.

---

## Discord-Linked Dashboard Identity

NeoEssentials does **not** talk to Discord's API directly. There is no bot token, no OAuth2 code exchange, and no REST calls to
`discord.com`. All Discord communication is delegated entirely to whichever companion mod is installed
(Simple Discord Link, Mc2Discord, or DCIntegration). NeoEssentials only reads the account-link data that mod already has.

### How It Works

```
1. Player links their account in-game (via the companion mod's own linking command)
2. Browser: POST /api/auth/confirm/start  {"minecraftName": "<name>", "method": "discord"}
           -> shows the returned matchCode to the player
3. Player clicks [Confirm] in chat (or runs /dashboard confirm <id>)
4. Browser polls GET /api/auth/confirm/status?requestId=<id>
5. On confirmation, the mod:
     - looks up the linked Discord account (ChatIntegrationManager.findLinkedDiscordId)
     - checks the blacklist / whitelist roles
     - maps Discord roles to a dashboard role
     - gets or creates the dashboard user, then creates a session
```

When a player has several mapped Discord roles, the **highest** one is used.

There is no "Login with Discord" OAuth2 button. A player must first link their account in-game through
the companion mod's own linking flow.

### Companion mods

| Mod | Chat relay | Account link lookup | Notes |
|---|---|---|---|
| Simple Discord Link (SDLink) | ✅ | ✅ | Real compile-time API (`com.hypherionmc.sdlink.api.*`), also requires CraterLib |
| Mc2Discord | ✅ | ✅ | Real compile-time API (`fr.denisd3d.mc2discord.core.*`) |
| DCIntegration | (self-relays) | ✅ | Real compile-time API (`de.erdbeerbaerlp.dcintegration.common.*`). Relays chat/join/leave/commands to Discord on its own via mixins. NeoEssentials doesn't push those events to it, only reads account links. |
| DiscordSRV | ❌ | ❌ | Not supported. It's a Bukkit/Paper plugin and cannot run on a NeoForge server. |

Detection is purely runtime (`ModList.isLoaded(...)`). None of these mods is a hard dependency, and NeoEssentials works
fine standalone if none of them is installed.

### Config (`discord_auth.json`)

Located at `config/neoessentials/discord_auth.json`. Auto-generated on first start. Changes apply after `/neoe reload`.

| Key | Type | Default | Description |
|---|---|---|---|
| `enabled` | boolean | `false` | Enable Discord-linked dashboard identity/login. The shipped file sets it to `false`. |
| `requireLinkedAccount` | boolean | `true` | Require the player's Minecraft account to actually be linked to Discord |
| `allowAutoRegistration` | boolean | `true` | Auto-create a dashboard account on first Discord-linked login |
| `defaultRole` | string | `"VIEWER"` | Dashboard role given when no Discord role is mapped. One of `ADMIN`, `OPERATOR`, `MODERATOR`, `VIEWER`. |
| `roleMapping` | object | (example IDs in shipped file) | Discord role ID → dashboard role. See below. |
| `whitelistedRoles` | array of strings | `[]` | Only Discord users holding one of these role IDs can log in. Empty means everyone. |
| `blacklistedUsers` | array of strings | `[]` | Discord user IDs that are always denied |
| `sessionDuration` | integer (ms) | `86400000` | Session length, in milliseconds (24 hours by default) |
| `permissionSync.enabled` | boolean | `true` | Sync Minecraft permissions from Discord roles. Works with LuckPerms or the built-in permission system. |
| `permissionSync.syncOnJoin` | boolean | `true` | Sync permissions when a player joins |
| `permissionSync.permissionMappings` | object | (example IDs in shipped file) | Discord role ID → list of Minecraft permission nodes. A player gets the permissions from all of their Discord roles combined. |

#### Role mapping

Discord role IDs (not names) are mapped to dashboard roles. Enable **Developer Mode** in Discord Settings → Advanced, then right-click a role → **Copy ID**.

```json
"roleMapping": {
  "123456789012345678": "ADMIN",
  "234567890123456789": "MODERATOR",
  "345678901234567890": "VIEWER"
}
```

#### Whitelist / Blacklist

```json
"whitelistedRoles":  ["123456789012345678"],   // only these role IDs can log in (empty = everyone)
"blacklistedUsers":  ["987654321098765432"]    // these Discord user IDs are always denied
```

### Without a Discord companion mod

If none of SDLink, Mc2Discord, or DCIntegration is installed or ready, `GET /api/auth/discord-status` reports `linkAdapterAvailable: false`, and Discord-linked login can't complete. Minecraft login and
username/password login are unaffected.

### Troubleshooting

| Symptom | Likely Cause |
|---|---|
| `GET /api/auth/discord-status` reports `linkAdapterAvailable: false` | No supported companion mod is installed, or its bot connection isn't ready yet |
| Discord login is missing on the login page | Discord login is off, or `GET /api/auth/options` returns `discordLogin: false` |
| "No Discord account linked" error | Player hasn't linked their account in-game via the companion mod's own command |
| Login rejected for a role reason | The user doesn't hold one of the `whitelistedRoles` IDs, or the role mapping gives no usable role |

---

## Config (`config.json` → `webDashboard`)

| Key | Type | Default | Description |
|---|---|---|---|
| `enabled` | boolean | `true` | Enable the dashboard system |
| `autoStart` | boolean | `false` | Start dashboard on server boot. If `false` (the shipped default), start it manually with `/dashboard start` |
| `port` | integer | `8080` | HTTP port |
| `websocketPort` | integer | `8081` | WebSocket port for live updates |
| `bindAddress` | string | `"0.0.0.0"` | IP to bind (use `127.0.0.1` for local-only) |
| `mode` | string | `"external"` | `"external"` serves only `/api/*` (shipped default, for use with the separate `NeoEssentials-Dashboard` app). `"internal"` or `"both"` also serve the mod's own bundled dashboard UI at `/`. See [Dashboard Connectivity](DashboardConnectivity). |
| `publicUrl` | string | `""` | Public base URL of the mod's own bundled dashboard, for example `https://mc.example.com`. Used for in-chat profile links when no external dashboard is paired. |
| `customProfileUrlTemplate` | string | `""` | Overrides where the in-chat profile link points. Supports `{player}` and `{uuid}`. See [In-Chat "View Profile" Link](#in-chat-view-profile-link). |
| `securitySettings.requireAuthentication` | boolean | `true` | Require a Bearer token (session or API key) on dashboard API endpoints |
| `securitySettings.enableRateLimiting` | boolean | `true` | Enable per-IP rate limiting on the dashboard API |
| `securitySettings.maxRequestsPerMinute` | integer | `60` | Max API requests per IP per minute when rate limiting is enabled |
| `securitySettings.publicModerationLookupEnabled` | boolean | `true` | Enable the no-login `/api/public/moderation/*` routes (see below) |
| `externalDashboard.url` / `externalDashboard.token` | string | `""` | Written automatically by `/dashboard pair`. Don't edit these by hand. The token is stored encrypted at rest. `/dashboard unpair` clears them. |
| `roleSync.enabled` | boolean | `false` | Opt-in: automatically sync a linked player's dashboard role from their real in-game permission. See [Dashboard Security](#dashboard-security) below. |
| `roleSync.intervalSeconds` | integer | `300` | How often the periodic reconciliation sweep runs, in addition to an immediate check on join |
| `roleSync.adminPermission` | string | `"neoessentials.admin.dashboard"` | A player with this permission node is granted the dashboard `ADMIN` role. Empty means not checked. |
| `roleSync.adminGroup` | string | `"admin"` | A player in this permission group is granted the dashboard `ADMIN` role (checked in addition to, i.e. OR'd with, `adminPermission`). Empty means not checked. |

The dashboard's on/off switch is split across two keys that both have to allow it:
`webDashboard.enabled` (this section) **and** `modules.webDashboardEnabled` (the mod-wide
`modules` block at the top of `config.json`, alongside `economyEnabled`/`chatEnabled`/etc.).
Either one set to `false` disables the whole dashboard.

> The `apiSettings`, `uiSettings`, `loggingSettings`, `enableCORS`, and `maxThreads` keys from
> earlier documentation do not exist in the current codebase. The dashboard's security-related
> settings live entirely under `securitySettings`, and there is no config option to disable REST
> endpoints or config editing independently.

---

## What the Dashboard Can Do

Both the internal (bundled) and external (Laravel) dashboards are built against the same REST API.
They cover Overview (`/api/stats` + `/api/server`), Players with a full per-player control page
(`/api/player` + `/api/moderation`), Economy, Warps, Kits, Holograms, Discord, dashboard account
management (`/api/users`), Backups, Commands/console (`/api/commands`), Logs (`/api/logging`),
Permissions (`/api/permissions`), and a public no-login player-lookup page.
Full endpoint detail is in [API System](APISystem) and `docs/API.md`.

### Account Settings & Minecraft Account Linking

Both dashboards have an account Settings/Profile page covering:

- **Password (optional)**: set, change or remove it under Settings → Password. It is only needed to
  log in while you are not in game. The built-in UI and the Laravel dashboard both use the mod for this.
- **Minecraft account**: there is nothing to link. Your dashboard account is tied to your Minecraft
  account from the first login, so `/linkaccount` and its unlink/status routes are gone.
- **Discord status**: read-only on the internal dashboard (resolved via whichever Discord
  companion mod is installed, see [above](#discord-linked-dashboard-identity)). The external
  dashboard keeps its own full "Connect Discord" flow. A browser-initiated Discord OAuth2 flow
  for the internal dashboard is a planned follow-up and not built yet. The mod deliberately doesn't
  perform Discord OAuth2 itself (see `DiscordAuthProvider`'s own doc comment).
- Once linked, the sidebar's user avatar on both dashboards shows your actual Minecraft skin
  instead of a generic icon.

### Dashboard Security

- `/apikey create` prints the generated token as a click-to-copy chat component, so you don't have to retype it. The token is shown only once.
- The paired dashboard token (`webDashboard.externalDashboard.token`) is encrypted at rest in `config.json` (AES-256-GCM). Existing plaintext values are migrated transparently the next time they're read. No action is needed.
- Optional, off by default: `webDashboard.roleSync` automatically grants a linked
  player's dashboard account the `ADMIN` role the moment they have a configured in-game permission
  node or belong to a configured permission group, and revokes it again the moment they don't.
  It runs an immediate check on join plus a periodic sweep, so it also catches permission changes made
  outside the mod entirely (for example, a direct LuckPerms edit). It never touches a role that was set
  manually. It only ever adjusts a role it granted itself.

---

## Moderation API

The dashboard's moderation endpoints are backed directly by the same manager classes that power the in-game `/ban`, `/mute`, `/kick`, `/warn`, `/note`, and `/report` commands (see [Moderation System](ModerationSystem)). There is no separate dashboard-only ban store, so actions taken here actually enforce in-game and vice versa. The dashboard's own accounts (`dashboard_users`, `dashboard_registrations`) are persisted through the same pluggable backend. See [Storage Backend](Storage).

| Route | Method | Description |
|---|---|---|
| `/api/moderation/overview` | GET | Summary counts across all moderation categories |
| `/api/moderation/bans/active`, `/bans`, `/bans/{uuid}` | GET | Active bans / all bans / a player's ban history |
| `/api/moderation/ban` | POST | Issue a ban |
| `/api/moderation/ban/{uuid}` | DELETE | Unban a player |
| `/api/moderation/ipbans/active`, `/ipbans` | GET | Active IP bans / all IP ban history (admin only) |
| `/api/moderation/ipban` | POST | Issue an IP ban |
| `/api/moderation/ipban/{ip}` | DELETE | Unban an IP |
| `/api/moderation/mutes/active`, `/mutes`, `/mutes/{name}` | GET | Active mutes / all mutes / a player's mute history |
| `/api/moderation/mute` | POST | Issue a mute |
| `/api/moderation/mute/{name}` | DELETE | Unmute a player |
| `/api/moderation/ipmutes` | GET | All active IP mutes (admin only) |
| `/api/moderation/ipmute` | POST | Issue an IP mute |
| `/api/moderation/ipmute/{ip}` | DELETE | Remove an IP mute |
| `/api/moderation/kicks`, `/kicks/{name}` | GET | Kick history (all / one player) |
| `/api/moderation/warns`, `/warns/{name}` | GET | Warnings (all / one player) |
| `/api/moderation/warn/{id}` | DELETE | Remove a warning |
| `/api/moderation/notes/{name}` | GET | A player's staff notes |
| `/api/moderation/note` | POST | Add a staff note |
| `/api/moderation/note/{id}` | DELETE | Remove a staff note |
| `/api/moderation/report` | POST | File a report against a player. Any authenticated user can do this, matching the in-game `/report` command. |
| `/api/moderation/reports`, `/reports/all`, `/reports/{id}`, `/reports/player/{name}` | GET | Pending reports / all reports / one report / reports filed against one player (admin only) |
| `/api/moderation/reports/{id}/review` | POST | Accept or dismiss a report (admin only) |
| `/api/moderation/freeze/list` | GET | Currently-frozen players |
| `/api/moderation/freeze/{name}` | GET | Freeze status for one player |
| `/api/moderation/freeze` | POST | Freeze a player |
| `/api/moderation/freeze/{name}` | DELETE | Unfreeze a player |
| `/api/moderation/vanish/list` | GET | Currently-vanished players |
| `/api/moderation/vanish/{name}` | GET | Vanish status for one player |
| `/api/moderation/vanish` | POST | Vanish/unvanish a player |
| `/api/moderation/vanish/{name}` | DELETE | Force a player visible |
| `/api/moderation/jails` | GET | Names of the configured jail cells |
| `/api/moderation/jail/{name}` | GET | Whether one player is jailed, and their jail entry |
| `/api/moderation/jail` | POST | Jail a player |
| `/api/moderation/jail/{name}` | DELETE | Release a player |
| `/api/moderation/jail-locations` | GET | Full definitions of the configured jail cells (admin only) |
| `/api/moderation/jail-location` | POST | Define a jail cell location from typed-in coordinates (admin only) |
| `/api/moderation/jail-location/{name}` | DELETE | Remove a jail cell location (admin only) |

Access rules: all routes above require the standard dashboard Bearer-token authentication (session or API key). Every POST and DELETE route requires the **ADMIN** role, with one exception: `POST /api/moderation/report`, which any authenticated user can use. Some GET routes are also ADMIN-only: reports, IP bans, IP mutes, staff notes, and the jail-location definitions. A MODERATOR-role credential can read most player data but can't act on it.

### Public Moderation Lookup (no login required)

A separate, unauthenticated set of routes, matching the public punishment-lookup page that ban-management plugins offer. Anyone can look up a player's punishment history without an account:

| Route | Method | Description |
|---|---|---|
| `/api/public/moderation/lookup/{name}` | GET | Bans, mutes, kicks, and warns for one player, by name |
| `/api/public/moderation/recent` | GET | Recent active bans + mutes across all players, newest first |
| `/api/public/moderation/ip-bans` | GET | Active IP bans, with the IP address redacted |
| `/api/public/moderation/ip-mutes` | GET | Active IP mutes, with the IP address redacted |

These routes deliberately **never** expose staff notes or player reports (notes and reports contain staff commentary and a reporter's identity). The IP routes show only that an address is banned or muted, never the address itself. They are still CORS/rate-limited the
same as every other dashboard route, just without the Bearer-token check. They're gated by
`webDashboard.securitySettings.publicModerationLookupEnabled` (default `true`). Set it to `false`
to disable public lookup entirely. The routes then return 404.

### In-Chat "View Profile" Link

Player names in chat show a small clickable `↗` icon that opens that player's public lookup
page in a browser. The link target is chosen in this order:

1. `webDashboard.customProfileUrlTemplate`, if set. It points at your own site.
2. The paired external (Laravel) dashboard, if you've run `/dashboard pair`.
3. The mod's own bundled UI, via `webDashboard.publicUrl`, if set.

If you have your own website instead (a stats page, forum profile, custom fan site), set
`webDashboard.customProfileUrlTemplate` to point the link there:

```json
"customProfileUrlTemplate": "https://myserver.com/players/{player}"
```

Supports `{player}` (URL-encoded username) and `{uuid}` placeholders. Leave it empty (the default)
to keep using one of the two dashboards.

---

## Commands

`/dashboard` with no subcommand, `/dashboard link` and `/dashboard login` need
`neoessentials.dashboard.access`. The admin subcommands (`start`, `stop`, `restart`, `status`, `url`)
need the admin permission (`neoessentials.admin.dashboard`). `pair` and `unpair` need it **in addition to**
`neoessentials.dashboard.pair` listed below.

| Command | Permission | Description |
|---|---|---|
| `/dashboard` | `neoessentials.dashboard.access` | Get a one-time login link for the dashboard (valid 5 minutes, single use). Admins: see the subcommands below. |
| `/dashboard link` | `neoessentials.dashboard.access` | Same as `/dashboard` |
| `/dashboard login` | `neoessentials.dashboard.access` | Same as `/dashboard` |
| `/dashboard start` | `neoessentials.admin.dashboard` | Start the API server if stopped |
| `/dashboard stop` | `neoessentials.admin.dashboard` | Stop the API server |
| `/dashboard restart` | `neoessentials.admin.dashboard` | Restart the API server |
| `/dashboard status` | `neoessentials.admin.dashboard` | Show the API server's status |
| `/dashboard url` | `neoessentials.admin.dashboard` | Show the API base URL |
| `/dashboard pair "<dashboardUrl>" <code>` | `neoessentials.dashboard.pair` | Complete the pairing handshake with an external dashboard. See [API System → Pairing](APISystem#pairing). |
| `/dashboard unpair` | `neoessentials.dashboard.pair` | Clear the paired connection and revoke its API key |
| `/dashboardregister` | none | Removed. Only shows "Dashboard accounts are made automatically now. Use /dashboard". Remove in the next version. |
| `/apikey create <label> [role]` | `neoessentials.dashboard.apikeys` | Create an API key for an external dashboard backend. Prints the token once, as a click-to-copy chat component. Default role is `ADMIN`. |
| `/apikey list` | `neoessentials.dashboard.apikeys` | List keys (label/role/enabled/last-used, never the secret) |
| `/apikey revoke <id>` | `neoessentials.dashboard.apikeys` | Revoke a key immediately |

The Confirm and Deny buttons in the login chat message run `/dashboard confirm <id>` and
`/dashboard deny <id>`. They are hidden from help and tab completion, and only the player the request is
for can use them.

`/apikey` is a **separate** command tree from `/dashboard`. See
[API System → Authentication](APISystem#authentication) for the full picture of what these
keys are for and how they differ from a human dashboard account.

---

## Permissions

| Node | Default | Description |
|---|---|---|
| `neoessentials.dashboard.access` | 🔒 | Log in to the dashboard with `/dashboard`. The account is made on first login. |
| `neoessentials.dashboard.view` | 🔒 | View dashboard (read-only) |
| `neoessentials.dashboard.manage` | 🔒 | Dashboard role OPERATOR at login (checked at every login) |
| `neoessentials.dashboard.moderator` | 🔒 | Dashboard role MODERATOR at login |
| `neoessentials.dashboard.admin` | 🔒 | Dashboard role ADMIN at login |
| `neoessentials.admin.dashboard` | 🔒 | Start/stop/manage the API server (`/dashboard`) |
| `neoessentials.dashboard.apikeys` | 🔒 | Create/list/revoke API keys for external dashboard integrations (`/apikey`) |
| `neoessentials.dashboard.pair` | 🔒 | Pair/unpair this server with an external dashboard (`/dashboard pair`, `/dashboard unpair`) |

> Only `neoessentials.dashboard.apikeys` and `neoessentials.dashboard.pair` are registered in
> `PermissionRegistry`. The other dashboard nodes above are checked ad hoc in code, so grant
> them explicitly to non-OP groups rather than relying on a documented default.
>
> As of build.16, `/help <command>` shows each command's **real** permission node (this table
> included) instead of guessing `neoessentials.<commandname>`. That guess used to be wrong for
> `/apikey` specifically (it showed `neoessentials.apikey` instead of the real
> `neoessentials.dashboard.apikeys`), and for roughly 160 other commands mod-wide.

---

*Back to [Wiki Home](Home)*
