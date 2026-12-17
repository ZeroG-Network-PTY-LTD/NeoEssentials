package com.example.neoessentialsexample;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.api.economy.crate.CrateRewardType;
import com.zerog.neoessentials.api.economy.crate.GiveResult;
import com.zerog.neoessentials.api.economy.crate.RewardContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * A crate reward of experience levels. In crates.json:
 * <pre>{@code
 * {"id": "xp", "weight": 10, "custom": [{"type": "neoessentials_example:xp_levels", "levels": 5}]}
 * }</pre>
 */
final class XpLevelsReward implements CrateRewardType {
    private static final int MAX_LEVELS = 100;

    @Override
    public GiveResult give(ServerPlayer player, JsonObject config, RewardContext context) {
        // A dead player can't take levels now; the crate owes them until the next join.
        if (!player.isAlive()) return new GiveResult.Later("player is dead");
        int levels = levels(config);
        player.giveExperienceLevels(levels);
        ExampleAddon.LOGGER.info("[example] gave {} levels to {} from crate {} reward {} (opening {}, late {})",
            levels, player.getGameProfile().getName(), context.crateId(), context.rewardId(), context.openingId(), context.late());
        return new GiveResult.Given(levels + " levels");
    }

    @Override
    public void validate(JsonObject config) {
        if (!config.has("levels") || !config.get("levels").isJsonPrimitive()) throw new IllegalArgumentException("levels is missing");
        int levels = levels(config);
        if (levels < 1 || levels > MAX_LEVELS) throw new IllegalArgumentException("levels must be 1 to " + MAX_LEVELS + ", not " + levels);
    }

    @Override
    public String describe(JsonObject config) {
        return levels(config) + " levels";
    }

    @Override
    public ItemStack icon(JsonObject config, HolderLookup.Provider registries) {
        return new ItemStack(Items.EXPERIENCE_BOTTLE);
    }

    private static int levels(JsonObject config) {
        return config.get("levels").getAsInt();
    }
}
