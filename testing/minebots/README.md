# Minebots

Bots that play Minecraft on the test server like real players, then trade with each other using
NeoEssentials money. They use Mineflayer (offline accounts, Minecraft 1.21.1).

**On this branch (Minecraft 26.3) these tools do not work yet.** The Mineflayer bots here and the
Python clients in `testing/bots/` (`bot.py`, `client.py`) only speak Minecraft 1.21.1, so they can't
join a 26.3 server. Test 26.3 with a real client, or a client written for 26.3. The
`testing/start-*.bat` scripts also open a console window of their own.

## Start

1. Start the test server: `testing/start-server.bat` (game port 25667).
2. Start the bots: `testing/start-minebots.bat`. The first time it runs `npm install`.
3. The bots join vanished (moderation.json has vanishOnJoin true). Make them visible with
   `unvanish TestBuyer` (and the others) in the server console or over RCON.

Other names or settings:

```
start-minebots.bat Alice Bob Carol --trade-after 30 --diamond-minutes 20
node bot.js --host localhost --port 25667 --version 1.21.1
```

- `--trade-after N`: start the trade round after N minutes even if not every bot is ready (default 75).
- `--diamond-minutes N`: how long a bot hunts diamonds before it counts as ready to trade (default 30).

## What each bot does

1. Runs `/rtp` to get out of spawn. If `/rtp` opens a menu, it closes it and uses `/rtp default`.
   After a death it respawns and runs `/rtp` again.
2. Wood: cuts about 10 logs, makes planks, sticks, a crafting table and a wooden pickaxe. It carries
   the table along.
3. Stone: mines about 24 stone, makes a stone pickaxe, a stone sword and a furnace.
4. Iron: digs down toward y 16 looking for iron (and coal), smelts the raw iron in its furnace and
   makes an iron pickaxe.
5. Diamonds: digs down to y -54 and tunnels, mining any diamond ore it sees.
6. All the time: eats when hungry (hunts animals if it has no food), hits hostile mobs that come
   close, throws away junk when the inventory fills up, and stays away from lava.
7. Stuck for 90 seconds: it digs around itself, jumps and walks somewhere else. Targets it cannot
   reach are skipped.

## Trading

When every bot has an iron pickaxe and a diamond (or hunted diamonds long enough), or after
`--trade-after` minutes, they stop and trade:

- `/balance`, then `/worth` and `/sell` of something each bot has. On the test server only diamond
  and amethyst shard have a sell price, so a bot without a diamond sells nothing.
- The seller goes up with `/top`. The buyer and friend `/tpa` to the seller, who runs
  `/tpaccept` (falls back to `/spawn`).
- The seller throws items to the buyer, who pays with `/pay`. The friend does the same for the
  seller. The third bot steps aside so it does not pick the items up.
- The seller lists its smallest stack with `/ah sell 10`, the buyer opens `/ah` and buys it. The
  friend lists, the seller buys.
- The bot with the most stone places a chest (with air above it) and a sign next to it
  (`4`, `B 2`, cobblestone). Another bot buys from it with a right-click.

Then they `/rtp` and go back to mining. Write `trade` to an inbox file to start another round.
After a death with good items a bot uses `/back` and picks its things up.

## Logs

- `logs/<name>.log`: what the bot did and every chat line it got (`got:`), commands it sent (`cmd:`).
- `logs/trades.log`: each trade step with OK or NOT DONE and the server answers.
- `logs/status.json`: position, phase, health, food, deaths, inventory and what each bot reached.

## Orders

Add a line to `inbox/<name>.txt` (or `inbox/all.txt` for every bot):

| Line | What it does |
| --- | --- |
| `/any command` | runs the command |
| `say hello` | chats |
| `status` | writes its status to its log |
| `pause` / `resume` | stops and continues its own plan |
| `rtp` | runs `/rtp` again |
| `trade` | starts a trade round now |
| `toss cobblestone 8` | throws items |
| `quit` | leaves the server (in all.txt: all bots, then the program ends) |

## Tests

`npm test` (or `node --test`) checks the helpers that need no server.

## Limits

- Pathfinding can fail in odd terrain; the bot gives up on that target and tries another.
- No beds, armour, shields or torches. Bots die to mobs at night and in caves, and sometimes
  drown in underground water.
- Pickaxes wear out in long tunnels. A bot remakes them when it has the materials, else it starts
  over from wood.
- Smelting uses one furnace load at a time and waits next to it.
- When a bot leaves and joins again it runs `/rtp` again, so it starts from a new place.
- Mineflayer prints a `PartialReadError` (ArmorTrimMaterial) once per join. It does no harm.
