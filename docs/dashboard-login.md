# Dashboard login: design

Status: agreed with the owner on 2026-12-20. Built first on `experimental/economy-rewrite` (mod and
built-in dashboard) and on a local branch of `NeoEssentials-Dashboard` (Laravel), tested on the test
server, then taken to the live branches.

## What the owner decided

- One command. The game proves who you are. No registration step.
- Passwords are optional: only for logging in while not in game. Nobody is ever forced to set one.
- The Laravel dashboard uses the same flow. Its email sign-up and the forced Minecraft and Discord
  linking go away.
- Anyone with `neoessentials.dashboard.access` gets an account automatically the first time, with a
  role from their permissions.

## How a player logs in

1. **From the game:** `/dashboard`. The chat shows a clickable link, valid for 5 minutes and usable
   once. Clicking it opens the dashboard logged in. The first time, the account is made.
2. **From the website:** enter your Minecraft name. If you are online, the game shows
   `Someone wants to log in to the dashboard as you. Code: K7QD  [Confirm] [Deny]`, and the browser
   shows the same code. Click Confirm and the browser logs in. Nothing to type.
3. **Password (optional):** set one in Settings, then log in with your Minecraft name and password
   while not in game.
4. **Discord (optional):** stays as an extra way to log in when the server has it turned on. Never
   required.

## Removed

- `/dashboardregister` (all subcommands), `/linkaccount`, `/dashboardlogin`. `/dashboardregister`
  stays for one version as a stub that only says "Use /dashboard".
- Temporary passwords, the `start` token, the "change your password on first login" promise.
- Endpoints: `/api/auth/login-request`, `/api/auth/login-request/status`,
  `/api/auth/link-minecraft/start|status`, `/api/auth/unlink-minecraft`.
- The separate `dashboard_registrations` record as a source of truth (read once to migrate).
- Laravel: `/register`, the `EnsureAccountLinked` gate, the Profile "Link Minecraft" code flow.

## Accounts (mod)

- One store: `dashboard_users`. An account belongs to a Minecraft UUID (`mcUuid`, `mcUsername`).
- First login by link or confirm, in this order:
  1. an account with this `mcUuid`;
  2. else an old `dashboard_registrations` record for the UUID: take that account and set its `mcUuid`
     (migration of existing accounts);
  3. else a new account, username = the Minecraft name. If that username belongs to an account with
     a different or no `mcUuid`, use `name_2`, `name_3`, and so on.
- New accounts have no password (`hasPassword: false`); password login is refused for them with
  "log in with Minecraft, or set a password in Settings first".
- **Access:** every login (link, confirm, password, Discord) needs `neoessentials.dashboard.access`
  for that UUID at that moment (PermissionAPI works for offline UUIDs too). Losing the permission
  ends the ability to log in; existing sessions end at their next request.
- **Role:** from permissions at every login: `neoessentials.dashboard.admin` → ADMIN,
  `.moderator` → MODERATOR, `.manage` → OPERATOR, otherwise VIEWER. An admin can pin a role in the
  Users page (`roleSource: "manual"`); pinned roles are not recomputed. The default `admin` account
  (no `mcUuid`) keeps working with its password.
- `mcUsername` is updated at every Minecraft login (name changes).
- Authorization always follows the account as it is now: a changed role applies to open sessions at
  their next request, and a disabled account (or one whose player lost access) ends its sessions.
- Upgrading: accounts saved before `roleSource` existed are treated as `manual` (their role was
  chosen by an admin or the old code) and this is saved once. Accounts the old Minecraft auto-login
  made (email `<uuid>@minecraft`) get their `mcUuid` from that email and keep following permissions.
  Old Discord accounts (`<discordId>@discord.link`) are taken over by the player whose Minecraft
  account is linked to exactly that Discord id. Such placeholder-email accounts count as having no
  password, except when an admin had issued a temporary password for them.

## In-game commands

| Command | Who | What |
|---|---|---|
| `/dashboard` | `neoessentials.dashboard.access` | Clickable login link (5 min, one use). Tells the player not to share it. If the dashboard is off or not set up, says so. |
| `/dashboard confirm <id>`, `/dashboard deny <id>` | the player the request is for | Run by clicking [Confirm]/[Deny]. Not shown in help or suggestions. |
| `/dashboard start\|stop\|restart\|status\|url\|pair\|unpair` | unchanged admin permissions | Unchanged. |

The link points at:
- paired external dashboard: `<externalDashboard.url>/login/minecraft?token=<token>`;
- otherwise the built-in UI: `<publicUrl or http://<bindAddress>:<port>>/login/link?token=<token>`;
- `mode: external` and not paired: no link, "The dashboard is not set up yet; ask an admin."

## API (mod, JSON over the existing dashboard API port)

Two kinds of caller:
- **Browser** of the built-in UI: gets a session (`sessionId` in the body and the `sessionId` cookie,
  as `/api/auth/login` does now).
- **Server** (the paired Laravel app, `Authorization: Bearer <API key>` as today): gets the player's
  identity instead of a session, and signs the user in on its own side.

`identity` = `{ "username", "mcUuid", "mcUsername", "role", "hasPassword" }`.

| Method & path | Body / query | Answer |
|---|---|---|
| POST `/api/auth/link/redeem` | `{ "token" }` | Browser: `{ sessionId, user: identity }` + cookie. Server: `{ identity }`. Errors: 400 `invalid_or_expired`, 403 `no_access`. Token is single use. |
| POST `/api/auth/confirm/start` | `{ "minecraftName" }` | `{ requestId, matchCode, expiresIn }` (120 s). 404 `not_online` if that player is not on the server. 429 when rate-limited. |
| GET `/api/auth/confirm/status` | `?requestId=` | `{ status: "pending" \| "denied" \| "expired" }`, or on `confirmed` the same body as `link/redeem` (browser: session + cookie; server: identity). The confirmed answer is given once; later calls say `expired`. |
| POST `/api/auth/login` | `{ username, password }` | Unchanged shape. `username` may be the Minecraft name. Refused for accounts without a password, and without dashboard access. |
| POST `/api/auth/password` | session; `{ currentPassword?, newPassword }` | Sets or changes the password. `currentPassword` is required only when the account already has one. Min 8 characters. Answers `{ identity }`. The session must be sent as `Authorization: Bearer` (the cookie alone is refused, against cross-site requests) and the request must be `application/json` (else 415). The account's other sessions end. |
| DELETE `/api/auth/password` | session; `{ currentPassword }` | Removes the password (back to Minecraft-only login). 409 `no_other_login` for accounts that have no Minecraft login (nothing else could log them in). Same Bearer, JSON and session rules as POST. |
| POST / DELETE `/api/auth/password` as a server | API key; same body plus exactly one of `"mcUuid"` or `"username"` | For the paired Laravel app, whose users signed in on its side and have no mod session. `mcUuid` finds the account by Minecraft UUID; `username` finds it by dashboard username (for accounts with no Minecraft login, such as the default `admin`). Sending both or neither is 400 `invalid_target`. `currentPassword` is still required whenever the account already has a password. Answers `{ identity }`; 404 `no_account`. |
| GET `/api/auth/validate`, POST `/api/auth/logout` | unchanged | `validate` also returns `hasPassword`, `mcUsername`. |

Added while building (2026-12-20):
- `GET /api/auth/options` answers `{ discordLogin }`, so a login page knows whether to show Discord.
- `confirm/start` accepts an optional `"method": "discord"`: the confirm then also runs the Discord
  checks (enabled, linked, white/blacklist, auto-registration). Discord roles can only raise the role.
- Answers also carry `success`, and on errors `error` (the code) and `message`.
- `/api/auth/change-password` is removed; `/api/auth/password` replaces it.
- Only the paired key (`externalDashboard.keyId`) counts as a server caller; other API keys get 403.

## Security rules

- Link tokens: 32 random bytes, base64url; kept only as a SHA-256 hash in memory; 5 minutes; single
  use; bound to the UUID that ran `/dashboard`.
- Confirm requests: 120 seconds; match code 4 characters from `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`.
  The chat prompt shows the code and the requesting IP's first two parts (e.g. `203.0.x.x`), so a
  player can spot a request that is not theirs. Deny or timeout ends it. A new request for the same
  player replaces the pending one.
- Rate limits on `confirm/start`: per IP 5 per minute; per Minecraft name and IP 5 per minute; per
  Minecraft name over all addresses 10 per minute. `/api/auth/login`: per IP 10 per minute, on top of
  the per-account lockout. Server
  callers are rate-limited per end-user IP passed as `X-Forwarded-For`-style field `clientIp` in the
  body (Laravel sends it).
- `link/redeem` and `confirm/status` with an API key return identity only for the paired key.
- Everything is logged to the existing dashboard audit log (who, how, IP, result).

## Built-in dashboard (React, `webdashboard-ui`)

- Login page: "Log in with Minecraft" (name → shows the code, waits for Confirm) as the main option;
  "Log in with password" below it; Discord button only when Discord login is on.
- Route `/login/link?token=` redeems the token and goes to the Overview.
- Settings: "Password" section: set / change / remove, with a line saying it is only needed to log
  in while not in game.
- Keep the current Ground Station look.

## Laravel dashboard

- Login page: same three options. "Log in with Minecraft" posts to a Laravel route that calls the mod
  (`confirm/start`, then polls `confirm/status` through a Laravel route), shows the code, and on
  confirm signs in the local user.
- Route `/login/minecraft?token=` (the in-game link when paired): Laravel calls `link/redeem` with the
  API key and signs in the local user.
- Local user from `identity`: find by `mc_uuid`, else by `mod_username`, else create. Keep
  `mc_username`, `mod_username`, and role in step (mod ADMIN → Laravel `admin`; others through the
  existing `resolveLocalRole()` / permissions). Admin 2FA stays as it is.
- Password login keeps going through the mod (`/api/auth/login`). Password set/change/remove in
  Profile goes through the mod (`/api/auth/password`).
- Removed: `/register` (route, controller, page), `EnsureAccountLinked`, the Minecraft link-code UI.
  Discord connect on Profile stays optional.

## Known limits

- The player's address is the one the dashboard port sees. Behind a reverse proxy that is the
  proxy's address, so the address in the chat prompt and the per-IP rate limits then apply to the
  proxy. Server callers pass `clientIp` for this reason; browsers behind a proxy do not.
- Discord whitelist and blacklist apply to Discord logins only. A Minecraft login is allowed by
  the `neoessentials.dashboard.access` permission alone.
- Permission lookups and saving the account list are not parallel (one lock each); fine at the
  expected load.
