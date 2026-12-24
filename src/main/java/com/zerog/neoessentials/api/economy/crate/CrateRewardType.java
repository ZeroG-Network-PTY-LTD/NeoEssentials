package com.zerog.neoessentials.api.economy.crate;

import com.google.gson.JsonObject;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * A kind of crate reward a mod adds. Register it in
 * {@link com.zerog.neoessentials.api.economy.event.RegisterEconomyExtensionsEvent}; then
 * {@code crates.json} can use it in a reward's {@code "custom"} list:
 * <pre>{@code
 * {"id": "xp", "weight": 10, "custom": [{"type": "mymod:xp_levels", "levels": 5}]}
 * }</pre>
 * The whole object, {@code type} included, is the {@code config} handed to every method.
 * All methods run on the server thread.
 */
public interface CrateRewardType {
    /**
     * Gives the reward. Return {@link GiveResult.Later} if it can't be given now; it is then given
     * at the player's next join. An exception counts as {@link GiveResult.Failed}.
     */
    GiveResult give(ServerPlayer player, JsonObject config, RewardContext context);

    /**
     * Checks a config when crates.json is read. A crate with a config that fails is left out and
     * listed as a problem.
     *
     * @throws IllegalArgumentException saying what is wrong
     */
    default void validate(JsonObject config) {}

    /** A few words for the crate journal, such as {@code 5 levels}. Empty to show only the type id. */
    default String describe(JsonObject config) { return ""; }

    /** What the reward looks like in the crate screens when it has no item and no money. Empty for a paper icon. */
    default ItemStack icon(JsonObject config, HolderLookup.Provider registries) { return ItemStack.EMPTY; }
}
