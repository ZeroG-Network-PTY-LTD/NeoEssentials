package com.zerog.neoessentials.auctionhouse;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.zerog.neoessentials.mixin.PlayerListSaver;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

/** Items in and out of the auction house: the stored form, room in an inventory, handing over. */
final class Goods {
    private static final Logger LOGGER = LoggerFactory.getLogger(Goods.class);

    private Goods() {}

    /** The game's own JSON for the stack, item, count and components. Throws if the stack can't be saved. */
    static String encode(ItemStack stack, HolderLookup.Provider registries) {
        return ItemStack.CODEC.encodeStart(registries.createSerializationContext(JsonOps.INSTANCE), stack)
            .getOrThrow(IllegalStateException::new).toString();
    }

    /** Empty if the item can't be read any more, such as when its mod was removed. */
    static Optional<ItemStack> decode(String json, HolderLookup.Provider registries) {
        try {
            return ItemStack.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), JsonParser.parseString(json)).result();
        } catch (RuntimeException e) {
            LOGGER.debug("Could not read an auction item: {}", json, e);
            return Optional.empty();
        }
    }

    /**
     * Makes an item from the old auction house's record: its registry key, count, and its
     * components as JSON text (all of them, as the old code saved {@code getComponents()}), or empty.
     */
    static OldListings.Converted fromOld(String itemKey, int count, String nbt, HolderLookup.Provider registries) {
        ResourceLocation key = ResourceLocation.tryParse(itemKey);
        if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) throw new IllegalArgumentException("unknown item " + itemKey);
        ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(key), count);
        if (nbt != null && !nbt.isBlank()) {
            DataComponentMap components = DataComponentMap.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE),
                JsonParser.parseString(nbt)).getOrThrow(IllegalArgumentException::new);
            stack.applyComponents(components);
        }
        return new OldListings.Converted(encode(stack, registries), stack.getHoverName().getString());
    }

    /** Whether the whole stack fits in the main inventory without dropping anything. */
    static boolean fits(Inventory inventory, ItemStack stack) {
        int room = 0;
        int max = Math.min(inventory.getMaxStackSize(), stack.getMaxStackSize());
        for (ItemStack s : inventory.items) {
            if (s.isEmpty()) room += max;
            else if (ItemStack.isSameItemSameComponents(s, stack)) room += Math.max(0, max - s.getCount());
            if (room >= stack.getCount()) return true;
        }
        return false;
    }

    /** Puts a stack that {@link #fits} into the inventory, then saves the player's file. */
    static void give(ServerPlayer player, ItemStack stack) {
        ItemStack copy = stack.copy();
        player.getInventory().add(copy);
        // Can't happen after fits() in the same tick; if it does, the item must not vanish.
        if (!copy.isEmpty()) player.drop(copy, false);
        save(player);
    }

    /** Saves the player's file now, so a crash can't roll their inventory back behind the lot records. */
    static void save(ServerPlayer player) {
        try {
            ((PlayerListSaver) player.server.getPlayerList()).neoessentials$save(player);
        } catch (RuntimeException e) {
            LOGGER.error("Could not save the player file of {} after an auction hand-over; the next autosave will", player.getGameProfile().getName(), e);
        }
    }
}
