package com.zerog.neoessentials.shop;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.zerog.neoessentials.util.Place;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * How shops are stored in the {@code shop_signs} and {@code shop_npcs} collections. Prices are
 * decimal strings so no rounding happens on the way. Reading throws on anything it can't use,
 * so the caller can report the record instead of guessing.
 */
final class ShopJson {
    private ShopJson() {}

    static JsonObject write(SignShop s) {
        JsonObject o = new JsonObject();
        o.addProperty("sign", s.sign().key());
        if (s.owner() != null) o.addProperty("owner", s.owner().toString());
        o.addProperty("ownerName", s.ownerName());
        o.addProperty("quantity", s.quantity());
        if (s.buy() != null) o.addProperty("buy", s.buy().toPlainString());
        if (s.sell() != null) o.addProperty("sell", s.sell().toPlainString());
        if (s.item() != null) o.addProperty("item", s.item());
        if (s.components() != null) o.addProperty("components", s.components());
        if (s.chest() != null) o.addProperty("chest", s.chest().key());
        if (s.commands() != null) {
            JsonObject c = new JsonObject();
            c.add("commands", strings(s.commands().commands()));
            c.addProperty("runAsPlayer", s.commands().runAsPlayer());
            if (s.commands().permission() != null) c.addProperty("permission", s.commands().permission());
            c.addProperty("label", s.commands().label());
            o.add("command", c);
        }
        JsonObject h = new JsonObject();
        h.addProperty("enabled", s.hologram().enabled());
        h.addProperty("x", s.hologram().x());
        h.addProperty("y", s.hologram().y());
        h.addProperty("z", s.hologram().z());
        o.add("hologram", h);
        o.add("sales", sales(s.sales()));
        o.addProperty("lowStockAt", s.lowStockAt());
        if (!s.neighbours().isEmpty()) {
            JsonArray neighbours = new JsonArray();
            for (SignShop.Neighbour n : s.neighbours()) {
                JsonObject no = new JsonObject();
                no.addProperty("pos", n.pos().key());
                no.addProperty("block", n.block());
                no.addProperty("linked", n.linked());
                neighbours.add(no);
            }
            o.add("neighbours", neighbours);
        }
        return o;
    }

    /**
     * The blocks the owner placed against the storage block. Records saved before links existed
     * have none. One that can't be read is left out, not the whole shop: it only costs a link.
     */
    private static List<SignShop.Neighbour> readNeighbours(JsonObject o) {
        List<SignShop.Neighbour> list = new ArrayList<>();
        JsonElement e = o.get("neighbours");
        if (e == null || !e.isJsonArray()) return list;
        for (JsonElement item : e.getAsJsonArray()) {
            try {
                JsonObject no = item.getAsJsonObject();
                list.add(new SignShop.Neighbour(place(text(no, "pos")), text(no, "block"), no.has("linked") && no.get("linked").getAsBoolean()));
            } catch (RuntimeException unreadable) {
                // Skipped: the owner links the block again.
            }
        }
        return list;
    }

    static SignShop readSign(JsonObject o) {
        Place sign = place(text(o, "sign"));
        String chestKey = optText(o, "chest");
        SignShop.CommandSale commands = null;
        if (o.has("command")) {
            JsonObject c = o.getAsJsonObject("command");
            commands = new SignShop.CommandSale(strings(c.getAsJsonArray("commands")), c.get("runAsPlayer").getAsBoolean(),
                optText(c, "permission"), text(c, "label"));
        }
        JsonObject h = o.getAsJsonObject("hologram");
        String owner = optText(o, "owner");
        return new SignShop(sign, owner == null ? null : UUID.fromString(owner), text(o, "ownerName"), o.get("quantity").getAsInt(),
            optAmount(o, "buy"), optAmount(o, "sell"), optText(o, "item"), optText(o, "components"),
            chestKey == null ? null : place(chestKey), commands,
            new SignShop.Hologram(h.get("enabled").getAsBoolean(), h.get("x").getAsDouble(), h.get("y").getAsDouble(), h.get("z").getAsDouble()),
            readSales(o.getAsJsonObject("sales")), o.get("lowStockAt").getAsInt(), readNeighbours(o));
    }

    static JsonObject write(NpcShop n) {
        JsonObject o = new JsonObject();
        o.addProperty("id", n.id().toString());
        if (n.entity() != null) o.addProperty("entity", n.entity().toString());
        o.addProperty("name", n.name());
        if (n.owner() != null) o.addProperty("owner", n.owner().toString());
        JsonObject spawn = new JsonObject();
        spawn.addProperty("dimension", n.spawn().dimension());
        spawn.addProperty("x", n.spawn().x());
        spawn.addProperty("y", n.spawn().y());
        spawn.addProperty("z", n.spawn().z());
        o.add("spawn", spawn);
        if (n.entityType() != null) o.addProperty("entityType", n.entityType());
        o.addProperty("ai", n.ai());
        o.addProperty("economy", n.economy());
        o.add("sales", sales(n.sales()));
        JsonArray listings = new JsonArray();
        for (NpcShop.Listing l : n.listings()) {
            JsonObject lo = new JsonObject();
            lo.addProperty("item", l.itemId());
            if (l.components() != null) lo.addProperty("components", l.components());
            if (l.buy() != null) lo.addProperty("buy", l.buy().toPlainString());
            if (l.sell() != null) lo.addProperty("sell", l.sell().toPlainString());
            lo.addProperty("quantity", l.quantity());
            if (l.displayName() != null) lo.addProperty("name", l.displayName());
            if (l.commands() != null) lo.add("commands", strings(l.commands()));
            lo.addProperty("runAsPlayer", l.runAsPlayer());
            if (l.permission() != null) lo.addProperty("permission", l.permission());
            listings.add(lo);
        }
        o.add("listings", listings);
        return o;
    }

    static NpcShop readNpc(JsonObject o) {
        JsonObject spawn = o.getAsJsonObject("spawn");
        List<NpcShop.Listing> listings = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("listings")) {
            JsonObject lo = e.getAsJsonObject();
            listings.add(new NpcShop.Listing(text(lo, "item"), optText(lo, "components"), optAmount(lo, "buy"), optAmount(lo, "sell"),
                lo.get("quantity").getAsInt(), optText(lo, "name"), lo.has("commands") ? strings(lo.getAsJsonArray("commands")) : null,
                lo.get("runAsPlayer").getAsBoolean(), optText(lo, "permission")));
        }
        String entity = optText(o, "entity");
        String owner = optText(o, "owner");
        return new NpcShop(UUID.fromString(text(o, "id")), entity == null ? null : UUID.fromString(entity), text(o, "name"),
            owner == null ? null : UUID.fromString(owner),
            new NpcShop.Spot(text(spawn, "dimension"), spawn.get("x").getAsDouble(), spawn.get("y").getAsDouble(), spawn.get("z").getAsDouble()),
            optText(o, "entityType"), o.get("ai").getAsBoolean(), listings, o.get("economy").getAsBoolean(),
            readSales(o.getAsJsonObject("sales")));
    }

    private static JsonObject sales(Sales s) {
        JsonObject o = new JsonObject();
        o.addProperty("count", s.count());
        o.addProperty("revenue", s.revenue().toPlainString());
        o.addProperty("last", s.last());
        return o;
    }

    private static Sales readSales(JsonObject o) {
        return new Sales(o.get("count").getAsLong(), new BigDecimal(o.get("revenue").getAsString()), o.get("last").getAsLong());
    }

    static Place place(String key) {
        return Place.parse(key).orElseThrow(() -> new IllegalArgumentException("not a block position: " + key));
    }

    static JsonArray strings(List<String> list) {
        JsonArray a = new JsonArray();
        list.forEach(a::add);
        return a;
    }

    static List<String> strings(JsonArray array) {
        List<String> list = new ArrayList<>();
        for (JsonElement e : array) list.add(e.getAsString());
        return list;
    }

    /** A value that must be there. */
    static String text(JsonObject o, String key) {
        String value = optText(o, key);
        if (value == null) throw new IllegalArgumentException(key + " is missing");
        return value;
    }

    /** Null when absent or JSON null. */
    static String optText(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    static BigDecimal optAmount(JsonObject o, String key) {
        String value = optText(o, key);
        return value == null ? null : new BigDecimal(value);
    }
}
