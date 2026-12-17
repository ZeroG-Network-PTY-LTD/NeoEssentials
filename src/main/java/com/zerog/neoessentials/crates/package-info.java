/**
 * Crates: keys, opening, rewards, crate blocks. Started by {@link com.zerog.neoessentials.crates.CrateEvents}
 * when the server has started, and reached through {@link com.zerog.neoessentials.crates.Crates#get()}
 * (null while off; {@link com.zerog.neoessentials.crates.Crates#offReason()} says why).
 *
 * <h2>Giving keys from another feature</h2>
 * On the server thread:
 * <pre>{@code
 * Crates crates = Crates.get();
 * if (crates != null && crates.crate("vote") != null)
 *     crates.giveKeys(player.getUUID(), player.getGameProfile().getName(), "vote", 1, "vote", "PlanetMinecraft");
 * }</pre>
 * {@code giveKeys} returns false if the journal could not be written; then nothing was given.
 *
 * <h2>Where things are kept</h2>
 * {@code neoessentials/crates/journal/}: one text line per key given, taken or used, per reward won
 * and handed over, per crate block set or removed (see {@link com.zerog.neoessentials.crates.Journal}).
 * The keys, rewards still to hand over and crate blocks are what these lines add up to.
 * {@code neoessentials/crates/imports/}: a report per part of the one-time import of the old
 * {@code crate_keys}, {@code crate_blocks}, {@code crate_block_holograms} and {@code crate_history}
 * records, which are only read. Crate definitions stay in {@code config/neoessentials/crates.json}.
 *
 * <h2>Why a reward can't be had twice</h2>
 * Opening writes one line that spends the key and records the won reward. Handing over writes a
 * second line before anything is given. A crash or disconnect in between leaves the reward
 * waiting, and it is handed over at the next join; after the second line it counts as given.
 * Key items carry a batch serial, and a batch opens at most as many crates as it had keys, so a
 * key item that comes back with a rolled-back world, or a duplicated one, opens nothing extra.
 * Money rewards are paid through the bank; money it refuses is owed and paid at the next join.
 *
 * <p>Not API: other mods listen to {@code com.zerog.neoessentials.api.economy.crate.CrateEvent} and
 * add reward types through {@code RegisterEconomyExtensionsEvent}.
 */
package com.zerog.neoessentials.crates;
