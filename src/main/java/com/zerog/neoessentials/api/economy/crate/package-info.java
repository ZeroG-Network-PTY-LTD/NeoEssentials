/**
 * Crate events, and reward types of your own for crates.json.
 *
 * <p>Register a {@link com.zerog.neoessentials.api.economy.crate.CrateRewardType} in
 * {@link com.zerog.neoessentials.api.economy.event.RegisterEconomyExtensionsEvent}, then use it in a
 * reward's {@code "custom"} list:
 * <pre>{@code
 * { "id": "xp", "weight": 10, "custom": [ { "type": "mymod:xp_levels", "levels": 5 } ] }
 * }</pre>
 * A crate with a part of a type that isn't registered, or that the type's {@code validate} refuses,
 * is left out when crates.json is read, with the reason in the log. Custom parts are given after the
 * item and money and before the commands. {@code Later} parts are owed and given at the next join;
 * {@code Failed} parts are not tried again and show in the crate journal.
 */
package com.zerog.neoessentials.api.economy.crate;
