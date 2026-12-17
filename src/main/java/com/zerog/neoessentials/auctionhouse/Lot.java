package com.zerog.neoessentials.auctionhouse;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One item in the auction house's care, from listing until someone takes it out. The item itself
 * is kept as the game's own JSON for an item stack, so nothing about it is lost; {@code itemId},
 * {@code count} and {@code itemName} are copies for logs and for showing it if the item can no
 * longer be read (its mod was removed).
 *
 * @param version  goes up by one with every stored change, so two servers can't both change the same version
 * @param currency the bank currency id the price is in
 * @param price    in units of that currency
 * @param holder   who may collect it while {@link State#WAITING}: the seller, or the buyer
 * @param why      why it is waiting: {@code expired}, {@code cancelled} or {@code bought}
 * @param claim    the buyer paying for it while {@link State#BUYING}
 * @param oldKey   where it came from in the old auction house data, or null
 */
public record Lot(long id, long version, State state, UUID seller, String sellerName,
                  String item, String itemId, int count, String itemName,
                  String currency, long price, Instant listed, Instant ends,
                  UUID holder, String why, Claim claim, String oldKey) {

    public enum State {
        /** For sale. */
        ACTIVE,
        /** A buyer is paying. Nobody else can buy or cancel it until the payment is settled. */
        BUYING,
        /** Not for sale, waiting in someone's collection box. */
        WAITING,
        /** Handed out. Kept in storage as a record, never shown again. */
        DONE
    }

    /**
     * @param token    random, put in the payment note so the bank's ledger shows whether this buyer paid
     * @param afterSeq the newest bank transaction the claiming server knew when the claim was made,
     *                 so the payment, if any, comes after it; 0 if unknown, then the whole ledger is read
     */
    public record Claim(UUID buyer, String buyerName, String token, Instant time, long afterSeq) {
        public Claim(UUID buyer, String buyerName, String token, Instant time) { this(buyer, buyerName, token, time, 0); }
    }

    public Lot {
        Objects.requireNonNull(state);
        Objects.requireNonNull(seller);
        Objects.requireNonNull(item);
        if (state == State.WAITING && (holder == null || why == null)) throw new IllegalArgumentException("A waiting lot needs a holder and a reason");
        if (state == State.BUYING && claim == null) throw new IllegalArgumentException("A lot being bought needs a claim");
    }

    /** A new listing, before the store gives it an id. */
    public static Lot listing(UUID seller, String sellerName, String item, String itemId, int count, String itemName,
                              String currency, long price, Instant listed, Instant ends) {
        return new Lot(0, 0, State.ACTIVE, seller, sellerName, item, itemId, count, itemName, currency, price, listed, ends,
            null, null, null, null);
    }

    public Lot withId(long newId) { return new Lot(newId, version, state, seller, sellerName, item, itemId, count, itemName, currency, price, listed, ends, holder, why, claim, oldKey); }
    public Lot withVersion(long v) { return new Lot(id, v, state, seller, sellerName, item, itemId, count, itemName, currency, price, listed, ends, holder, why, claim, oldKey); }
    public Lot onSale() { return new Lot(id, version, State.ACTIVE, seller, sellerName, item, itemId, count, itemName, currency, price, listed, ends, null, null, null, oldKey); }
    public Lot claimedBy(Claim c) { return new Lot(id, version, State.BUYING, seller, sellerName, item, itemId, count, itemName, currency, price, listed, ends, null, null, c, oldKey); }
    /** Keeps the claim, so the record shows who bought it. */
    public Lot waitingFor(UUID who, String reason) { return new Lot(id, version, State.WAITING, seller, sellerName, item, itemId, count, itemName, currency, price, listed, ends, who, reason, claim, oldKey); }
    public Lot done() { return new Lot(id, version, State.DONE, seller, sellerName, item, itemId, count, itemName, currency, price, listed, ends, holder, why, claim, oldKey); }

    public boolean onSaleAt(Instant now) { return state == State.ACTIVE && now.isBefore(ends); }

    // Storage format, the same for files and MySQL.

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("version", version);
        o.addProperty("state", state.name());
        o.addProperty("seller", seller.toString());
        o.addProperty("sellerName", sellerName);
        o.add("item", JsonParser.parseString(item));
        o.addProperty("itemId", itemId);
        o.addProperty("count", count);
        o.addProperty("itemName", itemName);
        o.addProperty("currency", currency);
        o.addProperty("price", price);
        o.addProperty("listed", listed.toString());
        o.addProperty("ends", ends.toString());
        if (holder != null) o.addProperty("holder", holder.toString());
        if (why != null) o.addProperty("why", why);
        if (claim != null) {
            JsonObject c = new JsonObject();
            c.addProperty("buyer", claim.buyer().toString());
            c.addProperty("buyerName", claim.buyerName());
            c.addProperty("token", claim.token());
            c.addProperty("time", claim.time().toString());
            c.addProperty("afterSeq", claim.afterSeq());
            o.add("claim", c);
        }
        if (oldKey != null) o.addProperty("oldKey", oldKey);
        return o;
    }

    public static Lot fromJson(JsonObject o) {
        Claim claim = null;
        if (o.has("claim")) {
            JsonObject c = o.getAsJsonObject("claim");
            claim = new Claim(UUID.fromString(c.get("buyer").getAsString()), c.get("buyerName").getAsString(),
                c.get("token").getAsString(), Instant.parse(c.get("time").getAsString()),
                c.has("afterSeq") ? c.get("afterSeq").getAsLong() : 0);
        }
        return new Lot(o.get("id").getAsLong(), o.get("version").getAsLong(), State.valueOf(o.get("state").getAsString()),
            UUID.fromString(o.get("seller").getAsString()), o.get("sellerName").getAsString(),
            o.get("item").toString(), o.get("itemId").getAsString(), o.get("count").getAsInt(), o.get("itemName").getAsString(),
            o.get("currency").getAsString(), o.get("price").getAsLong(),
            Instant.parse(o.get("listed").getAsString()), Instant.parse(o.get("ends").getAsString()),
            o.has("holder") ? UUID.fromString(o.get("holder").getAsString()) : null,
            o.has("why") ? o.get("why").getAsString() : null, claim,
            o.has("oldKey") ? o.get("oldKey").getAsString() : null);
    }
}
