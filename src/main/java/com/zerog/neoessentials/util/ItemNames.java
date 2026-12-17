package com.zerog.neoessentials.util;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Locale;

/** Item ids and typed item names. */
public final class ItemNames {
    private ItemNames() {}

    /** The registry id, such as {@code minecraft:diamond}. */
    public static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /**
     * A stack of one for a typed name, or null. Tries, in order: the full id ({@code thermal:copper_ingot},
     * a namespace that doesn't match is not guessed further), {@code minecraft:<name>}, any namespace
     * with exactly that path, any path containing the name.
     */
    public static ItemStack resolve(String name) {
        if (name == null || name.isBlank()) return null;
        String typed = name.trim().toLowerCase(Locale.ROOT);
        if (typed.contains(":")) {
            ResourceLocation id = ResourceLocation.tryParse(typed);
            return id == null ? null : stack(BuiltInRegistries.ITEM.get(id));
        }
        ResourceLocation vanilla = ResourceLocation.tryParse("minecraft:" + typed);
        ItemStack found = vanilla == null ? null : stack(BuiltInRegistries.ITEM.get(vanilla));
        if (found != null) return found;
        for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
            if (id.getPath().equals(typed) && (found = stack(BuiltInRegistries.ITEM.get(id))) != null) return found;
        }
        for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
            if (id.getPath().contains(typed) && (found = stack(BuiltInRegistries.ITEM.get(id))) != null) return found;
        }
        return null;
    }

    private static ItemStack stack(Item item) {
        return item == null || item == Items.AIR ? null : new ItemStack(item);
    }
}
