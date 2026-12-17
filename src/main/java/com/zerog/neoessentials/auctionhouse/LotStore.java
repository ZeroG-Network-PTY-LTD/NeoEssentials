package com.zerog.neoessentials.auctionhouse;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Where lots are kept. Every change is a compare-and-set on the lot's version, so when two
 * buyers (on one server or on several sharing MySQL) go for the same lot, exactly one gets it.
 * A method that returns has saved its change; one that throws has not, except {@link InDoubt}.
 */
public interface LotStore extends AutoCloseable {

    /** The storage stopped answering while saving, and it is still unknown whether the change was saved. */
    class InDoubt extends IOException {
        public InDoubt(String message, Throwable cause) { super(message, cause); }
    }

    /** Every lot that is not {@link Lot.State#DONE}. Reads storage, so keep it off the server thread after startup. */
    List<Lot> loadAll() throws IOException;

    /** Stores a new lot and gives it the next id. Returns it as stored, with version 1. */
    Lot add(Lot lot) throws IOException;

    /**
     * Replaces the stored lot with {@code next} if it still is {@code current}'s version. Returns
     * {@code next} as stored, with the version after {@code current}'s, or empty if someone else
     * changed or removed it first.
     */
    Optional<Lot> change(Lot current, Lot next) throws IOException;

    /**
     * Brings in lots from the old auction house with their own ids, together with {@code marker},
     * all or nothing. Returns false, and stores nothing, if the marker is already there.
     */
    boolean importOnce(String marker, List<Lot> lots) throws IOException;

    /** Whether other servers use this store too, so the lots must be read again now and then. */
    boolean shared();

    @Override void close() throws IOException;
}
