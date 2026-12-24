package com.zerog.neoessentials.storage;

import com.google.gson.JsonObject;

import java.util.Map;

/**
 * A generic document store: every record is a JSON object, addressed by a
 * ({@code collection}, {@code id}) pair. "Collection" is the equivalent of a table/file
 * (e.g. {@code "player_bans"}, {@code "warns"}); {@code id} is that collection's primary
 * key (usually a UUID string, sometimes a player name or IP address).
 *
 * <p>This is deliberately schema-less — every backend stores the same JSON blob per
 * record — so any manager already using Gson to build/parse its records (which is all
 * of them) can plug into any backend with the same code, instead of needing a bespoke
 * relational schema per data type. The trade-off is no server-side querying/filtering
 * beyond "all records in a collection" — callers do that in Java, same as they already
 * do today reading a whole JSON file into memory.
 *
 * <p>Implementations: {@link JsonFileDataStore} (default — one JSON file per
 * collection), {@link YamlFileDataStore} (same shape, YAML syntax),
 * {@link MySqlDataStore} (same table shape against a shared server, enabling multiple
 * Minecraft servers to see the same bans/mutes/economy/etc. in real time). Built-in
 * SQLite support (a previous implementation of this interface) was removed.
 */
public interface DataStore {

    /** Inserts or overwrites a single record. Returns {@code true} if it was actually
     *  persisted; {@code false} on any failure (logged by the implementation), so callers
     *  can surface a lost write instead of assuming it always succeeded. */
    boolean put(String collection, String id, JsonObject data);

    /** Returns a record, or {@code null} if it doesn't exist. */
    JsonObject get(String collection, String id);

    /** Deletes a record. Returns {@code true} if it existed. */
    boolean delete(String collection, String id);

    /** Every record in a collection, keyed by id. Empty map if the collection doesn't exist yet. */
    Map<String, JsonObject> getAll(String collection);

    /** Whether a collection has ever been written to (used to decide whether migration is needed). */
    boolean hasAnyData(String collection);

    // Strict reads and durable writes, for imports and for data that must not be guessed.
    // The lenient methods above log a failed read and answer "empty" or null; these throw instead.

    /**
     * Every record in a collection, keyed by id. Empty only when the collection really holds
     * nothing; a read that failed (a database error, a file that is not valid JSON) throws.
     */
    Map<String, JsonObject> readAll(String collection) throws StoreReadException;

    /** A record, or {@code null} only if it really doesn't exist; a read that failed throws. */
    JsonObject read(String collection, String id) throws StoreReadException;

    /**
     * Stores a record only if there is none with this id yet, as one step, so that of several
     * servers sharing a database only one succeeds. Pending writes are applied first.
     *
     * @return true if this call stored it, false if a record was already there
     * @throws java.io.IOException if storage could not be read or written; nothing is known then
     */
    boolean create(String collection, String id, JsonObject data) throws java.io.IOException;

    /**
     * Writes every change made so far to disk or the database and waits for it. Throws if one of
     * them could not be written since the last call, so a caller can hold back anything that
     * depends on those changes (such as an import's done-marker).
     */
    void flush() throws java.io.IOException;

    /** Releases any held resources (connections, file handles). Safe to call even if never opened. */
    void close();
}
