# NeoEssentials example add-on

A small NeoForge 26.1.2 mod (`neoessentials_example`) that uses the NeoEssentials economy API the way
any other mod would: it compiles against the API jar only, never against NeoEssentials itself. Copy
this folder anywhere and build it on its own. The API is explained in `docs/economy-api.md` of the
NeoEssentials repository.

## What it shows

| File | What |
| --- | --- |
| `ExampleAddon` | The mod class. It checks the mod id and then the API class itself: NeoEssentials builds from before the API (such as 1.0.9) have the same mod id but no API. Without the API it logs one line and does nothing. |
| `NeoEssentialsCompat` | The only entry to API code, so the API classes are never loaded without NeoEssentials. Registers everything below. |
| `ExamplePayCommand` | `/examplepay <payer> <payee> <amount> [note]` (op level 2): one payment with two moves, the amount to the payee and a 5% fee to the server, with the reason `neoessentials_example:command.transfer`. |
| `PaymentListeners` | Logs every committed transaction (`TransactionCommittedEvent`), and cancels any payment whose note contains `blocked-by-example` (`PaymentAttemptEvent`). Also logs `/bank undo` before it happens (`PaymentAttemptEvent.reverses()`), account openings (`AccountOpeningEvent`), auction cancels (`AuctionEvent.Cancelling`) and `/sell` sales with their items (`SellEvent.Post`). |
| `ExampleVaultCommand` | `/examplevault <player> <amount>` (op level 2): pays through the Vault bridge from its own thread, `example-vault-thread`. Deposits the amount, then withdraws half of it again. Registered by `VaultCompat`, only when the Vault API classes are there. |
| `XpLevelsReward` | A crate reward type, `neoessentials_example:xp_levels`. |
| `FixedPrices` | An item price source for `/sell` and `/worth`: amethyst shards at 7.25, echo shards at 150. |

## Building

1. In the NeoEssentials repository, put the API jar and the Vault API jar in Maven local:
   `./gradlew publishApiPublicationToMavenLocal :vault-api:publishToMavenLocal`
2. Here: `./gradlew build`. The jar is `build/libs/neoessentials_example-1.0.0.jar`.

The API versions are `neoessentials_api_version` and `neoessentials_vault_api_version` in
`gradle.properties`. Both dependencies are `compileOnly`: at run time the classes come with the
NeoEssentials mod jar.

## Trying it

Put this jar and the NeoEssentials jar in a server's `mods/` folder.

```
/examplepay Alice Bob 20 thanks          -> paid, Alice -21.00, Bob +20.00, server +1.00
/examplepay Alice Bob 10 blocked-by-example  -> refused (CANCELLED), nothing changes
/worth amethyst_shard                    -> $7.25 each
```

The payments are in `neoessentials/bank/records/reasons/mod-neoessentials_example/`, the refused one in
`neoessentials/bank/records/refused/`, and the log shows `[example] tx #...` for every transaction.

```
/bank undo 12        -> log: [example] payment neoessentials:reversal undoes #12
/sell hand           -> log: [example] sold 64x minecraft:amethyst_shard for 464.00, transaction #13
```

A player's first join logs `[example] opening an account for ...`, and taking an auction listing
back logs `[example] auction lot ... is being taken back by ...`.

A crate reward in `config/neoessentials/crates.json`:

```json
{ "id": "xp5", "weight": 1, "custom": [ { "type": "neoessentials_example:xp_levels", "levels": 5 } ] }
```

A config with `levels` outside 1 to 100 is refused when crates.json is read, and that crate is left out.

## Paying through Vault from your own thread

Get the economy with `VaultServiceRegistry.getInstance().getEconomy()` and call `depositPlayer` or
`withdrawPlayer` from any thread, as `ExampleVaultCommand` does from a plain Java thread. NeoEssentials
moves the payment to the server thread, so other mods' payment events still run there, and your call
waits for it, up to 10 seconds. If the server thread does not take it in that time, the payment is
refused and nothing changes. So never make the call from work the server thread itself is waiting
for, and send chat messages back on the server thread (`server.execute(...)`).

```
/examplevault Alice 20   -> Alice +20.00, then -10.00
```

The log shows:

```
[example] vault deposit $20.00 to Alice on thread example-vault-thread: SUCCESS, balance $...
[example] vault withdraw $10.00 from Alice on thread example-vault-thread: SUCCESS, balance $...
```
