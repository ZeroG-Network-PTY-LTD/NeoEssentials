package com.zerog.neoessentials.api.economy.auction;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Something happened to an auction lot. Fired on {@code NeoForge.EVENT_BUS}, on the server thread.
 * With servers sharing a MySQL database, each fires only on the server whose change was saved, so
 * once across the servers. Listen to the nested classes.
 */
public abstract class AuctionEvent extends Event {
    private final AuctionLotView lot;

    protected AuctionEvent(AuctionLotView lot) {
        this.lot = lot;
    }

    public AuctionLotView lot() { return lot; }

    /**
     * A player is about to list the item in their hand, after the price and the item were checked and
     * before the listing fee and saving. Cancel it and nothing happens. A listener that throws
     * counts as a cancel.
     */
    public static class Listing extends AuctionEvent implements ICancellableEvent {
        private final ServerPlayer seller;
        private String message = "";

        /** Made by NeoEssentials. */
        public Listing(AuctionLotView lot, ServerPlayer seller) {
            super(lot);
            this.seller = seller;
        }

        public ServerPlayer seller() { return seller; }

        /** Stops the listing. {@code message} is shown to the player; empty for the general message. */
        public void cancel(String message) {
            this.message = message == null ? "" : message;
            setCanceled(true);
        }

        public String cancelMessage() { return message; }
    }

    /** The lot is saved, the fee paid and the item gone from the seller's hand. */
    public static class Listed extends AuctionEvent {
        /** Made by NeoEssentials. */
        public Listed(AuctionLotView lot) { super(lot); }
    }

    /**
     * A player is about to buy, after the lot, the item and the buyer's money were checked and
     * before the lot is reserved and paid. Cancel it and nothing happens. A listener that throws
     * counts as a cancel.
     */
    public static class Buying extends AuctionEvent implements ICancellableEvent {
        private final ServerPlayer buyer;
        private String message = "";

        /** Made by NeoEssentials. */
        public Buying(AuctionLotView lot, ServerPlayer buyer) {
            super(lot);
            this.buyer = buyer;
        }

        public ServerPlayer buyer() { return buyer; }

        /** Stops the purchase. {@code message} is shown to the player; empty for the general message. */
        public void cancel(String message) {
            this.message = message == null ? "" : message;
            setCanceled(true);
        }

        public String cancelMessage() { return message; }
    }

    /**
     * A lot was paid for. Fired at most once per sale, on the server that saved it. A sale whose
     * saving failed right after the payment is reported when it is settled from the bank's
     * ledger, about ten minutes later, with the item in the buyer's box. Rare storage failures (a
     * crash right after saving, a database that saved without answering) can leave a sale
     * unreported; {@code TransactionCommittedEvent} with reason {@code neoessentials:auction.buy}
     * still tells of every payment.
     */
    public static class Sold extends AuctionEvent {
        /** Where the item is. */
        public enum ItemState {
            /** In the buyer's inventory. */
            HANDED_OVER,
            /** In the buyer's collection box ({@code /ah expired}). */
            IN_BOX
        }

        private final UUID buyer;
        private final String buyerName;
        private final BigDecimal tax;
        private final long transaction;
        private final ItemState itemState;

        /** Made by NeoEssentials. */
        public Sold(AuctionLotView lot, UUID buyer, String buyerName, BigDecimal tax, long transaction, ItemState itemState) {
            super(lot);
            this.buyer = buyer;
            this.buyerName = buyerName;
            this.tax = tax;
            this.transaction = transaction;
            this.itemState = itemState;
        }

        public UUID buyer() { return buyer; }
        public String buyerName() { return buyerName; }
        /** The sales tax taken from the price; the seller got the price less this. */
        public BigDecimal tax() { return tax; }
        /** The bank transaction of the payment. */
        public long transaction() { return transaction; }
        public ItemState itemState() { return itemState; }
    }

    /**
     * The seller is about to take a listing back, after the lot was checked (it is theirs and for
     * sale) and before it is taken off the market. Cancel it and the lot stays for sale. A
     * listener that throws counts as a cancel.
     */
    public static class Cancelling extends AuctionEvent implements ICancellableEvent {
        private final ServerPlayer seller;
        private final boolean toBox;
        private String message = "";

        /** Made by NeoEssentials. */
        public Cancelling(AuctionLotView lot, ServerPlayer seller, boolean toBox) {
            super(lot);
            this.seller = seller;
            this.toBox = toBox;
        }

        public ServerPlayer seller() { return seller; }

        /** True if the item would go to the seller's collection box because the inventory is full. */
        public boolean toBox() { return toBox; }

        /** Keeps the lot for sale. {@code message} is shown to the player; empty for the general message. */
        public void cancel(String message) {
            this.message = message == null ? "" : message;
            setCanceled(true);
        }

        public String cancelMessage() { return message; }
    }

    /** The seller took the listing back. */
    public static class Cancelled extends AuctionEvent {
        private final boolean toBox;

        /** Made by NeoEssentials. */
        public Cancelled(AuctionLotView lot, boolean toBox) {
            super(lot);
            this.toBox = toBox;
        }

        /** True if the item went to the seller's collection box because the inventory was full. */
        public boolean toBox() { return toBox; }
    }

    /**
     * The listing ran out and the item is in the seller's collection box. The seller may be
     * offline. Listings that ran out while the server was off fire at the next start.
     */
    public static class Expired extends AuctionEvent {
        /** Made by NeoEssentials. */
        public Expired(AuctionLotView lot) { super(lot); }
    }
}
