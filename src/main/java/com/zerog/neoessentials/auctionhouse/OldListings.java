package com.zerog.neoessentials.auctionhouse;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.storage.DataStore;
import com.zerog.neoessentials.storage.StoreReadException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reads the old auction house's records, without changing them. They are in the storage
 * collections {@code auction_listings} (for sale) and {@code auction_expired} (waiting to be
 * collected), keyed by listing id, each
 * {@code {"playeruuid", "owner", "nbt", "item", "count", "price", "secondsLeft"}}; {@code nbt} is
 * the item's components as JSON text, or empty.
 *
 * <p>The old timer only ran while the server did, so a listing ends {@code secondsLeft} after the
 * import. Lots keep their old ids, so an id a player was told still finds the same item.
 */
public final class OldListings {
    public static final String ACTIVE = "auction_listings";
    public static final String EXPIRED = "auction_expired";
    public static final String MARKER = "auction_listings+auction_expired";

    private OldListings() {}

    /** The item, made into the new format. Throws if the item can't be made. */
    public interface ItemConverter {
        Converted convert(String itemKey, int count, String nbt) throws Exception;
    }

    /** @param json the game's JSON for the whole stack; {@code name} is its display name */
    public record Converted(String json, String name) {}

    /**
     * @param lots        ready for {@link LotStore#importOnce}
     * @param broughtOver one line per lot, for the import report
     * @param problems    one line per record that could not be brought over, with the record itself
     */
    public record Found(List<Lot> lots, List<String> broughtOver, List<String> problems) {}

    /**
     * @throws StoreReadException if a collection could not be read; never taken for "no listings",
     *                            or the import would be marked done with nothing
     */
    public static Found read(DataStore store, Currency currency, ItemConverter items, Instant now) throws StoreReadException {
        return read(store.readAll(ACTIVE), store.readAll(EXPIRED), currency, items, now);
    }

    static Found read(Map<String, JsonObject> active, Map<String, JsonObject> expired, Currency currency, ItemConverter items, Instant now) {
        Map<Long, Lot> lots = new LinkedHashMap<>();
        List<String> brought = new ArrayList<>(), problems = new ArrayList<>();
        // Expired first: the old code removed a listing before writing it as expired, so a record
        // in both means it was on its way out.
        expired.forEach((key, record) -> one(EXPIRED, key, record, true, currency, items, now, lots, brought, problems));
        active.forEach((key, record) -> one(ACTIVE, key, record, false, currency, items, now, lots, brought, problems));
        return new Found(List.copyOf(lots.values()), brought, problems);
    }

    private static void one(String collection, String key, JsonObject record, boolean expired, Currency currency, ItemConverter items,
                            Instant now, Map<Long, Lot> lots, List<String> brought, List<String> problems) {
        String where = collection + "/" + key;
        try {
            long id = Long.parseLong(key);
            if (id < 1) throw new IllegalArgumentException("the id is not a positive number");
            if (lots.containsKey(id)) {
                problems.add(where + ": also in " + EXPIRED + ", brought over once from there: " + record);
                return;
            }
            UUID seller = UUID.fromString(record.get("playeruuid").getAsString());
            String sellerName = record.has("owner") && record.get("owner").isJsonPrimitive()
                ? record.get("owner").getAsString() : seller.toString().substring(0, 8);
            String itemKey = record.get("item").getAsString();
            int count = record.get("count").getAsInt();
            if (count < 1 || count > 99) throw new IllegalArgumentException("count " + count + " is not 1 to 99");
            BigDecimal priceAmount = record.get("price").getAsBigDecimal();
            long price = currency.toUnitsRounded(priceAmount);
            if (price < 1) throw new IllegalArgumentException("the price " + priceAmount + " is not above zero");
            long secondsLeft = record.has("secondsLeft") ? record.get("secondsLeft").getAsLong() : 0;
            String nbt = record.has("nbt") && record.get("nbt").isJsonPrimitive() ? record.get("nbt").getAsString() : "";
            Converted item;
            try {
                item = items.convert(itemKey, count, nbt);
            } catch (Exception e) {
                throw new IllegalArgumentException("the item can't be made (" + e.getMessage() + ")", e);
            }
            boolean waiting = expired || secondsLeft <= 0;
            Instant ends = waiting ? now : now.plusSeconds(secondsLeft);
            Lot lot = new Lot(id, 1, Lot.State.ACTIVE, seller, sellerName, item.json(), itemKey, count, item.name(),
                currency.id(), price, now, ends, null, null, null, where);
            if (waiting) lot = lot.waitingFor(seller, "expired");
            lots.put(id, lot);
            brought.add("#" + id + "  " + (waiting ? "to collect" : "for sale, " + secondsLeft + "s left") + "  " + count + "x " + itemKey
                + "  " + currency.format(price) + "  seller " + sellerName + " (" + seller + ")  from " + where);
        } catch (RuntimeException e) {
            problems.add(where + ": " + e.getMessage() + ": " + record);
        }
    }
}
