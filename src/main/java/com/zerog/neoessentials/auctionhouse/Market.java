package com.zerog.neoessentials.auctionhouse;

import com.zerog.neoessentials.auctionhouse.Lot.State;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The lots as this server knows them, and every change to them. Each change is first saved in
 * the {@link LotStore} as a compare-and-set, and only then shown here, so what this server sees
 * may be behind the store but never ahead of it. Not thread safe: use it on the server thread.
 *
 * <p>With a shared store, other servers change lots too. {@link #merge} takes in a fresh read of
 * the store; a lot changed here after that read started keeps this server's newer version.
 */
public final class Market {
    private final LotStore store;
    private final Clock clock;
    private final TreeMap<Long, Lot> lots = new TreeMap<>();
    /** The {@link #generation} of each lot's last change made here. */
    private final Map<Long, Long> changedHere = new HashMap<>();
    /**
     * When this server first saw each claim, by token. Claims are timed by this server's own clock,
     * as another server's clock may be off.
     */
    private final Map<String, Instant> claimsSeen = new HashMap<>();
    private long generation;

    /** What a change came to. */
    public sealed interface Change {
        record Done(Lot before, Lot after) implements Change {}
        record Refused(Why why) implements Change {}
        /** @param maybe the storage did not answer; the change may have been saved after all */
        record Failed(IOException error, boolean maybe) implements Change {}
    }

    public enum Why {
        NOT_FOUND,
        /** Sold, being bought, cancelled or expired. */
        NOT_FOR_SALE,
        NOT_YOURS,
        OWN_LISTING,
        /** Another server changed it first. */
        CHANGED
    }

    /** Why a listing can't be made. */
    public enum Problem { PRICE_TOO_LOW, PRICE_TOO_HIGH, TOO_MANY_LISTINGS }

    public Market(LotStore store, Clock clock) throws IOException {
        this.store = store;
        this.clock = clock;
        for (Lot lot : store.loadAll()) lots.put(lot.id(), lot);
        noteClaims();
    }

    public Instant now() { return clock.instant(); }

    // Reading

    public Optional<Lot> lot(long id) { return Optional.ofNullable(lots.get(id)); }

    /** Everything for sale right now, oldest listing first. */
    public List<Lot> forSale() {
        Instant now = now();
        return lots.values().stream().filter(l -> l.onSaleAt(now)).toList();
    }

    public List<Lot> forSaleBy(UUID seller) {
        return forSale().stream().filter(l -> l.seller().equals(seller)).toList();
    }

    /** What a player can collect, oldest first. */
    public List<Lot> waitingFor(UUID player) {
        return lots.values().stream().filter(l -> l.state() == State.WAITING && l.holder().equals(player)).toList();
    }

    /** Lots a seller has in the market: for sale, being bought, or past their end but not moved yet. */
    public int listedBy(UUID seller) {
        return (int) lots.values().stream()
            .filter(l -> l.seller().equals(seller) && (l.state() == State.ACTIVE || l.state() == State.BUYING)).count();
    }

    /** Lots whose time is up, oldest end first. */
    public List<Lot> due() {
        Instant now = now();
        return lots.values().stream().filter(l -> l.state() == State.ACTIVE && !now.isBefore(l.ends()))
            .sorted(Comparator.comparing(Lot::ends)).toList();
    }

    /**
     * Lots that this server has seen being bought since before {@code cutoff}: the buyer's payment
     * needs settling from the ledger.
     */
    public List<Lot> claimedBefore(Instant cutoff) {
        return lots.values().stream()
            .filter(l -> l.state() == State.BUYING && claimsSeen.getOrDefault(l.claim().token(), Instant.MAX).isBefore(cutoff))
            .toList();
    }

    public Optional<Problem> checkListing(UUID seller, long price, long minimum, long maximum, int maxListings) {
        if (price < minimum) return Optional.of(Problem.PRICE_TOO_LOW);
        if (price > maximum) return Optional.of(Problem.PRICE_TOO_HIGH);
        if (listedBy(seller) >= maxListings) return Optional.of(Problem.TOO_MANY_LISTINGS);
        return Optional.empty();
    }

    // Changing

    /** Puts a new listing up for sale. Throws if the store didn't take it; then nothing is listed. */
    public Lot list(Lot listing) throws IOException {
        Lot stored = store.add(listing);
        keep(stored);
        return stored;
    }

    /**
     * Reserves a lot for a buyer while they pay.
     *
     * @param afterSeq the newest bank transaction this server knows, see {@link Lot.Claim}
     */
    public Change claim(long id, UUID buyer, String buyerName, String token, long afterSeq) {
        Lot lot = lots.get(id);
        if (lot == null) return new Change.Refused(Why.NOT_FOUND);
        if (!lot.onSaleAt(now())) return new Change.Refused(Why.NOT_FOR_SALE);
        if (lot.seller().equals(buyer)) return new Change.Refused(Why.OWN_LISTING);
        return save(lot, lot.claimedBy(new Lot.Claim(buyer, buyerName, token, now(), afterSeq)));
    }

    /**
     * After the buyer paid: the lot goes to the buyer's collection box, from where {@link #collect}
     * hands it out. Only for the claim with this token. Always the box first, so a change the
     * database may or may not have saved leaves the item where the buyer can still get it.
     */
    public Change sold(Lot claimed) {
        Lot lot = sameClaim(claimed);
        if (lot == null) return new Change.Refused(Why.CHANGED);
        return save(lot, lot.waitingFor(lot.claim().buyer(), "bought"));
    }

    /** The buyer did not pay: back on sale, or to the seller's box if its time ran out meanwhile. */
    public Change release(Lot claimed) {
        Lot lot = sameClaim(claimed);
        if (lot == null) return new Change.Refused(Why.CHANGED);
        Lot back = lot.onSale();
        return save(lot, now().isBefore(lot.ends()) ? back : back.waitingFor(lot.seller(), "expired"));
    }

    /** Settles a claim whose answer was lost, from whether its token is in the bank's ledger. */
    public Change settle(Lot claimed, boolean paid) {
        return paid ? sold(claimed) : release(claimed);
    }

    /** The seller takes a listing back: handed out ({@code delivered}) or into their box. */
    public Change cancel(long id, UUID seller, boolean delivered) {
        Lot lot = lots.get(id);
        if (lot == null) return new Change.Refused(Why.NOT_FOUND);
        if (!lot.seller().equals(seller)) return new Change.Refused(Why.NOT_YOURS);
        if (lot.state() != State.ACTIVE) return new Change.Refused(Why.NOT_FOR_SALE);
        return save(lot, delivered ? lot.done() : lot.waitingFor(seller, "cancelled"));
    }

    /** Takes a lot whose time is up off the market, into the seller's box. */
    public Change expire(Lot due) {
        Lot lot = lots.get(due.id());
        if (lot == null || lot.version() != due.version() || lot.state() != State.ACTIVE) return new Change.Refused(Why.CHANGED);
        return save(lot, lot.waitingFor(lot.seller(), "expired"));
    }

    /** Hands a waiting lot out to the one it is waiting for. */
    public Change collect(long id, UUID player) {
        Lot lot = lots.get(id);
        if (lot == null) return new Change.Refused(Why.NOT_FOUND);
        if (lot.state() != State.WAITING) return new Change.Refused(Why.NOT_FOR_SALE);
        if (!lot.holder().equals(player)) return new Change.Refused(Why.NOT_YOURS);
        return save(lot, lot.done());
    }

    private Lot sameClaim(Lot claimed) {
        Lot lot = lots.get(claimed.id());
        if (lot == null || lot.state() != State.BUYING || !lot.claim().token().equals(claimed.claim().token())) return null;
        return lot;
    }

    private Change save(Lot current, Lot next) {
        try {
            Optional<Lot> stored = store.change(current, next);
            if (stored.isEmpty()) return new Change.Refused(Why.CHANGED);
            keep(stored.get());
            return new Change.Done(current, stored.get());
        } catch (LotStore.InDoubt e) {
            return new Change.Failed(e, true);
        } catch (IOException e) {
            return new Change.Failed(e, false);
        }
    }

    private void keep(Lot lot) {
        if (lot.state() == State.DONE) lots.remove(lot.id());
        else lots.put(lot.id(), lot);
        changedHere.put(lot.id(), ++generation);
        noteClaims();
    }

    /** Starts the clock on claims seen for the first time, and forgets claims that are over. */
    private void noteClaims() {
        Set<String> current = new HashSet<>();
        for (Lot lot : lots.values()) {
            if (lot.state() != State.BUYING) continue;
            current.add(lot.claim().token());
            claimsSeen.putIfAbsent(lot.claim().token(), now());
        }
        claimsSeen.keySet().retainAll(current);
    }

    // Other servers

    /** Mark this before reading the store for {@link #merge}. */
    public long generation() { return generation; }

    /**
     * Takes in what the store held when a read started at {@code since}. Lots changed here since
     * then keep this server's version; for the rest the store wins, and lots it no longer holds
     * (handed out elsewhere) go.
     */
    public void merge(List<Lot> fresh, long since) {
        Map<Long, Lot> byId = new HashMap<>();
        for (Lot lot : fresh) byId.put(lot.id(), lot);
        Set<Long> ids = new HashSet<>(lots.keySet());
        ids.addAll(byId.keySet());
        for (long id : ids) {
            if (changedHere.getOrDefault(id, -1L) > since) continue;
            Lot theirs = byId.get(id), mine = lots.get(id);
            if (theirs == null) lots.remove(id);
            else if (mine == null || theirs.version() >= mine.version()) lots.put(id, theirs);
        }
        changedHere.values().removeIf(g -> g <= since);
        noteClaims();
    }

    /** All lots this server knows, for tests and admin checks. */
    public List<Lot> all() { return new ArrayList<>(lots.values()); }
}
