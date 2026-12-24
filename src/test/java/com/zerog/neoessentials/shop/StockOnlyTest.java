package com.zerog.neoessentials.shop;

import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The stock-only view that automation gets of a shop's storage on 26.2 (NeoForge's
 * {@code ResourceHandler<ItemResource>}): nothing comes out, and an empty resource never goes in.
 * Which items go in needs real items and a running server, so it is checked live
 * (docs/economy-rewrite.md, "The 26.2.x port").
 */
class StockOnlyTest {
    @TempDir Path dir;

    /** A storage block's real handler that only counts what is asked of it. */
    static final class Real implements ResourceHandler<ItemResource> {
        int inserts;
        int extracts;

        @Override public int size() { return 27; }
        @Override public ItemResource getResource(int index) { return null; }
        @Override public long getAmountAsLong(int index) { return index == 3 ? 12 : 0; }
        @Override public long getCapacityAsLong(int index, ItemResource resource) { return 64; }
        @Override public boolean isValid(int index, ItemResource resource) { return true; }
        @Override public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) { inserts++; return amount; }
        @Override public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) { extracts++; return amount; }
    }

    @Test void nothingComesOutAndTheSlotsReadAsTheyAre() {
        Shops shops = new Shops(new com.zerog.neoessentials.storage.JsonFileDataStore(dir.toFile()), new Shops.Loaded(Map.of(), Map.of(), List.of()));
        try {
            Real real = new Real();
            ShopChestGuard.StockOnly view = new ShopChestGuard.StockOnly(real, shops, null, null);
            for (int slot = 0; slot < real.size(); slot++) {
                assertEquals(0, view.extract(slot, null, 64, null), "slot " + slot + " gives nothing");
            }
            assertEquals(0, real.extracts, "the real handler is never asked to give items");
            assertEquals(27, view.size());
            assertEquals(12, view.getAmountAsLong(3), "automation still sees how much is there");
            assertEquals(64, view.getCapacityAsLong(3, null));
        } finally {
            shops.close();
        }
    }

    @Test void anEmptyResourceIsNeverTakenIn() {
        Shops shops = new Shops(new com.zerog.neoessentials.storage.JsonFileDataStore(dir.toFile()), new Shops.Loaded(Map.of(), Map.of(), List.of()));
        try {
            Real real = new Real();
            ShopChestGuard.StockOnly view = new ShopChestGuard.StockOnly(real, shops, null, null);
            assertEquals(0, view.insert(0, ItemResource.EMPTY, 5, null), "an empty resource goes nowhere");
            assertEquals(0, view.insert(0, ItemResource.EMPTY, 0, null));
            assertFalse(view.isValid(0, ItemResource.EMPTY));
            assertEquals(0, real.inserts, "the real handler is never asked to take items");
        } finally {
            shops.close();
        }
    }
}
