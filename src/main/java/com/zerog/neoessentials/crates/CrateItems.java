package com.zerog.neoessentials.crates;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.zerog.neoessentials.chat.RichTextFormatter;
import com.zerog.neoessentials.util.CompoundTagCompat;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Item stacks for crates: the JSON format of crates.json ({@code {item, count, components}}, as
 * the old code wrote it), key items, and the marker on display-only copies.
 */
public final class CrateItems {
    private static final Logger LOGGER = LoggerFactory.getLogger(CrateItems.class);
    /** On every key item: the crate it opens. The old key items carry only this. */
    static final String KEY_TAG = "neoessentials_crate_key";
    /** On key items made since the rewrite: the batch, see {@link CrateBook#mintKeyItems}. */
    static final String SERIAL_TAG = "neoessentials_crate_key_serial";
    /** On display copies in crate screens, which must never end up in an inventory. Same tag as before. */
    private static final String GHOST_TAG = "neoessentials_crate_ghost";

    private CrateItems() {}

    /** The stack described by the JSON, or empty if it names no known item. */
    public static ItemStack stack(JsonObject json, HolderLookup.Provider registries) {
        if (json == null || !json.has("item")) return ItemStack.EMPTY;
        try {
            Item item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(json.get("item").getAsString())).orElse(null);
            if (item == null) {
                LOGGER.error("Crate item {} is not a known item", json.get("item"));
                return ItemStack.EMPTY;
            }
            ItemStack stack = new ItemStack(item, json.has("count") ? json.get("count").getAsInt() : 1);
            if (json.has("components")) {
                DataComponentMap components = DataComponentMap.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, registries), json.get("components"))
                    .resultOrPartial(err -> LOGGER.error("Some components of crate item {} can't be read: {}", json.get("item"), err))
                    .orElse(DataComponentMap.EMPTY);
                stack.applyComponents(components);
            }
            return stack;
        } catch (RuntimeException e) {
            LOGGER.error("Crate item {} can't be read", json, e);
            return ItemStack.EMPTY;
        }
    }

    public static JsonObject json(ItemStack stack, HolderLookup.Provider registries) {
        JsonObject json = new JsonObject();
        if (stack.isEmpty()) return json;
        json.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        json.addProperty("count", stack.getCount());
        JsonElement components = DataComponentMap.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, registries), stack.getComponents())
            .resultOrPartial(err -> LOGGER.error("Some components of {} can't be saved: {}", stack, err)).orElse(null);
        if (components != null) json.add("components", components);
        return json;
    }

    // Key items

    /** Key items for a crate, with the crate's key name and lore filled in. */
    public static ItemStack keyItem(CrateDefinition crate, int count, String serial, HolderLookup.Provider registries) {
        ItemStack template = stack(crate.keyItem(), registries);
        // Never put the key tags on the shared empty stack.
        ItemStack stack = (template.isEmpty() ? new ItemStack(Items.TRIPWIRE_HOOK) : template).copyWithCount(count);
        stack.set(DataComponents.CUSTOM_NAME, RichTextFormatter.processTablistText(crate.keyName()));
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore != null) {
            List<Component> lines = new ArrayList<>();
            for (Component line : lore.lines()) lines.add(RichTextFormatter.processTablistText(line.getString()));
            stack.set(DataComponents.LORE, new ItemLore(lines));
        }
        CompoundTag tag = new CompoundTag();
        tag.putString(KEY_TAG, crate.id());
        tag.putString(SERIAL_TAG, serial);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    /** The crate a key item opens, or null if it isn't one. */
    public static String keyCrate(ItemStack stack) {
        String crate = tag(stack, KEY_TAG);
        return crate == null ? null : CrateState.id(crate);
    }

    /** The key item's batch, or null for a key item from before the rewrite. */
    public static String keySerial(ItemStack stack) { return tag(stack, SERIAL_TAG); }

    private static String tag(ItemStack stack, String key) {
        if (stack.isEmpty() || !stack.has(DataComponents.CUSTOM_DATA)) return null;
        CompoundTag tag = stack.get(DataComponents.CUSTOM_DATA).copyTag();
        if (!tag.contains(key)) return null;
        String value = CompoundTagCompat.getString(tag, key);
        return value.isEmpty() ? null : value;
    }

    // Display copies

    public static ItemStack ghost(ItemStack stack) {
        ItemStack copy = stack.copy();
        if (copy.isEmpty()) return copy;
        CompoundTag tag = copy.has(DataComponents.CUSTOM_DATA) ? copy.get(DataComponents.CUSTOM_DATA).copyTag() : new CompoundTag();
        tag.putBoolean(GHOST_TAG, true);
        copy.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return copy;
    }

    static boolean isGhost(ItemStack stack) {
        if (stack.isEmpty() || !stack.has(DataComponents.CUSTOM_DATA)) return false;
        return CompoundTagCompat.getBoolean(stack.get(DataComponents.CUSTOM_DATA).copyTag(), GHOST_TAG);
    }

    /**
     * Removes display copies from a player's inventory. Some client mods copy what a slot shows
     * straight into the inventory without taking it from the screen, which no screen can prevent.
     */
    static void sweep(ServerPlayer player) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (isGhost(inventory.getItem(i))) inventory.setItem(i, ItemStack.EMPTY);
        }
        if (isGhost(player.containerMenu.getCarried())) player.containerMenu.setCarried(ItemStack.EMPTY);
    }

    /**
     * Gives a stack, split into stacks the item allows. What doesn't fit is dropped at the
     * player's feet, as everywhere else in NeoEssentials.
     *
     * @return how many items were dropped
     */
    static int give(ServerPlayer player, ItemStack stack) {
        int dropped = 0;
        int max = Math.max(1, stack.getMaxStackSize());
        for (int left = stack.getCount(); left > 0; ) {
            int part = Math.min(max, left);
            ItemStack piece = stack.copyWithCount(part);
            left -= part;
            player.getInventory().add(piece);
            if (!piece.isEmpty()) {
                dropped += piece.getCount();
                player.drop(piece, false);
            }
        }
        return dropped;
    }
}
