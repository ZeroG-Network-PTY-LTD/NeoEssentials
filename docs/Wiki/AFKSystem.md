# AFK System

> **Version:** 1.0.2.6 · **Config:** `config.json` → `afk` section (lives in `afk.json` when split configs are enabled, see [Split Configs](SplitConfigs)) · **Last verified:** 2026-11-29

---

## Overview

The AFK system automatically marks players as AFK after a configurable period of inactivity, broadcasts status changes, shows an indicator in the tablist, and optionally kicks long-term AFK players. Players can also toggle AFK manually with `/afk`.

---

## Config (`config.json` → `afk`)

| Key | Default | Description |
|---|---|---|
| `enabled` | `true` | Enable/disable the AFK system |
| `timeout` | `300` | Seconds of inactivity before a player is marked AFK. Values of `0` or less fall back to `300`. |
| `kickTimeout` | `0` | Seconds a player may stay AFK before being kicked (`0` = disabled). Setting this to any value `> 0` automatically enables AFK kicking. The timer counts from the moment the player went AFK. |
| `kickAfkPlayers` | *(auto)* | Optional explicit override. Omit this key (recommended) and let `kickTimeout > 0` enable kicking. Set to `false` to force-disable kicking even if `kickTimeout > 0`. |
| `afkkickMessage` | `"Kicked for being AFK too long"` | Message shown on AFK kick. If the key is removed or left empty, the built-in localized message is used instead, which includes how many minutes the player was AFK. |
| `enableafkBroadcasts` | `true` | Legacy broadcast toggle. Only read when `broadcastOnAfk` is not present in the config. |
| `broadcastOnAfk` | `true` | Broadcast to all players when a player goes AFK |
| `broadcastOnReturn` | `true` | Broadcast to all players when a player returns from AFK |
| `afkMessage` | `"{player} is now AFK"` | Broadcast when going AFK (`{player}` placeholder). A manual `/afk <message>` reason is appended in brackets, for example `Steve is now AFK (at lunch)`. |
| `returnMessage` | `"{player} is no longer AFK"` | Broadcast on return (`{player}` placeholder) |
| `ignoreAfkInSleep` | `true` | AFK players do not count for sleep percentage |
| `enableActivityTracking` | `true` | Master switch for activity tracking. When `false`, none of the four `track*` settings below reset the AFK timer. |
| `trackMovement` | `true` | Player movement resets AFK timer |
| `trackChat` | `true` | Chat messages reset AFK timer |
| `trackCommands` | `true` | Commands reset AFK timer (except the ones in `excludedCommands`) |
| `trackInteractions` | `true` | Block/item right-clicks, left-click attacks, and item tosses reset AFK timer |
| `movementThreshold` | `0.1` | Minimum movement distance to count as activity |
| `rotationThreshold` | `5.0` | Minimum look-rotation change to count as activity |
| `excludedCommands` | `["afk","list","who","tps","ping","help","?"]` | Commands that do NOT reset the AFK timer |
| `invulnerableWhenAfk` | `false` | Make AFK players immune to damage while AFK |
| `autoSave` | `true` | Periodically save AFK data to the data store |
| `saveInterval` | `60` | Auto-save interval in seconds. Values below `10` are raised to `10`. |
| `autoAfkEnabled` | `true` | Not in the shipped config, but read if added. Set to `false` to turn off automatic inactivity detection. Manual `/afk` still works. |

Legacy keys are still read for older configs, but only when the newer key is absent: `timeoutMinutes` (minutes), `kickTimeoutMinutes` (minutes), and `broadcastMessages` (for `broadcastOnAfk`). Prefer the keys in the table above.

`enableActivityTracking` is a master switch. Set it to `false` and none of `trackMovement`, `trackChat`, `trackCommands`, or `trackInteractions` reset the AFK timer, regardless of their own value. Each of the four sub-toggles independently gates its own activity source (movement, chat messages, commands, and block/item interactions).

> **Tablist AFK indicator is NOT configured here.** The `enableTablistIndicator`/`tablistAfkPrefix`/`tablistAfkSuffix` keys previously documented in this section don't exist in the shipped `afk` config, and the code path that would consume them (`AfkTablistHandler`) is not applied to the tablist. The AFK indicator that actually renders is controlled by `tablist.json` → `showAfkIndicator` (default `true`) and `afkSuffix` (default `" &7[AFK]"`, suffix only, there's no separate prefix option). See [Tablist System](TablistSystem) for the rest of that config.

---

## Commands

| Command | Syntax | Permission | Description |
|---|---|---|---|
| `/afk` | `/afk [message]` | `neoessentials.afk` | Toggle your AFK status manually, optionally with a custom reason shown in the broadcast |
| `/away` | `/away [message]` | `neoessentials.afk` | Alias of `/afk` |

If the AFK command is disabled in the config, players see `AFK command is disabled.` instead.

---

## Permissions

| Node | Default | Description |
|---|---|---|
| `neoessentials.afk` | ✅ | Use `/afk` (and `/away`) to manually toggle AFK |
| `neoessentials.afk.exempt` | op-only | Exempt from the AFK kick timer. Not granted to players by default. |

---

## How It Works

1. **Activity detection**: each source below resets the player's inactivity timer, and each one is gated by its own `track*` setting.
   - **Movement** (`trackMovement`): movement past `movementThreshold` or look rotation past `rotationThreshold`.
   - **Chat** (`trackChat`): a chat message the player is allowed to send (not muted or frozen).
   - **Commands** (`trackCommands`): any command except those listed in `excludedCommands`.
   - **Interactions** (`trackInteractions`): block right-click, item right-click, left-click attacks, and item tosses. These are subject to the [anti-spam filter](#anti-spam-filter) below.
2. **AFK trigger**: a check runs every 30 seconds. A player with no counted activity for longer than `timeout` seconds is marked AFK. The broadcast goes out, the tablist updates, and any configured Discord integration receives an AFK event.
3. **Return**: any counted activity while AFK removes the AFK flag and broadcasts the return message.
4. **Kick**: if kicking is enabled, the player receives a chat warning during the final 60 seconds, then is disconnected once they have been AFK longer than `kickTimeout`. Players with `neoessentials.afk.exempt` are never kicked.
5. **Sleep**: with `ignoreAfkInSleep: true`, AFK players are excluded from the sleep count so the night can be skipped without them.
6. **Invulnerability**: with `invulnerableWhenAfk: true`, players take no damage while AFK.

---

## Placeholders

| Placeholder | Description |
|---|---|
| `{neoessentials_afk}` | `"AFK"` when the player is AFK, empty string otherwise |
| `{neoessentials_afk_time}` | How long the player has been AFK (e.g. `"5m 30s"`) |
| `{neoessentials_afk_reason}` | AFK reason text, if one was given |

These work in any text that supports NeoEssentials placeholders. See [API & Placeholder System](APISystem) for the full list.

---

## Anti-Spam Filter

The interaction tracker (block and item right-clicks, left-click attacks, and item tosses) has a repetitive-action filter to stop AFK farms made from automated clicking:

- The same action type is counted while each occurrence comes within 60 seconds of the previous one. Once an action type passes 30 occurrences in that run, the player's suspicion score goes up by 10 for every further occurrence.
- The score is tracked per player, not per action type. Once it exceeds 300, interaction events stop resetting the AFK timer for that player.
- The score drops by 5 when an action type occurs again after more than 5 minutes since its last occurrence.
- The filter only covers interactions. Movement, chat, and commands are not scored.

---

*Back to [Wiki Home](Home)*
