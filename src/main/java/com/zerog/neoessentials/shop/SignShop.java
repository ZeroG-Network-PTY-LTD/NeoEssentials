package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.util.Place;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * A shop sign. Immutable: a change makes a new one, which {@link Shops} stores. That way the
 * dashboard and other threads can read shops while the game changes them.
 *
 * <p>Kinds: an admin shop has no owner and trades with the server (unlimited stock, money is
 * created and destroyed). A player shop has an owner and a chest, and trades with the owner.
 * A command shop is an admin shop that runs commands instead of handing over an item.
 *
 * @param owner      the owner, or null for an admin shop
 * @param ownerName  shown on line 1 of the sign
 * @param quantity   items per trade (1 for a command shop)
 * @param buy        what a customer pays per trade, or null if the shop does not sell
 * @param sell       what a customer gets per trade, or null if the shop does not buy
 * @param item       item id such as {@code minecraft:diamond}; null while the owner still has to
 *                   pick the item (a {@code ?} sign) and for command shops
 * @param components the item's data components as JSON, null for a plain item
 * @param chest      the stock chest of a player shop, null for admin shops
 * @param commands   set for command shops only
 * @param lowStockAt tell the owner when stock drops to this; 0 means the server default
 * @param neighbours blocks with a block entity the owner placed right against the storage block
 *                   after the shop was made, and whether each is linked (may take items out);
 *                   empty for admin shops and for records saved before links existed
 */
public record SignShop(Place sign, UUID owner, String ownerName, int quantity, BigDecimal buy, BigDecimal sell,
                       String item, String components, Place chest, CommandSale commands, Hologram hologram,
                       Sales sales, int lowStockAt, List<Neighbour> neighbours) {

    public static final String ADMIN_NAME = "Admin Shop";

    public SignShop {
        neighbours = neighbours == null ? List.of() : List.copyOf(neighbours);
    }

    /** A shop with no neighbour blocks recorded, as every shop was before links existed. */
    public SignShop(Place sign, UUID owner, String ownerName, int quantity, BigDecimal buy, BigDecimal sell,
                    String item, String components, Place chest, CommandSale commands, Hologram hologram,
                    Sales sales, int lowStockAt) {
        this(sign, owner, ownerName, quantity, buy, sell, item, components, chest, commands, hologram, sales, lowStockAt, List.of());
    }

    /**
     * A block the owner placed against the shop's storage block.
     *
     * @param pos    where it is
     * @param block  its block id when it was placed, so a block swapped in some other way is not trusted
     * @param linked the owner linked it: it may take items out of the storage, through the item
     *               handler, from its own side
     */
    public record Neighbour(Place pos, String block, boolean linked) {
        public Neighbour withLinked(boolean now) { return new Neighbour(pos, block, now); }
    }

    /** What a {@code [Command]} sign runs. {@code label} is what is bought, from line 4. */
    public record CommandSale(List<String> commands, boolean runAsPlayer, String permission, String label) {
        public CommandSale { commands = List.copyOf(commands); }
    }

    /** The optional floating text above the sign, placed at the sign plus this offset. */
    public record Hologram(boolean enabled, double x, double y, double z) {
        public static final Hologram OFF = new Hologram(false, 0.5, 1.8, 0.5);
        public static final double MAX_OFFSET = 16;

        public Hologram {
            x = clamp(x);
            y = clamp(y);
            z = clamp(z);
        }

        private static double clamp(double v) { return Double.isFinite(v) ? Math.max(-MAX_OFFSET, Math.min(MAX_OFFSET, v)) : 0; }
    }

    public boolean admin() { return owner == null; }
    public boolean commandShop() { return commands != null; }
    public boolean pending() { return item == null && commands == null; }
    public boolean buys() { return sell != null; }
    public boolean sells() { return buy != null; }
    public boolean ownedBy(UUID player) { return owner != null && owner.equals(player); }
    public String key() { return sign.key(); }

    public SignShop withPrices(BigDecimal newBuy, BigDecimal newSell) {
        return new SignShop(sign, owner, ownerName, quantity, newBuy, newSell, item, components, chest, commands, hologram, sales, lowStockAt, neighbours);
    }

    public SignShop withQuantity(int newQuantity) {
        return new SignShop(sign, owner, ownerName, newQuantity, buy, sell, item, components, chest, commands, hologram, sales, lowStockAt, neighbours);
    }

    public SignShop withItem(String newItem, String newComponents) {
        return new SignShop(sign, owner, ownerName, quantity, buy, sell, newItem, newComponents, chest, commands, hologram, sales, lowStockAt, neighbours);
    }

    public SignShop withCommands(CommandSale newCommands) {
        return new SignShop(sign, owner, ownerName, quantity, buy, sell, item, components, chest, newCommands, hologram, sales, lowStockAt, neighbours);
    }

    public SignShop withHologram(Hologram newHologram) {
        return new SignShop(sign, owner, ownerName, quantity, buy, sell, item, components, chest, commands, newHologram, sales, lowStockAt, neighbours);
    }

    public SignShop withSales(Sales newSales) {
        return new SignShop(sign, owner, ownerName, quantity, buy, sell, item, components, chest, commands, hologram, newSales, lowStockAt, neighbours);
    }

    public SignShop withChest(Place newChest) {
        return new SignShop(sign, owner, ownerName, quantity, buy, sell, item, components, newChest, commands, hologram, sales, lowStockAt, neighbours);
    }

    public SignShop withNeighbours(List<Neighbour> newNeighbours) {
        return new SignShop(sign, owner, ownerName, quantity, buy, sell, item, components, chest, commands, hologram, sales, lowStockAt, newNeighbours);
    }

    /** The recorded neighbour at this place, if any. */
    public java.util.Optional<Neighbour> neighbourAt(Place pos) {
        return neighbours.stream().filter(n -> n.pos().equals(pos)).findFirst();
    }
}
