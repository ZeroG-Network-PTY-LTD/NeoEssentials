# Votifier

> **Config file:** `config/neoessentials/votifier.json`
> **Module toggle:** `modules.votifierEnabled` (config.json)
> **Introduced:** v1.0.6

---

## Overview

A vote listener compatible with both Votifier protocol versions (V1/RSA and V2/NuVotifier), so
vote-site relay services (PlanetMinecraft, minecraftservers.org, etc.) can notify this server
when a player votes. It runs on its **own TCP port**, separate from the Minecraft server port.

Votifier can be configured to grant [Crate](neoecrates) keys as a vote reward, the common
"vote crate" server setup. The two systems also work fully independently.

---

## Setup

1. Start the server once with `modules.votifierEnabled: true` (default). The console logs:
   - A **V1 public key** (base64). Paste this into your vote site's panel wherever it asks
     for a Votifier public key.
   - A **V2 token**. Paste this wherever the vote site asks for a "NuVotifier token" or
     "Votifier v2 token". It is auto-generated once and saved to `votifier.json`. Don't regenerate it
     unless you also update every vote site using it.
2. Point your vote site(s) at this server's IP and the configured port (default `8192`),
   **not** the Minecraft server port.
3. Configure a reward under `votifier.sites` for each vote site's exact `serviceName` (the vote
   site's panel usually shows you this string), or rely on the `"default"` entry for any site
   without a specific match.

## Protocol

Both wire protocols are auto-detected on the same port per connection:

- **V1**: a 256-byte RSA/PKCS1-encrypted block, no framing. The decrypted plaintext is 5
  newline-separated fields: `VOTE`, serviceName, username, address, timestamp.
- **V2 (NuVotifier-compatible)**: magic bytes `0x73 0x3A`, a 2-byte big-endian length prefix,
  then that many bytes of `{"payload": "<json>", "signature": "<base64 HMAC-SHA256>"}`. The
  signature is HMAC-SHA256 over the raw payload string, keyed by the shared V2 token. The inner
  payload carries `serviceName`/`username`/`address`/`timestamp`/`challenge`. The challenge
  must match this connection's greeting, which provides replay protection.

## Config (`votifier.json`)

| Key | Default | Description |
|---|---|---|
| `enabled` | `true` | Master switch. Changes take effect on the next server restart |
| `host` / `port` | `0.0.0.0` / `8192` | Bind address/port for the vote-listener socket |
| `v2Token` | *(empty, auto-generated on first boot)* | Shared secret for V2 signature verification |
| `sites.<serviceName>.commands` | `["eco give {player} 100"]` in the `default` entry | Console commands run on vote. `{player}` is replaced with the voter's username |
| `sites.<serviceName>.keys` | `{}` | Crate id → key amount granted on vote (requires `modules.cratesEnabled` and a matching crate in `crates.json`, otherwise silently skipped) |
| `voteLinks` | one example link | Shown by `/vote`. Plain links/instructions only, not functional |
| `broadcastMessage` | `"&a{player} &7voted for the server! Thanks for your support &c&l❤"` | Server-wide message sent on each vote. `{player}` is the voter, `{site}` is the vote site's service name. Empty = no broadcast |
| `voteParty.enabled` | `true` | Cumulative server-wide vote counter with a bonus at a threshold |
| `voteParty.votesRequired` | `50` | Total votes (server-wide) needed to trigger |
| `voteParty.commands` | a `say` announcement | Console commands run when a vote party triggers |
| `voteParty.resetOnRestart` | `false` | `false` keeps the counter across restarts. `true` resets it to 0 on every restart |

### Vote handling

- A vote from an offline player is **queued**, not dropped. The reward is delivered automatically the next
  time that player logs in.
- The same vote is only processed once. Duplicate votes (same service, user and timestamp) are
  ignored for 6 hours. This memory is in-memory only, so a restart clears it.
- Vote totals are stored per player and are what `/votes` and the `{votifier_total}` placeholder read.

## Commands

| Command | Permission | Description |
|---|---|---|
| `/vote` | `neoessentials.votifier.vote` | Show configured vote links |
| `/votes [player]` | `neoessentials.votifier.vote` | Show total vote count |
| `/togglevotebroadcast` | none (players only) | Opt out of seeing the vote broadcast |
| `/voteparty` | `neoessentials.votifier.vote` | Show vote party progress |
| `/votifier reload` | `neoessentials.votifier.admin` | Reload `votifier.json` |
| `/votifier testvote <site> [player]` | `neoessentials.votifier.admin` | Simulate a vote to verify reward config without a real vote site round-trip |
| `/votifier genkeys` | `neoessentials.votifier.admin` | Instructions to regenerate the V1 RSA keypair |

## Placeholders

`{votifier_total}`, `{votifier_voteparty_progress}`, `{votifier_voteparty_required}`.

---

*Back to [Wiki Home](Home) · See also [Crates](neoecrates)*
