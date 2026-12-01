package com.zerog.neoessentials.shop.csv;

import com.zerog.neoessentials.shop.ShopManager;
import com.zerog.neoessentials.shop.model.ShopData;
import com.zerog.neoessentials.shop.model.ShopType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Applies a list of {@link ShopCsvSerializer.CsvRow} rows to the live {@link ShopManager}.
 *
 * <p><b>Behaviour:</b>
 * <ul>
 *   <li>Rows with {@code shop_type=SIGN_ADMIN} (or blank) update prices on the first matching
 *       admin shop by item ID, or create a new virtual admin-shop record if none exists.</li>
 *   <li>Player shops are never auto-created from CSV; only prices on existing shops are updated.</li>
 * </ul>
 */
public class ShopCsvImporter {

    private static final Logger LOGGER = LoggerFactory.getLogger(ShopCsvImporter.class);

    private ShopCsvImporter() {}

    public record ImportSummary(int updated, int created, int skipped, String details) {}

    /**
     * Apply the given CSV rows to the live shop data.
     *
     * @param rows    rows returned by {@link ShopCsvSerializer#importRows(String)}
     * @param createNew when true, admin-shop rows with no matching existing shop create a new
     *                  in-memory shop entry (position will be 0,0,0 — useful for price sheets)
     * @return summary of what happened
     */
    public static ImportSummary apply(List<ShopCsvSerializer.CsvRow> rows, boolean createNew) {
        int updated = 0, created = 0, skipped = 0;
        StringBuilder details = new StringBuilder();

        // Index all existing shops by item id once up front, instead of re-scanning the full
        // shop list for every CSV row (O(rows * shops), run on the main thread via
        // ShopEndpoint.handleCsvImport's CompletableFuture.supplyAsync(..., server)). Newly
        // created admin shops are added into this same index below, so a later row for the
        // same item still finds it instead of scanning the live shop list again.
        Map<String, List<ShopData>> byItemId = new HashMap<>();
        for (ShopData s : ShopManager.getInstance().getAllShops()) {
            byItemId.computeIfAbsent(s.itemId.toLowerCase(), k -> new ArrayList<>()).add(s);
        }

        for (ShopCsvSerializer.CsvRow row : rows) {
            boolean isAdmin = row.shopType() == null
                    || row.shopType().isBlank()
                    || row.shopType().equalsIgnoreCase("SIGN_ADMIN");
            List<ShopData> candidates = byItemId.get(row.itemId().toLowerCase());

            if (!isAdmin) {
                // Player shops: only update prices if a matching shop exists
                ShopData found = null;
                if (candidates != null) {
                    for (ShopData s : candidates) {
                        if (!s.isAdminShop()) { found = s; break; }
                    }
                }
                if (found != null) {
                    if (row.buyPrice()  != null) found.buyPrice  = row.buyPrice();
                    if (row.sellPrice() != null) found.sellPrice = row.sellPrice();
                    ShopManager.getInstance().registerShop(found);
                    updated++;
                } else {
                    skipped++;
                    NeoLog.debug(LOGGER, LogCategory.GENERAL, "[CSV] Skipped player-shop row for {} (no match)", row.itemId());
                }
                continue;
            }

            // Admin shop: find first existing admin shop for this item
            ShopData existing = null;
            if (candidates != null) {
                for (ShopData s : candidates) {
                    if (s.isAdminShop()) { existing = s; break; }
                }
            }

            if (existing != null) {
                if (row.buyPrice()  != null) existing.buyPrice  = row.buyPrice();
                if (row.sellPrice() != null) existing.sellPrice = row.sellPrice();
                ShopManager.getInstance().registerShop(existing);
                updated++;
            } else if (createNew) {
                ShopData neo = new ShopData();
                neo.shopType     = ShopType.SIGN_ADMIN;
                neo.ownerName    = ShopData.ADMIN_SHOP_NAME;
                neo.ownerUUID    = null;
                neo.itemId       = row.itemId();
                neo.quantity     = Math.max(1, row.quantity());
                neo.buyPrice     = row.buyPrice();
                neo.sellPrice    = row.sellPrice();
                // Admin shops created from CSV have no physical sign, so there's no real
                // block position to key them by. Every such row previously got the exact
                // same fake "minecraft:overworld"@0,0,0 key, which made toKey() collide and
                // each registerShop() overwrite the previous new row - only the last imported
                // item actually survived even though every row was reported as "created".
                // Encode the item id into the (otherwise-unused, since hasChest=false and no
                // real sign exists) signDimension field so each new admin-shop row still gets
                // a unique toKey() per item.
                neo.signDimension = "neoessentials:csvimport/" + row.itemId();
                neo.signX = neo.signY = neo.signZ = 0;
                neo.hasChest = false;
                ShopManager.getInstance().registerShop(neo);
                byItemId.computeIfAbsent(neo.itemId.toLowerCase(), k -> new ArrayList<>()).add(neo);
                details.append(" ").append(neo.itemId);
                created++;
            } else {
                skipped++;
            }
        }

        String msg = String.format("Updated=%d Created=%d Skipped=%d%s",
                updated, created, skipped, details.length() > 0 ? " (new:" + details + ")" : "");
        NeoLog.info(LOGGER, LogCategory.GENERAL, "[ChestShop] CSV import: {}", msg);
        return new ImportSummary(updated, created, skipped, msg);
    }
}

