# Dashboard Connectivity: Internal vs. External Hosting

> Covers connecting a separately-hosted dashboard app (for example `NeoEssentials-Dashboard`, the
> Laravel app) to the mod's built-in API, diagnosing "the connection isn't establishing", and the
> `webDashboard.mode` config option (`"external"` vs. the mod's own bundled `"internal"` UI).

---

## The two hosting modes

The mod's dashboard has always been two things bundled together:
1. A **REST API** under `/api/*` (moderation, players, economy, permissions, etc.)
2. A **static UI** served at `/`, the mod's own bundled HTML/JS/CSS dashboard frontend

Before `webDashboard.mode` existed, there was no way to run just the API without the mod also trying to serve its own bundled UI. Every boot logged
`Dashboard resources NOT found - /webdashboard/index.html is null!`, even on servers that only
ever use an external dashboard app and never load `http://<server>:8080/` directly.

### Config: `config.json` → `webDashboard.mode`

| Value | Behavior |
|---|---|
| `"external"` (shipped default) | Serves **only** `/api/*`. The `/` static-file route is never registered. Use this when a separate app (Laravel `NeoEssentials-Dashboard`) is the *only* thing that ever talks to this port. The shipped config template sets this explicitly. |
| `"internal"` | Serves the mod's own bundled dashboard UI at `/` **and** the API at `/api/*`. No separate app to install. The bundled UI covers the same pages as the external app. Use this if you'd rather not run and maintain a separate Laravel process. |
| `"both"` | Explicit alias for `"internal"`. Same behavior, for config clarity when you deliberately use the built-in UI *and* point an external app at the same API at the same time. |

> If the `mode` key is missing from your config entirely, the mod treats it as `"internal"`.
> The shipped template always sets it to `"external"`, so this only matters for hand-written configs.

Switching to `"internal"`/`"both"` requires the mod's Gradle build to have bundled the dashboard
UI assets (`webdashboard-ui/` → `build/generated/dashboardUiResources/`, wired into
`processResources`). This happens automatically for anyone building from source, and official
released jars already include it.

Requires a restart to take effect, same as every other config toggle.

### Endpoint: `GET /api/ping`

Unauthenticated, always registered regardless of `mode`. Returns:
```json
{"success": true, "mod": "neoessentials", "mode": "internal"}
```
`mode` reports `"internal"` or `"external"` depending on the current setting. Use this to answer "can I reach the mod's HTTP port at all" as a separate question from "is the
dashboard actually paired/authenticated". The two failure modes look identical from the outside
(both just time out or error) but need completely different fixes.

```bash
curl http://<mod-server-ip>:8080/api/ping
```
- **Connection refused / timeout**: network problem (see checklist below), not a mod bug.
- **200 with the JSON above**: the mod's API is reachable. If the dashboard app still can't
  connect, the problem is in the pairing/API key, not connectivity. See
  [API System → Pairing](APISystem#pairing).

---

## Historical root cause (already fixed)

Early builds had a bug where **`/dashboard start`/`stop`/`status`/`restart` were dead code**. The class existed and compiled, but was never
actually registered with the command dispatcher, so they were literally unknown commands. Combined
with `webDashboard.autoStart: false`, this meant the dashboard's HTTP server could simply never be
running at all, with no in-game way to diagnose or fix it. No amount of correct `MC_API_URL`/
service-account config on the external dashboard's side would help, since nothing was listening on
the port in the first place. This is fixed in current builds. It's only relevant if you're troubleshooting a very old build.

**Action item for anyone hitting this:** check `/dashboard status` in-game. If it says stopped, either set `autoStart: true` or run `/dashboard start`.

---

## Full diagnostic checklist for "external dashboard can't connect to the mod"

Work through these in order. Each step rules out one layer:

1. **Is the mod's dashboard actually running?**
   `/dashboard status` in-game. If stopped: run `/dashboard start`, or set
   `webDashboard.enabled` / `modules.webDashboardEnabled` / `webDashboard.autoStart` to `true`
   and restart.

2. **Can you reach the port from the SAME machine the Minecraft server is on?**
   `curl http://127.0.0.1:8080/api/ping` on the Minecraft server's own machine. If this fails,
   it's not a network issue. Go back to step 1, or check `webDashboard.port` for a typo or a conflict
   with another service.

3. **Can you reach the port from the machine the Laravel app runs on?**
   `curl http://<minecraft-server-ip>:8080/api/ping` from the Laravel app's machine (or wherever
   `MC_API_URL` points). If this fails but step 2 succeeded, it's a network-layer problem:
   - `webDashboard.bindAddress` must be `0.0.0.0` (all interfaces) if the Laravel app is on a
     different machine. `127.0.0.1` only accepts connections from the same machine.
   - Firewall on the Minecraft server's OS (Windows Firewall, ufw, etc.). Port 8080 (and 8081
     for WebSocket) need an inbound allow rule.
   - If the Minecraft server is behind NAT/a router (common for home-hosted servers), the port
     needs to be forwarded.
   - Cloud/VPS firewall (AWS security group, DigitalOcean firewall, etc.) if hosted in the cloud.
   - If accessed via a domain/reverse proxy, check that proxy's own routing/TLS config separately.
     Hitting `/api/ping` on the raw IP:port, bypassing the proxy, isolates whether the proxy or the
     mod itself is the problem.

4. **Is the Laravel app's `MC_API_URL` correct?** (This is set in that app's `.env`.)
   Common mistake: leaving it as `http://127.0.0.1:8080` when the Minecraft server is on a
   *different* machine from where Laravel runs. `127.0.0.1` from Laravel's perspective means
   "the Laravel server itself", not the Minecraft server. It must be the Minecraft server's real
   reachable IP/hostname.

5. **Is the dashboard actually paired?**
   `/api/ping` succeeding but the dashboard still can't call mutating endpoints means steps 1-4
   are fine. Check:
   - The external app has the API key that pairing issued. Run `/dashboard pair "<dashboardUrl>" <code>`
     in-game (get the code from the dashboard's own Configuration page) rather than hand-typing
     a key. Pairing creates an `ADMIN`-role key labelled `dashboard-pairing`. See
     [API System → Pairing](APISystem#pairing).
   - The paired key hasn't been revoked. `/apikey list` in-game shows every key's status. If
     it's gone, re-pair. Use `/dashboard unpair` first if you want to clear the old connection.
   - The key's role is high enough for the call you're making. Keys made with
     `/apikey create <label> [role]` take the role you pass (default `ADMIN`; the valid roles are
     `ADMIN`, `OPERATOR`, `MODERATOR`, and `VIEWER`). Moderation write routes (ban, mute, kick,
     note, freeze, etc.) require `ADMIN`. A `MODERATOR` or `VIEWER` key gets a 403 on them.

6. **Is `storage.type`/database connectivity a separate red herring?**
   Not related to dashboard connectivity. Don't confuse a driver-loading error from the
   SQLite/MySQL storage backend (see the [Storage Backend](Storage) page) with the dashboard's
   own HTTP connectivity. They're independent systems.

---

## Keeping the other branches in sync

NeoEssentials is developed on one branch per supported Minecraft version line (currently `1.21.x`, `26.1.x`, `26.2.x`, and `26.3.x`). Feature and fix commits are cherry-picked across the branches as they land, including the dashboard and connectivity work described on this page. Everything described on this page (the `webDashboard.mode` config, `/api/ping`, the dashboard security and account-linking features) is available on every branch.

This layer is plain Java (`HttpExchange`/`HttpServer`, with no `net.minecraft.*` types touched) plus JSON config. It has historically been a low-risk cherry-pick with little exposure to the Minecraft-version API differences that affect other parts of the mod. Each branch's own README lists its current target version.

---

*Back to [Wiki Home](Home)*
