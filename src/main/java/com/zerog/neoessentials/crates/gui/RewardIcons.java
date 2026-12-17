package com.zerog.neoessentials.crates.gui;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.crates.CrateDefinition.Reward;
import com.zerog.neoessentials.crates.CrateItems;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.money.api.Extensions;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** What a reward looks like in the crate screens. Always a marked display copy. */
final class RewardIcons {
    private RewardIcons() {}

    static ItemStack icon(Reward reward, HolderLookup.Provider registries) {
        ItemStack stack = reward.hasItem() ? CrateItems.stack(reward.item(), registries) : ItemStack.EMPTY;
        if (stack.isEmpty() && reward.money() != null) {
            stack = new ItemStack(Items.GOLD_INGOT);
            stack.set(DataComponents.CUSTOM_NAME, Component.literal(Economy.symbol() + reward.money().toPlainString()).withStyle(ChatFormatting.GOLD));
        }
        if (stack.isEmpty() && !reward.custom().isEmpty()) stack = customIcon(reward.custom().get(0), registries);
        if (stack.isEmpty() && (!reward.commands().isEmpty() || !reward.custom().isEmpty())) {
            stack = new ItemStack(Items.PAPER);
            stack.set(DataComponents.CUSTOM_NAME, Component.literal(reward.id()).withStyle(ChatFormatting.WHITE));
        }
        return CrateItems.ghost(stack);
    }

    /** The icon the part's reward type draws, or empty; a type that fails draws nothing. */
    private static ItemStack customIcon(JsonObject part, HolderLookup.Provider registries) {
        try {
            return Extensions.current().crateRewardType(part.get("type").getAsString())
                .map(type -> type.icon(part.deepCopy(), registries)).orElse(ItemStack.EMPTY).copy();
        } catch (RuntimeException e) {
            return ItemStack.EMPTY;
        }
    }
}
