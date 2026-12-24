package com.zerog.neoessentials.api.economy.sell;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * A player sells items to the server with {@code /sell}. Fired on {@code NeoForge.EVENT_BUS}, on
 * the server thread. Listen to {@link Pre} or {@link Post}.
 *
 * <p>Order of a sale: the items are counted and priced; {@link Pre}; the items are taken from the
 * inventory; the payment (with its {@code PaymentAttemptEvent} and
 * {@code TransactionCommittedEvent}, reason {@code neoessentials:sell}); {@link Post}. A refused
 * payment gives the items back and fires no {@code Post}.
 */
public abstract class SellEvent extends Event {
    private final ServerPlayer player;
    private final List<ItemStack> items;
    private final BigDecimal price;

    protected SellEvent(ServerPlayer player, List<ItemStack> items, BigDecimal price) {
        this.player = player;
        List<ItemStack> copies = new ArrayList<>();
        for (ItemStack item : items) copies.add(item.copy());
        this.items = List.copyOf(copies);
        this.price = price;
    }

    /** Who sells. */
    public ServerPlayer player() { return player; }

    /**
     * Copies of what is sold, one entry per inventory slot, each with the count taken from it.
     * Changing them changes nothing.
     */
    public List<ItemStack> items() {
        List<ItemStack> copies = new ArrayList<>();
        for (ItemStack item : items) copies.add(item.copy());
        return copies;
    }

    /** How many items in total. */
    public int count() {
        int count = 0;
        for (ItemStack item : items) count += item.getCount();
        return count;
    }

    /** What the server pays for all of them, in the main currency, after the seller's multiplier. */
    public BigDecimal price() { return price; }

    /**
     * The items are about to be taken and paid for. Cancel it and nothing happens: the items stay
     * in the inventory and no money moves. A listener that throws counts as a cancel. Don't move
     * the items yourself; {@code /sell} takes them after this event. If a listener (or anything it
     * sets off) moves or shrinks one of the stacks, the sale is refused: nothing is taken or paid.
     */
    public static class Pre extends SellEvent implements ICancellableEvent {
        private String message = "";

        /** Made by NeoEssentials. */
        public Pre(ServerPlayer player, List<ItemStack> items, BigDecimal price) {
            super(player, items, price);
        }

        /** Stops the sale. {@code message} is shown to the player; empty for the general message. */
        public void cancel(String message) {
            this.message = message == null ? "" : message;
            setCanceled(true);
        }

        public String cancelMessage() { return message; }
    }

    /**
     * The items were taken and the payment went through. Not fired when the database did not
     * confirm the payment: the server keeps the items then, and {@code TransactionCommittedEvent}
     * tells once the bank knows the payment was saved.
     */
    public static class Post extends SellEvent {
        private final long transaction;

        /** Made by NeoEssentials. */
        public Post(ServerPlayer player, List<ItemStack> items, BigDecimal price, long transaction) {
            super(player, items, price);
            this.transaction = transaction;
        }

        /** The bank transaction of the payment. */
        public long transaction() { return transaction; }
    }
}
