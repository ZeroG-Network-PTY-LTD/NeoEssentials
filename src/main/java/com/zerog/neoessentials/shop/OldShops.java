package com.zerog.neoessentials.shop;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zerog.neoessentials.storage.DataStore;

import com.zerog.neoessentials.util.Place;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static com.zerog.neoessentials.shop.ShopJson.optText;

/**
 * Reads the shops the old shop code left behind, without changing any of it: the
 * {@code chest_shops} and {@code npc_shops} collections (JSON, YAML or MySQL, whatever the
 * server uses), or, when a collection is really empty, the older single files the old code still
 * migrated ({@code neoessentials/shops.json} and {@code config/neoessentials/npc_shops.json}).
 * A collection or file that can't be read throws, so it is never taken for "no shops".
 */
final class OldShops {
    private OldShops() {}

    static final String OLD_SIGNS = "chest_shops";
    static final String OLD_NPCS = "npc_shops";

    /**
     * @param values   what could be read, by sign key or shop id
     * @param problems one line per record that could not be brought over, with the record itself
     * @param notes    records brought over with a change, and why
     */
    record Found<T>(String source, Map<String, T> values, List<String> problems, List<String> notes) {}

    static Found<SignShop> signs(DataStore store, Path legacyFile) throws IOException {
        Map<String, JsonObject> records = store.readAll(OLD_SIGNS);
        String source = "the " + OLD_SIGNS + " storage collection";
        List<String> problems = new ArrayList<>();
        if (records.isEmpty()) {
            records = legacyList(legacyFile, problems);
            source = "the old file " + legacyFile.getFileName();
        }
        Map<String, SignShop> shops = new LinkedHashMap<>();
        List<String> notes = new ArrayList<>();
        records.forEach((id, record) -> {
            try {
                SignShop shop = sign(record, notes);
                if (shops.containsKey(shop.key())) {
                    problems.add(id + ": a second record for the sign at " + shop.key() + ", only the first is used: " + record);
                } else {
                    shops.put(shop.key(), shop);
                }
            } catch (RuntimeException e) {
                problems.add(id + ": " + e.getMessage() + ": " + record);
            }
        });
        return new Found<>(source, shops, problems, notes);
    }

    static Found<NpcShop> npcs(DataStore store, Path legacyFile) throws IOException {
        Map<String, JsonObject> records = store.readAll(OLD_NPCS);
        String source = "the " + OLD_NPCS + " storage collection";
        List<String> problems = new ArrayList<>();
        if (records.isEmpty()) {
            records = legacyList(legacyFile, problems);
            source = "the old file " + legacyFile.getFileName();
        }
        Map<String, NpcShop> shops = new LinkedHashMap<>();
        List<String> notes = new ArrayList<>();
        records.forEach((id, record) -> {
            try {
                NpcShop shop = npc(id, record, problems, notes);
                if (shops.containsKey(shop.id().toString())) {
                    problems.add(id + ": a second record for NPC shop " + shop.id() + ", only the first is used: " + record);
                } else {
                    shops.put(shop.id().toString(), shop);
                }
            } catch (RuntimeException e) {
                problems.add(id + ": " + e.getMessage() + ": " + record);
            }
        });
        return new Found<>(source, shops, problems, notes);
    }

    /** One {@code chest_shops} record, in the shape the old {@code ShopManager} wrote. */
    static SignShop sign(JsonObject o, List<String> notes) {
        String dimension = optText(o, "signDimension");
        if (dimension == null) throw new IllegalArgumentException("signDimension is missing");
        Place sign = new Place(dimension, integer(o, "signX"), integer(o, "signY"), integer(o, "signZ"));
        String ownerText = optText(o, "ownerUUID");
        UUID owner = ownerText == null ? null : UUID.fromString(ownerText);
        String ownerName = optText(o, "ownerName");
        String type = optText(o, "shopType");
        boolean admin = type == null ? owner == null || isAdminName(ownerName) : switch (type) {
            case "SIGN_ADMIN" -> true;
            case "SIGN_PLAYER" -> false;
            default -> throw new IllegalArgumentException("shopType " + type + " is not a sign shop");
        };
        if (!admin && owner == null) throw new IllegalArgumentException("a player shop without ownerUUID");

        SignShop.CommandSale commands = null;
        if (o.has("commands") && o.get("commands").isJsonArray()) {
            String label = optText(o, "commandLabel");
            commands = new SignShop.CommandSale(ShopJson.strings(o.getAsJsonArray("commands")),
                o.has("runAsPlayer") && o.get("runAsPlayer").getAsBoolean(), optText(o, "requiredPermission"),
                label == null || label.isBlank() ? "Command" : label);
        }
        int quantity = o.has("quantity") ? o.get("quantity").getAsInt() : 0;
        if (commands != null) quantity = 1;
        if (quantity < 1 || quantity > SignText.MAX_QUANTITY) throw new IllegalArgumentException("quantity " + quantity + " is not 1 to " + SignText.MAX_QUANTITY);

        BigDecimal buy = price(o, "buyPrice");
        BigDecimal sell = price(o, "sellPrice");
        boolean pending = o.has("itemPending") && o.get("itemPending").getAsBoolean();
        String item = pending || commands != null ? null : optText(o, "itemId");
        if (!pending && commands == null && item == null) {
            notes.add(sign.key() + ": had no item and was not waiting for one; it now waits for the owner to right-click it with the item");
        }
        String components = optText(o, "itemNbt");
        if (components != null && components.isBlank() || item == null) components = null;

        Place chest = null;
        if (o.has("hasChest") && o.get("hasChest").getAsBoolean()) {
            String chestDimension = optText(o, "chestDimension");
            chest = new Place(chestDimension != null ? chestDimension : dimension, integer(o, "chestX"), integer(o, "chestY"), integer(o, "chestZ"));
        }
        if (admin && chest != null) {
            notes.add(sign.key() + ": admin shop had a chest at " + chest.key() + "; admin shops have unlimited stock, so it is no longer linked");
            chest = null;
        }
        if (!admin && chest == null) notes.add(sign.key() + ": player shop without a chest; it can't trade until it is made again");

        SignShop.Hologram hologram = new SignShop.Hologram(o.has("hologramEnabled") && o.get("hologramEnabled").getAsBoolean(),
            decimal(o, "hologramOffsetX", 0.5), decimal(o, "hologramOffsetY", 1.8), decimal(o, "hologramOffsetZ", 0.5));
        Sales sales = new Sales(longValue(o, "totalSalesCount"), BigDecimal.valueOf(longValue(o, "totalRevenueCents"), 2),
            longValue(o, "lastSaleTimestamp"));
        return new SignShop(sign, admin ? null : owner, admin ? SignShop.ADMIN_NAME : ownerName == null ? "?" : ownerName,
            quantity, buy, sell, item, components, chest, commands, hologram, sales, integer(o, "stockLowThreshold"));
    }

    /** One {@code npc_shops} record, in the shape the old {@code ShopEntityManager} wrote. */
    static NpcShop npc(String recordId, JsonObject o, List<String> problems, List<String> notes) {
        String idText = optText(o, "shopId");
        if (idText == null) idText = recordId;
        UUID id = UUID.fromString(idText);
        String entity = optText(o, "entityUUID");
        String owner = optText(o, "ownerUUID");
        String name = optText(o, "shopName");
        if (name == null || name.isBlank()) {
            name = "NPC Shop";
            notes.add(id + ": had no name, now called NPC Shop");
        }
        String dimension = optText(o, "dimension");
        if (dimension == null) {
            dimension = "minecraft:overworld";
            notes.add(id + ": had no dimension, now minecraft:overworld");
        }
        List<NpcShop.Listing> listings = new ArrayList<>();
        if (o.has("listings") && o.get("listings").isJsonArray()) {
            int slot = 0;
            for (JsonElement e : o.getAsJsonArray("listings")) {
                slot++;
                try {
                    listings.add(listing(e.getAsJsonObject(), id + " slot " + slot, notes));
                } catch (RuntimeException bad) {
                    // Only this listing stays behind; the rest of the shop comes over.
                    problems.add(id + " slot " + slot + ": " + bad.getMessage() + ": " + e);
                }
            }
        }
        double x = decimal(o, "spawnX", 0), y = decimal(o, "spawnY", 0), z = decimal(o, "spawnZ", 0);
        return new NpcShop(id, entity == null ? null : UUID.fromString(entity), name, owner == null ? null : UUID.fromString(owner),
            new NpcShop.Spot(dimension, x, y, z), blankToNull(optText(o, "entityTypeId")), o.has("aiEnabled") && o.get("aiEnabled").getAsBoolean(),
            listings, !o.has("economyEnabled") || o.get("economyEnabled").getAsBoolean(),
            new Sales(longValue(o, "totalSalesCount"), BigDecimal.valueOf(longValue(o, "totalRevenueCents"), 2), 0));
    }

    private static NpcShop.Listing listing(JsonObject lo, String where, List<String> notes) {
        String item = optText(lo, "itemId");
        if (item == null) throw new IllegalArgumentException("itemId is missing");
        List<String> commands = lo.has("commands") && lo.get("commands").isJsonArray() ? ShopJson.strings(lo.getAsJsonArray("commands")) : null;
        int quantity = lo.has("quantity") ? lo.get("quantity").getAsInt() : 0;
        if (quantity < 1) {
            notes.add(where + ": quantity " + quantity + " is now 1");
            quantity = 1;
        }
        BigDecimal buy = optAmount(lo, "buyPrice");
        BigDecimal sell = optAmount(lo, "sellPrice");
        return new NpcShop.Listing(item, blankToNull(optText(lo, "itemNbt")), buy, sell, quantity, optText(lo, "displayName"),
            commands, lo.has("runAsPlayer") && lo.get("runAsPlayer").getAsBoolean(), optText(lo, "permission"));
    }

    /** The old code accepted {@code Admin Shop} and {@code [Admin Shop]}, any case. */
    static boolean isAdminName(String line) {
        if (line == null) return false;
        String s = line.trim();
        if (s.length() >= 2 && s.startsWith("[") && s.endsWith("]")) s = s.substring(1, s.length() - 1).trim();
        return SignShop.ADMIN_NAME.toLowerCase(Locale.ROOT).equals(s.toLowerCase(Locale.ROOT));
    }

    /** A sign price: absent means off; below zero can't be used. */
    private static BigDecimal price(JsonObject o, String key) {
        BigDecimal value = optAmount(o, key);
        if (value != null && value.signum() < 0) throw new IllegalArgumentException(key + " is below zero");
        return value;
    }

    private static BigDecimal optAmount(JsonObject o, String key) {
        String value = optText(o, key);
        return value == null ? null : new BigDecimal(value);
    }

    private static int integer(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsInt() : 0;
    }

    private static long longValue(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsLong() : 0;
    }

    private static double decimal(JsonObject o, String key, double fallback) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsDouble() : fallback;
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s; }

    /**
     * A JSON list of records from before the DataStore; the records are numbered from 1.
     *
     * @throws IOException if the file exists but can't be read or is not a list
     */
    private static Map<String, JsonObject> legacyList(Path file, List<String> problems) throws IOException {
        Map<String, JsonObject> records = new LinkedHashMap<>();
        if (!Files.exists(file)) return records;
        JsonArray list;
        try {
            list = JsonParser.parseString(Files.readString(file)).getAsJsonArray();
        } catch (IOException | RuntimeException e) {
            throw new IOException("the old file " + file.toAbsolutePath() + " could not be read (" + e.getMessage()
                + "). Fix it, or move it away if it holds nothing worth keeping", e);
        }
        int n = 0;
        for (JsonElement e : list) {
            n++;
            if (e.isJsonObject()) records.put(file.getFileName() + " #" + n, e.getAsJsonObject());
            else problems.add(file.getFileName() + " #" + n + ": not a record: " + e);
        }
        return records;
    }
}
