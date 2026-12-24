package com.zerog.neoessentials.api.economy.shop;

import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * A trade at a sign or NPC shop. Fired on {@code NeoForge.EVENT_BUS}, on the server thread.
 * Listen to {@link Pre} or {@link Post}.
 *
 * <p>Order of a trade: the goods are checked and the player confirmed; {@link Pre}; the payment
 * (with its {@code PaymentAttemptEvent} and {@code TransactionCommittedEvent}); the goods move and
 * are saved; the old {@code ShopTransactionEvent}; {@link Post}. Both events also fire when another
 * mod's economy pays for the shops, then with transaction 0.
 */
public abstract class ShopTradeEvent extends Event {
    public enum Kind { PLAYER_SIGN, ADMIN_SIGN, NPC }

    /** From the customer's view: {@code BUY} means the player gets the item and pays. */
    public enum Side { BUY, SELL }

    private final ServerPlayer player;
    private final Kind kind;
    private final Side side;
    private final String shopId;
    private final UUID owner;
    private final GlobalPos location;
    private final ItemStack item;
    private final int quantity;
    private final BigDecimal price;

    protected ShopTradeEvent(ServerPlayer player, Kind kind, Side side, String shopId, UUID owner, GlobalPos location,
                             ItemStack item, int quantity, BigDecimal price) {
        this.player = player;
        this.kind = kind;
        this.side = side;
        this.shopId = shopId;
        this.owner = owner;
        this.location = location;
        this.item = item.copy();
        this.quantity = quantity;
        this.price = price;
    }

    /** The customer. */
    public ServerPlayer player() { return player; }
    public Kind kind() { return kind; }
    public Side side() { return side; }
    /** The sign's position key for sign shops; the NPC shop's id and slot for NPC shops. */
    public String shopId() { return shopId; }
    /** The owner of a player shop; empty for admin and NPC shops, which trade with the server. */
    public Optional<UUID> owner() { return Optional.ofNullable(owner); }
    /** The sign, or where the NPC stands. */
    public Optional<GlobalPos> location() { return Optional.ofNullable(location); }
    /** A copy of the item traded, with the traded count; empty for shops that sell commands. */
    public ItemStack item() { return item.copy(); }
    public int quantity() { return quantity; }
    /** What the whole trade costs, in the main currency. */
    public BigDecimal price() { return price; }

    /**
     * Before any money or goods move. Cancel it and nothing happens; the player sees your message,
     * or a general one. A listener that throws counts as a cancel.
     */
    public static class Pre extends ShopTradeEvent implements ICancellableEvent {
        private String message = "";

        /** Made by NeoEssentials. */
        public Pre(ServerPlayer player, Kind kind, Side side, String shopId, UUID owner, GlobalPos location,
                   ItemStack item, int quantity, BigDecimal price) {
            super(player, kind, side, shopId, owner, location, item, quantity, price);
        }

        /** Stops the trade. {@code message} is shown to the player; empty for the general message. */
        public void cancel(String message) {
            this.message = message == null ? "" : message;
            setCanceled(true);
        }

        public String cancelMessage() { return message; }
    }

    /** After the money and the goods moved. Not cancellable. */
    public static class Post extends ShopTradeEvent {
        private final long transaction;

        /** Made by NeoEssentials. */
        public Post(ServerPlayer player, Kind kind, Side side, String shopId, UUID owner, GlobalPos location,
                    ItemStack item, int quantity, BigDecimal price, long transaction) {
            super(player, kind, side, shopId, owner, location, item, quantity, price);
            this.transaction = transaction;
        }

        /** The bank transaction, or 0 for a free trade or one paid through another mod's economy. */
        public long transaction() { return transaction; }
    }
}
