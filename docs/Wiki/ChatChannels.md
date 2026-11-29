# Chat Channels

> **Version:** 1.0.7 · **Config:** `config.json` → `chat.channels` section

---

## Overview

Chat channels allow messages to be scoped to a specific audience: local proximity, a permission-gated group, a team, or global. Each channel is a freeform entry under `chat.channels` with its own command, aliases, and behavior. There is **no explicit "type" field**. A channel's behavior is inferred purely from which optional keys it defines:

- Has a `radius` key → proximity-based (only players within that many blocks, same dimension, receive the message)
- Has `teamBased: true` → only reaches players on the sender's FTB Teams (or similar supported mod) team, see [Team Channel](#team-channel-ftb-teams-or-similar) below
- Has a `permission` key (and no `radius`/`teamBased`) → permission-gated (only players holding that permission receive the message, and it can also gate a Discord relay)
- None of the above → treated as a plain global broadcast channel

---

## Config (`config.json` → `chat.channels`)

`chat.channels.enabled` is the master on/off switch for the whole channel system. It defaults to `true`. If `false`, no channel commands are registered and chat falls back to plain global chat.

Each channel entry (keyed by an arbitrary name, e.g. `"local"`, `"global"`, `"staff"`) supports:

| Key | Description |
|---|---|
| `enabled` | Enable/disable this channel |
| `command` | Primary command to switch to (and optionally speak directly in) this channel. If unset, the channel key itself is used as the command |
| `aliases` | List of additional command aliases |
| `radius` | If present, makes this a proximity/local channel (block radius, same dimension) |
| `teamBased` | If `true`, only reaches players on the sender's team (FTB Teams or another supported team mod). See [Team Channel](#team-channel-ftb-teams-or-similar) |
| `permission` | If present, only players with this permission receive messages sent to the channel. Also gates the Discord relay for this channel, and prefix routing into the channel. Combined with `teamBased`, it additionally restricts who among the sender's teammates receives the message |
| `prefix` | If a chat message starts with this literal prefix, it's routed to this channel for that one message (e.g. typing `!hello` in the default config routes to `global`) |
| `default` | If `true`, this channel is used when a player hasn't explicitly switched channels and their message has no matching prefix |
| `displayName` | Optional styled text shown wherever the `{channel}`/`{neoessentials_channel}` placeholder is used (see [Chat Format Placeholders](ChatSystem#chat-format-placeholders)), e.g. `"&d⚙ Staff"`. Falls back to the raw channel key if unset. See below for why this exists as a separate field |
| `discord.enabled` | Relay messages sent in this channel to Discord |
| `discord.channelId` | Discord channel ID to relay to (blank = the Discord bridge mod's own default/fallback chat channel). See [Discord Interoperability](#discord-interoperability-avoiding-duplicate--leaked-messages) below before relying on this for a channel meant to be private |
| `discord.webhookUrl` | Discord webhook URL to relay to, no bridge mod required. If both `channelId` and `webhookUrl` are set, both fire |

There is no `type` or `format` key, and no `discord.relayFromDiscord`. The current implementation only relays Minecraft chat **to** Discord, not the reverse.

### The channel key must stay a plain, simple string

The key you give a channel (`"local"`, `"staff"`, etc.) is not just a label. It's the internal
identifier used for prefix routing, the `discord.channelId` lookup, and, when `command` isn't
set, the actual slash-command literal Brigadier registers for that channel
(`ChannelCommands#register`). **Don't put color codes, emoji, or other special characters in the
key itself.** A command literal Brigadier can't parse will fail to register, and no player could
ever type it anyway even if it somehow registered. Each channel now registers in its own
try/catch, so one broken channel only skips itself and logs an error. It no longer silently
aborts registration for every channel listed after it in the file (a real bug prior to this).

If you want a **styled/colored** channel name, use `displayName` instead. It's shown via
`{channel}` in your `chat-format`, completely independent of the safe internal key:

```json
"staff": {
  "enabled": true,
  "command": "staff",
  "aliases": ["mod", "admin", "s"],
  "prefix": "@",
  "permission": "neoessentials.chat.staff",
  "displayName": "&d⚙ Staff",
  "discord": { "enabled": true, "channelId": "" }
}
```

```json
"chat-format": {
  "default": "&8[{channel}&8]&r {neoessentials_prefix}{neoessentials_username}{neoessentials_suffix}: {MESSAGE}"
}
```

Typing in the staff channel now shows something like `[⚙ Staff] PlayerName: message`, with the
gear icon and "Staff" rendered in the color you chose, while the channel's actual identifier
(`staff`) stays a safe, working command name behind the scenes.

Switching channels with `/<command>` persists until changed again (`ChatHandler.setPlayerChannel`). Running `/<command> <message>` switches and sends that one message immediately.

Use `{channel}` / `{neoessentials_channel}` in a `chat-format` template to show which channel a
message was sent in. See [Chat Format Placeholders](ChatSystem#chat-format-placeholders).

### Team Channel (FTB Teams or similar)

Set `"teamBased": true` on a channel to scope it to the sender's team instead of a radius or
permission node. Only players on the same team as the sender receive the message:

```json
"team": {
  "enabled": true,
  "command": "team",
  "aliases": ["t", "teamchat"],
  "displayName": "&a⛨ Team",
  "teamBased": true,
  "discord": { "enabled": false, "channelId": "" }
}
```

Team membership is resolved via `TeamManager` (`com.zerog.neoessentials.teams`), which currently
has one provider, `FtbTeamsAdapter`, for **FTB Teams**. It's detected via `ModList.isLoaded("ftbteams")`
and talked to entirely through reflection (no compile-time dependency), so it's safe to have this
channel configured even on packs without FTB Teams installed:

- No supported team mod installed → sending in the channel replies with an error saying so
  (`commands.neoessentials.channel.no_team_provider`), nothing is broadcast.
- Team mod installed but the sender isn't on a team → a different error
  (`commands.neoessentials.channel.no_team`), nothing is broadcast.
- Team mod installed and the sender is on a team → message reaches only online teammates (and,
  if `permission` is also set, only the teammates who also hold that permission).

Adding support for another team mod (Towns and Nations, SimpleTeams, etc.) means implementing
`TeamProviderAdapter` and registering it in `TeamManager`. The channel config and routing logic
don't need to change.

---

## Example Config

This is (trimmed from) the actual shipped default in `config.json`:

```json
"channels": {
  "enabled": true,
  "team": {
    "enabled": true,
    "command": "team",
    "aliases": ["t", "teamchat"],
    "displayName": "&a⛨ Team",
    "teamBased": true,
    "default": false,
    "discord": { "enabled": false, "channelId": "", "webhookUrl": "" }
  },
  "local": {
    "enabled": true,
    "radius": 100,
    "command": "l",
    "aliases": ["local", "lc"],
    "prefix": "",
    "default": true,
    "discord": { "enabled": true, "channelId": "", "webhookUrl": "" }
  },
  "global": {
    "enabled": true,
    "command": "g",
    "aliases": ["global"],
    "prefix": "!",
    "default": false,
    "discord": { "enabled": true, "channelId": "", "webhookUrl": "" }
  },
  "staff": {
    "enabled": true,
    "command": "staff",
    "aliases": ["mod", "admin", "s"],
    "prefix": "@",
    "permission": "neoessentials.chat.staff",
    "default": false,
    "discord": { "enabled": true, "channelId": "", "webhookUrl": "" }
  }
}
```

> `global`'s alias list used to also include `gc`, but that collides with the built-in
> memory/TPS diagnostics command (`/gc`). The diagnostics command wins registration, silently
> making `gc` unusable for switching channels. It was dropped from the shipped default. Use
> `/g`/`/global` instead.

With this config, typing `@hi` sends `hi` to the staff channel for that message only, `!hi` sends it to global, and plain unprefixed chat goes to `local` (the `default: true` channel) unless the player has run `/staff`, `/g`, or `/team` to switch persistently. The `team` channel is shipped enabled by default too. See [Team Channel](#team-channel-ftb-teams-or-similar) below for what happens if no supported team mod is installed.

---

## Discord Interoperability (Avoiding Duplicate / Leaked Messages)

> **Why `local` relays to Discord by default.** Once NeoEssentials is installed and chat
> formatting is on (the default), `ChatHandler` cancels the vanilla `ServerChatEvent` for every
> chat message to apply its own formatting. A Discord bridge mod's own native chat listener does
> not receive canceled events, so once NeoEssentials is present, a bridge mod's native relay can
> no longer fire for **any** chat message, regardless of its own config. NeoEssentials' own
> per-channel `discord.enabled` relay becomes the only path chat has to reach Discord at all. With
> `local` (the `default: true` channel plain, unprefixed chat lands in) shipping `discord.enabled`
> as `false`, admins with a fully correct bridge-mod setup still saw no chat reach Discord unless
> players used the `!` (global) prefix. This was repeatedly reported on issue #78 as "mc2discord
> incompatible." As of `chat.json` config v4, `local.discord.enabled` defaults to `true`. Set it
> back to `false` if you'd rather keep local/proximity chat out of Discord.

If you're seeing chat messages posted to Discord **twice**, or a channel you configured as
private (e.g. `staff`) still showing up in your server's default/public Discord channel, this is
almost always caused by running NeoEssentials' own per-channel Discord relay **at the same time
as** the Discord bridge mod's (Simple Discord Link, Mc2Discord, DCIntegration) own independent,
built-in "relay every chat message" feature. Two completely separate systems are both deciding to
post the same message.

**For Simple Discord Link specifically:** its own `config/simple-discord-link/simple-discord-link.toml`
has a `[chat] playerMessages` setting (`true` by default) that relays **every** Minecraft chat
message to its own single configured `chatChannelID`, completely independent of and unaware of
NeoEssentials' `chat.channels.*.discord` settings. With both active:
- Any channel using `discord.channelId: ""` (the default/fallback case, which is `global`'s and
  `staff`'s shipped default) gets posted to Discord twice: once by NeoEssentials' own relay, once
  by SDLink's native relay.
- A channel you intend to keep private, like `staff`, still gets relayed **in full** by SDLink's
  native relay regardless of whatever NeoEssentials' own settings say. SDLink's blanket relay has
  no concept of NeoEssentials' channels at all, so there is nothing NeoEssentials can configure to
  stop it from its side.

**Fix:** set `playerMessages = false` under `[chat]` in SDLink's own config file and restart, so
NeoEssentials' own per-channel relay is the *only* one active. NeoEssentials logs a startup
warning if it detects `playerMessages = true` while SDLink is loaded, specifically to catch this.

If you configure a real `discord.channelId` for a channel (e.g. a dedicated private staff
channel), NeoEssentials will route that specific message there correctly. This was a genuine bug
prior to the fix that shipped alongside this documentation: a configured `channelId` was
silently ignored and every relayed message always went to SDLink's own default channel regardless
of what `channelId` said. That part is now fixed. The "SDLink's own native relay still leaks it
elsewhere" part above is a separate, unavoidable interoperability issue that only the
`playerMessages = false` fix resolves. For SDLink specifically, a channel-routed message is sent
as a proper Discord embed (player name + skin avatar), built manually via JDA's own embed API to
match SDLink's own chat-message look. SDLink's `DiscordMessageBuilder` has no channel-override
capability, so this recreates that same visual style rather than settling for a plain text line.

**Mc2Discord** has the same class of channel-routing fix applied (a configured `discord.channelId`
is now honored instead of silently ignored, sent directly and bypassing Mc2Discord's own routing
entirely). Unlike SDLink's channel-routed messages, Mc2Discord's are sent as a plain
`PlayerName: message` text line rather than a styled embed. No rich-embed send path currently
exists for it.

> **A channel left with a blank `channelId` (the default) requires one extra step with
> Mc2Discord specifically.** NeoEssentials' default-route chat relay calls Mc2Discord's own
> `sendChatMessage` API rather than posting directly. That API only delivers to a channel in
> `config/mc2discord.toml` whose own `subscriptions` list contains `"chat"` or `"minecraft"`. If no
> channel has that subscription, the call silently succeeds while sending to nobody, and chat typed
> in-game never reaches Discord, with no error anywhere (issue #78). NeoEssentials detects this at
> startup and logs a warning (also surfaced on the dashboard's Discord status panel) when no
> configured channel has either subscription. Fix it either by adding `"chat"` to a channel's
> `subscriptions` in `mc2discord.toml` and restarting, or, the more precise option since it skips
> Mc2Discord's own routing/subscriptions altogether, by setting that channel's
> `discord.channelId` explicitly in NeoEssentials' own config.

**DCIntegration** works differently. It relays chat entirely through its own vanilla-level mixins,
with no supported hook for NeoEssentials to intercept or suppress. Because of that,
`onPlayerChat` only ever acts for a DCIntegration setup when a channel has a specific
`discord.channelId` configured. A channel left blank gets **no** explicit relay from
NeoEssentials at all (trusting DCIntegration's own native relay to handle it, avoiding a
duplicate). This means a channel with a real `channelId` set (e.g. a private staff channel) is
correctly posted there by NeoEssentials, but DCIntegration's own native relay may *also* still
post that same message to its own configured channel (`general.botChannel` /
`advanced.chatOutputChannelID`) regardless, since it has no concept of NeoEssentials channels
either. Check DCIntegration's own config if you see a private channel still leaking elsewhere.

### Customizing the SDLink Embed (`discordEmbedTemplate`)

The rich embed SDLink builds for a channel-routed message is fully customizable via a top-level
`discordEmbedTemplate` section in `config.json` (or its own `templates/discord_embed.json` split
file, see [Split Configs](SplitConfigs)):

```json
"discordEmbedTemplate": {
  "enabled": true,
  "authorName": "{player}",
  "authorIconUrl": "https://mc-heads.net/avatar/{uuid}",
  "description": "{message}",
  "color": "#5865F2",
  "footerText": "",
  "footerIconUrl": "",
  "showTimestamp": false
}
```

| Key | Description |
|---|---|
| `enabled` | `true` = build the rich embed described below. `false` = fall back to a plain `PlayerName: message` line instead. |
| `authorName` | Text shown as the embed author (top-left, bold) |
| `authorIconUrl` | Small icon shown next to the author name. Defaults to the sender's Minecraft skin avatar |
| `description` | The embed's main body text |
| `color` | Hex color for the embed's left-side bar, e.g. `"#5865F2"` (Discord blurple). Leave `""` for Discord's default |
| `footerText` / `footerIconUrl` | Optional footer row. Leave both empty (`""`) to omit the footer entirely |
| `showTimestamp` | Adds the current time to the embed's footer area |

Every text field (`authorName`, `authorIconUrl`, `description`, `footerText`) supports these
placeholders:

| Placeholder | Value |
|---|---|
| `{player}` | The sender's Minecraft username |
| `{uuid}` | The sender's UUID (handy for building a custom avatar URL) |
| `{message}` | The chat message content |
| `{channel}` | The NeoEssentials chat channel name (`local`, `global`, `staff`, etc.) |

This customization is currently **SDLink-specific**. Mc2Discord's and DCIntegration's
channel-routed messages are always plain text, since neither has a rich-embed send path built
yet (see above).

> Mc2Discord's and DCIntegration's channel-routing fixes are based on reading their compiled
> public API directly, not live-tested against a running instance of either mod (unlike SDLink,
> which was verified live). If you hit anything unexpected with either, please report it.

---

## Permissions

| Node | Description |
|---|---|
| `neoessentials.chat.staff` | Used by the shipped default config to gate the `staff` channel. Channel permissions are arbitrary strings you set per-channel in config, and this is just the convention the default config uses |
| `neoessentials.chat.channel.local`, `neoessentials.chat.channel.global` | Registered permission-registry entries for the built-in `local`/`global` channels (informational/tab-completion). The `local` and `global` channels have no `permission` key by default, so these aren't actually enforced out of the box |

There is no generic `neoessentials.chat.bypass` permission. Access to a channel is controlled solely by whether that channel's config defines a `permission` key.

---

*Back to [Wiki Home](Home)*
