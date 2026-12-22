package com.zerog.neoessentials.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.server.MinecraftServer;

import java.util.function.Consumer;

/**
 * An item's components (name, enchantments, dye, modded data) as JSON: the format kits, shops,
 * crates and the old auction house all store. One codec, so they can't drift apart.
 */
public final class ItemComponentsJson {
    private static volatile MinecraftServer server;

    private ItemComponentsJson() {}

    /** @throws IllegalStateException if some component can't be saved */
    public static JsonElement write(DataComponentMap components, HolderLookup.Provider registries) {
        return DataComponentMap.CODEC.encodeStart(registries.createSerializationContext(JsonOps.INSTANCE), components)
            .getOrThrow(IllegalStateException::new);
    }

    /** @throws IllegalArgumentException if any part can't be read; trading a lookalike would be worse */
    public static DataComponentMap read(JsonElement json, HolderLookup.Provider registries) {
        return DataComponentMap.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), json)
            .getOrThrow(IllegalArgumentException::new);
    }

    /** Reads what it can, for rewards where most of an item beats none; each problem goes to {@code problem}. */
    public static DataComponentMap readWhatCan(JsonElement json, HolderLookup.Provider registries, Consumer<String> problem) {
        return DataComponentMap.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), json)
            .resultOrPartial(problem).orElse(DataComponentMap.EMPTY);
    }

    // For kits, which load before the server has started and try again once it has.

    /** Called on ServerStarted. */
    public static void setServer(MinecraftServer s) { server = s; }

    public static boolean isServerBound() { return server != null; }

    public static JsonElement serialize(DataComponentMap components) {
        return write(components, registries());
    }

    public static DataComponentMap deserialize(JsonElement json) throws JsonParseException {
        try {
            return read(json, registries());
        } catch (IllegalArgumentException e) {
            throw new JsonParseException("Failed to deserialize DataComponentMap: " + e.getMessage(), e);
        }
    }

    private static HolderLookup.Provider registries() {
        MinecraftServer s = server;
        if (s == null) throw new IllegalStateException("The server has not started yet");
        return s.registryAccess();
    }
}
