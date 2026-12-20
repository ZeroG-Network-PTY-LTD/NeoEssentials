package com.zerog.neoessentials.money;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.storage.StoreReadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the server pays per item for {@code /sell} ({@code /worth}, {@code /setworth}). Keyed by item
 * id such as {@code minecraft:diamond}. Stored as {@code bank_item_prices}, one record per item with
 * the price as a decimal string. Prices may have more decimals than the currency; a sale is rounded
 * down to whole units.
 */
public final class Prices {
    private static final Logger LOGGER = LoggerFactory.getLogger(Prices.class);
    static final String COLLECTION = "bank_item_prices";

    private final Map<String, BigDecimal> prices = new ConcurrentHashMap<>();
    private final Saves saves;

    /** @throws StoreReadException if the stored prices could not be read; the economy must not run on guesses */
    Prices(Saves saves) throws StoreReadException {
        this.saves = saves;
        saves.store().readAll(COLLECTION).forEach((id, record) -> {
            try {
                prices.put(normalize(id), new BigDecimal(record.get("price").getAsString()));
            } catch (RuntimeException e) {
                LOGGER.error("Unreadable item price {}: {}. That item has no price.", id, record);
            }
        });
    }

    public Optional<BigDecimal> of(String itemId) { return Optional.ofNullable(prices.get(normalize(itemId))); }

    /** A price of zero or less removes it, as {@code /setworth} always did. */
    public void set(String itemId, BigDecimal price) {
        String id = normalize(itemId);
        if (price.signum() <= 0) {
            remove(id);
            return;
        }
        prices.put(id, price);
        JsonObject record = new JsonObject();
        record.addProperty("price", price.stripTrailingZeros().toPlainString());
        saves.put(COLLECTION, id, record);
    }

    public boolean remove(String itemId) {
        String id = normalize(itemId);
        if (prices.remove(id) == null) return false;
        saves.delete(COLLECTION, id);
        return true;
    }

    public Map<String, BigDecimal> all() { return new TreeMap<>(prices); }

    /** Brings in old prices, keeping any that already exist here. */
    int importOld(Map<String, BigDecimal> old) {
        int added = 0;
        for (Map.Entry<String, BigDecimal> e : old.entrySet()) {
            if (prices.containsKey(normalize(e.getKey())) || e.getValue().signum() <= 0) continue;
            set(e.getKey(), e.getValue());
            added++;
        }
        return added;
    }

    /** Lower case with a namespace, {@code diamond} becomes {@code minecraft:diamond}. */
    static String normalize(String id) {
        String s = id.trim().toLowerCase(Locale.ROOT);
        return s.contains(":") ? s : "minecraft:" + s;
    }
}
