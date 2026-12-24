package com.zerog.neoessentials.shop;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A shop run by an NPC: an ordinary entity (an armor stand unless an admin picked another type)
 * that carries the shop's id in its persistent data. NPC shops are admin shops: they trade with
 * the server and have unlimited stock. Immutable, like {@link SignShop}.
 *
 * @param id         stays the same for the life of the shop; it is what the entity carries
 * @param entity     the entity in the world right now, which changes when it is respawned
 * @param owner      who created it, for the records only
 * @param entityType a registered entity type id, or null for the default armor stand
 * @param ai         whether a mob keeps its AI (it is held near its spawn point)
 * @param economy    kept from the old data; not used
 */
public record NpcShop(UUID id, UUID entity, String name, UUID owner, Spot spawn, String entityType, boolean ai,
                      List<Listing> listings, boolean economy, Sales sales) {
    public static final int MAX_LISTINGS = 54;

    /** Where the NPC stands. */
    public record Spot(String dimension, double x, double y, double z) {}

    /**
     * One slot of the shop: an item for sale, or a paid command (then {@code itemId} is just its icon).
     *
     * @param components  the item's data components as JSON, null for a plain item
     * @param buy         what a customer pays, or null when not for sale
     * @param sell        what a customer gets, or null when not bought (always null for a command)
     * @param quantity    items per trade
     * @param displayName {@code &}-coded name shown instead of the item's own, or null
     * @param commands    null for an item listing
     * @param permission  command listing only: node needed to buy, or null
     */
    public record Listing(String itemId, String components, BigDecimal buy, BigDecimal sell, int quantity, String displayName,
                          List<String> commands, boolean runAsPlayer, String permission) {
        public Listing {
            commands = commands == null ? null : List.copyOf(commands);
            if (commands != null) sell = null;
        }

        public static Listing item(String itemId, String components, BigDecimal buy, BigDecimal sell, int quantity) {
            return new Listing(itemId, components, buy, sell, quantity, null, null, false, null);
        }

        public static Listing command(String iconId, BigDecimal price, String command) {
            return new Listing(iconId, null, price, null, 1, null, List.of(command), false, null);
        }

        public boolean commandListing() { return commands != null; }
        public boolean forSale() { return buy != null && buy.signum() >= 0; }
        public boolean bought() { return !commandListing() && sell != null && sell.signum() >= 0; }

        public Listing withName(String name) {
            return new Listing(itemId, components, buy, sell, quantity, name, commands, runAsPlayer, permission);
        }

        public Listing withPrices(BigDecimal newBuy, BigDecimal newSell) {
            return new Listing(itemId, components, newBuy, newSell, quantity, displayName, commands, runAsPlayer, permission);
        }

        public Listing withCommands(List<String> newCommands) {
            return new Listing(itemId, components, buy, sell, quantity, displayName, newCommands, runAsPlayer, permission);
        }

        public Listing withRunAsPlayer(boolean asPlayer) {
            return new Listing(itemId, components, buy, sell, quantity, displayName, commands, asPlayer, permission);
        }

        public Listing withPermission(String node) {
            return new Listing(itemId, components, buy, sell, quantity, displayName, commands, runAsPlayer, node);
        }
    }

    public NpcShop {
        listings = List.copyOf(listings);
    }

    public String shortId() { return id.toString().substring(0, 8); }

    public NpcShop withListings(List<Listing> newListings) {
        return new NpcShop(id, entity, name, owner, spawn, entityType, ai, newListings, economy, sales);
    }

    public NpcShop withListing(int index, Listing listing) {
        List<Listing> changed = new ArrayList<>(listings);
        changed.set(index, listing);
        return withListings(changed);
    }

    public NpcShop plusListing(Listing listing) {
        List<Listing> changed = new ArrayList<>(listings);
        changed.add(listing);
        return withListings(changed);
    }

    public NpcShop withoutListing(int index) {
        List<Listing> changed = new ArrayList<>(listings);
        changed.remove(index);
        return withListings(changed);
    }

    public NpcShop withEntity(UUID newEntity) {
        return new NpcShop(id, newEntity, name, owner, spawn, entityType, ai, listings, economy, sales);
    }

    public NpcShop withType(String newType, boolean newAi) {
        return new NpcShop(id, entity, name, owner, spawn, newType, newAi, listings, economy, sales);
    }

    public NpcShop withSales(Sales newSales) {
        return new NpcShop(id, entity, name, owner, spawn, entityType, ai, listings, economy, newSales);
    }
}
