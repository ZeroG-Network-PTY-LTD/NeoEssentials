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
   - **A human dashboard account:** register in-game via `/dashboardregister start` then
     `/dashboardregister complete <username>` (or `/dashboardregister discord` if a supported
     Discord companion mod is linked). You can also use one of the other paths below. The temp
     password is generated server-side and shown only to the registering player. It is never
     passed as a command argument, so it never ends up in the server console log.
5. Point your external dashboard app at `http://<server-ip>:<port>/api/...` (`port` from step 2)
   using the API key or session token as a Bearer token.

---

## Account Registration

Players register their dashboard account **in-game**, via the separate `/dashboardregister`
command (not a subcommand of `/dashboard`). Password logins don't require the player to be online.

```
/dashboardregister start
/dashboardregister complete <username>
```

The server generates a temporary password and shows it only to the registering player. It's
never a command argument, so it can't leak into the console log.

If this server is paired with an external dashboard (see `/dashboard pair` under
[Commands](#commands) below), `/dashboardregister` and `/dashboardregister start` instead point
the player at that dashboard's own website `/register` page and skip this in-game token flow.

Or, if a supported Discord companion mod (Simple Discord Link, Mc2Discord, or DCIntegration) is installed and the player has linked their Discord account:

```
/dashboardregister discord
```

Requires permission `neoessentials.dashboard.access`. Registration tokens from `start` expire
after 5 minutes. Passwords you set must be at least 8 characters. Run `/dashboardregister status` to
check your current registration state.

**Other ways to get dashboard access:**

1. **API key (for an external dashboard backend, not a human)**: `/apikey create <label>
   [role]` in-game, or `POST /api/apikeys` once a first key exists. Not a login account at all.
   See [API System](APISystem) and `docs/API.md`.
2. **Default admin account**: the first time the dashboard starts with no accounts at all, an
   `admin` account is auto-created with a **random** temporary password. The password is printed
   once to the server console/log (`Temporary password: ...`), and the account is flagged to
   require a password change on first login. There is no fixed default password. Check the boot
   log if you've lost it, or reset it via `POST /api/users/{id}/password` (admin session) if you
   still have another admin account.
3. **In-game confirmation login (no password, works for any dashboard account)**: the login page asks the server for a short code for a claimed username. You then run `/dashboardlogin <code>` in-game to prove you control that Minecraft account. The browser polls until the login is confirmed.
   - The code is 8 characters and expires after 5 minutes.
   - `/dashboardlogin` has no permission node, so every player can use it.
   - For a Minecraft-account login, the player needs the `neoessentials.dashboard.access` permission. The role is derived from your dashboard permission nodes (`neoessentials.dashboard.admin`, `neoessentials.dashboard.moderator`, and `neoessentials.dashboard.access`).
   - The browser only gets a session after the in-game confirmation. A username typed into the login page is never trusted on its own.
   - The same flow is used for Discord-linked logins (see below), with `method` set to `discord`.
4. **Discord-linked login (optional, self-service)**: see [Discord Auth](#discord-auth-optional) below. Requires `allowAutoRegistration: true` (the default) to create an account on first use.
5. **Admin-created accounts**: an existing admin can create accounts directly via
   `POST /api/users/create` (or whatever user-management screen the external dashboard exposes
   for it), or push-sync one from the external dashboard's own user table with
   `POST /api/users/sync`. See `docs/API.md`.

### Login API (for dashboard developers)

| Route | Method | Description |
|---|---|---|
| `/api/auth/login` | POST | Username and password login |
| `/api/auth/login-request` | POST | Body `{"username": "<claimed>", "method": "minecraft"}`, or `"method": "discord"` for a Discord-linked login. Returns a `code` and `requestId`. |
| `/api/auth/login-request/status?requestId=<id>` | GET | Returns `pending`, `expired`, or `completed`. On `completed` it sets a `sessionId` cookie (24 hours) and returns the session. |

### Discord Auth (Optional)

If a supported Discord companion mod (**Simple Discord Link**, **Mc2Discord**, or **DCIntegration**) is installed, players can link
their Discord account, and the dashboard can source their Discord identity and roles from it. The mod is fully
optional. Standalone account registration works without it.

---

## Discord-Linked Dashboard Identity

NeoEssentials does **not** talk to Discord's API directly. There is no bot token, no OAuth2 code exchange, and no REST calls to
`discord.com`. All Discord communication is delegated entirely to whichever companion mod is installed
(Simple Discord Link, Mc2Discord, or DCIntegration). NeoEssentials only reads the account-link data that mod already has.

### How It Works

```
1. Player links their account in-game (via the companion mod's own linking command)
2. Browser: POST /api/auth/login-request  {"username": "<name>", "method": "discord"}
           -> shows the returned code to the player
3. Player runs /dashboardlogin <code> in-game
4. Browser polls GET /api/auth/login-request/status?requestId=<id>
5. On confirmation, the mod:
     - looks up the linked Discord account (ChatIntegrationManager.findLinkedDiscordId)
     - checks the blacklist / whitelist roles
     - maps Discord roles to a dashboard role
     - gets or creates the dashboard user, then creates a session
```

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
| `roleHierarchy` | object | (example IDs in shipped file) | Discord role ID → list of dashboard roles that ID grants (for multi-role users) |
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

If none of SDLink, Mc2Discord, or DCIntegration is installed or ready, `GET /api/auth/discord/status` reports `linkAdapterAvailable: false`, and Discord-linked login can't complete. Standalone username/password login
is unaffected.

### Troubleshooting

| Symptom | Likely Cause |
|---|---|
| `GET /api/auth/discord/status` reports `linkAdapterAvailable: false` | No supported companion mod is installed, or its bot connection isn't ready yet |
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
| `tunnel.enabled` | boolean | `false` | Opt-in: have the mod launch and manage a Cloudflare Tunnel connector for the internal dashboard. See [Cloudflare Tunnel](#cloudflare-tunnel-internal-dashboard) below. |
| `tunnel.cloudflaredPath` | string | `"cloudflared"` | Path to the `cloudflared` executable, resolved against the server process's own `PATH` if not absolute |
| `tunnel.token` | string | `""` | The tunnel's token from Cloudflare's Zero Trust dashboard. Stored encrypted at rest, same as `externalDashboard.token`. Set it with `/dashboard tunnel enable <token>`, not by hand. |

The dashboard's on/off switch is split across two keys that both have to allow it:
`webDashboard.enabled` (this section) **and** `modules.webDashboardEnabled` (the mod-wide
`modules` block at the top of `config.json`, alongside `economyEnabled`/`chatEnabled`/etc.).
Either one set to `false` disables the whole dashboard.

> The `apiSettings`, `uiSettings`, `loggingSettings`, `enableCORS`, and `maxThreads` keys from
> earlier documentation do not exist in the current codebase. The dashboard's security-related
> settings live entirely under `securitySettings`, and there is no config option to disable REST
> endpoints or config editing independently.

---

## Cloudflare Tunnel (Internal Dashboard)

The mod can launch and supervise a [Cloudflare Tunnel](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/)
connector (`cloudflared`) for the **internal** bundled dashboard (`mode: "internal"`/`"both"`),
so it's reachable at a public hostname without port-forwarding.

**This does not download or install `cloudflared`.** You install the binary yourself (same as
you would for any other Cloudflare Tunnel deployment) and point the mod at it.

Setup:
1. Install `cloudflared` on the machine running the server, and create a tunnel on the
   [Cloudflare Zero Trust dashboard](https://one.dash.cloudflare.com/) (Networks → Tunnels),
   copying its token.
2. Add a public-hostname rule on that tunnel pointing at this server's internal dashboard,
   for example `http://localhost:<webDashboard.port>`.
3. Run `/dashboard tunnel enable <token>`. This stores the token (encrypted at rest) and
   immediately starts the connector. `/dashboard tunnel status` shows whether it's
   enabled/running/configured. `/dashboard tunnel disable` stops it and turns the feature off.

The connector starts automatically whenever the dashboard itself starts (auto-start on boot,
manual `/dashboard start`) if `webDashboard.tunnel.enabled` is `true`. It stops whenever the
dashboard stops, including server shutdown.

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

- **Change password**: same on both dashboards.
- **Link a Minecraft account**: the Settings page generates a short one-time code, and you type
  `/linkaccount <code>` in-game to confirm ownership. This works without needing Discord. It works for any dashboard account regardless
  of how it was created (self-registered, admin-created, or via `/dashboardregister`). Self-service
  unlink is also available. See `docs/API.md`'s `/api/auth/link-minecraft/*` routes.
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

Access rules: all routes above require the standard dashboard Bearer-token authentication (session or API key). Every POST and DELETE route requires the **ADMIN** role, with one exception: `POST /api/moderation/report`, which any authenticated user can use. Some GET routes are also ADMIN-only: reports, IP bans, IP mutes, and the jail-location definitions. A MODERATOR-role credential can read most player data but can't act on it.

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

All `/dashboard` subcommands (including the bare `/dashboard`) require `neoessentials.admin.dashboard`.
This is checked on the `dashboard` literal itself, so `pair`/`unpair` need it **in addition to**
`neoessentials.dashboard.pair` listed below. Account registration is a **separate** command tree, `/dashboardregister`,
gated by `neoessentials.dashboard.access`.

| Command | Permission | Description |
|---|---|---|
| `/dashboard` | `neoessentials.admin.dashboard` | Show the REST API + WebSocket server's status |
| `/dashboard start` | `neoessentials.admin.dashboard` | Start the API server if stopped |
| `/dashboard stop` | `neoessentials.admin.dashboard` | Stop the API server |
| `/dashboard restart` | `neoessentials.admin.dashboard` | Restart the API server |
| `/dashboard status` | `neoessentials.admin.dashboard` | Show the API server's status |
| `/dashboard url` | `neoessentials.admin.dashboard` | Show the API base URL |
| `/dashboard pair "<dashboardUrl>" <code>` | `neoessentials.dashboard.pair` | Complete the pairing handshake with an external dashboard. See [API System → Pairing](APISystem#pairing). |
| `/dashboard unpair` | `neoessentials.dashboard.pair` | Clear the paired connection and revoke its API key |
| `/dashboard tunnel status` | `neoessentials.admin.dashboard` | Show whether the mod-managed Cloudflare Tunnel is enabled/running/configured |
| `/dashboard tunnel enable <token>` | `neoessentials.admin.dashboard` | Store a Cloudflare Tunnel token and launch `cloudflared` to expose the internal dashboard publicly |
| `/dashboard tunnel disable` | `neoessentials.admin.dashboard` | Stop the connector and turn the feature back off |
| `/dashboardregister` | `neoessentials.dashboard.access` | Show registration help |
| `/dashboardregister start` | `neoessentials.dashboard.access` | Begin manual registration (issues a 5-minute token) |
| `/dashboardregister complete <username>` | `neoessentials.dashboard.access` | Finish manual registration. The temp password is generated server-side and shown to the player, not passed as an argument. |
| `/dashboardregister discord` | `neoessentials.dashboard.access` | Register instantly using a linked Discord account (via SDLink, Mc2Discord, or DCIntegration) |
| `/dashboardregister status` | `neoessentials.dashboard.access` | Check your registration status |
| `/dashboardlogin <code>` | none (open to everyone) | Confirm a dashboard login that was started on the login page, using the code shown there |
| `/apikey create <label> [role]` | `neoessentials.dashboard.apikeys` | Create an API key for an external dashboard backend. Prints the token once, as a click-to-copy chat component. Default role is `ADMIN`. |
| `/apikey list` | `neoessentials.dashboard.apikeys` | List keys (label/role/enabled/last-used, never the secret) |
| `/apikey revoke <id>` | `neoessentials.dashboard.apikeys` | Revoke a key immediately |
| `/linkaccount <code>` | none (open to everyone) | Finish linking your Minecraft account to a dashboard account, using the code shown on that account's Settings page |

`/apikey` is a **separate** command tree from `/dashboard`/`/dashboardregister`. See
[API System → Authentication](APISystem#authentication) for the full picture of what these
keys are for and how they differ from a human dashboard account. `/linkaccount` is the reverse
direction of `/dashboardregister`. It links an MC account to an *existing* dashboard account
(started from the dashboard's own Settings page), rather than creating a brand-new dashboard
account starting from an in-game player.

---

## Permissions

| Node | Default | Description |
|---|---|---|
| `neoessentials.dashboard.access` | 🔒 | Register an account and log in to the dashboard (`/dashboardregister`) |
| `neoessentials.dashboard.view` | 🔒 | View dashboard (read-only) |
| `neoessentials.dashboard.manage` | 🔒 | Access console and management tools |
| `neoessentials.dashboard.moderator` | 🔒 | Moderator-level dashboard access |
| `neoessentials.dashboard.admin` | 🔒 | Full admin dashboard access |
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
