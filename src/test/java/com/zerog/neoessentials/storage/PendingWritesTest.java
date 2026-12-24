package com.zerog.neoessentials.storage;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The MySQL store's queued and failed writes, without a database. */
class PendingWritesTest {

    static JsonObject record(String value) {
        JsonObject o = new JsonObject();
        o.addProperty("v", value);
        return o;
    }

    @Test void aFailedWriteStaysFailedForEveryoneUntilItIsWritten() {
        PendingWrites pending = new PendingWrites();
        JsonObject shop = record("shop");
        pending.begin("shop_signs", "a", shop);
        pending.end("shop_signs", "a", shop, false);

        // Before, another caller's flush consumed the failure count and the importer's flush saw 0.
        assertEquals(1, pending.failed().size(), "a first flush sees it");
        assertEquals(1, pending.failed().size(), "and so does every later one, until a retry gets it through");
        assertEquals(Set.of("shop_signs"), pending.failedCollections());
        assertSame(shop, pending.cached("shop_signs", "a"), "reads keep seeing the value meant to be saved");

        PendingWrites.Failed write = pending.failed().get(0);
        pending.retried(write, false);
        assertEquals(1, pending.failed().size(), "a retry that fails keeps it");
        pending.retried(write, true);
        assertTrue(pending.failed().isEmpty());
        assertNull(pending.cached("shop_signs", "a"), "once written, the database is the source of truth again");
    }

    @Test void aNewerWriteReplacesAFailedOne() {
        PendingWrites pending = new PendingWrites();
        JsonObject old = record("old");
        pending.begin("c", "a", old);
        pending.end("c", "a", old, false);
        PendingWrites.Failed stale = pending.failed().get(0);

        JsonObject fresh = record("fresh");
        pending.begin("c", "a", fresh);
        assertTrue(pending.failed().isEmpty(), "the newer write decides");
        pending.retried(stale, true);
        assertSame(fresh, pending.cached("c", "a"), "a stale retry does not drop the queued newer value");
        pending.end("c", "a", fresh, true);
        assertNull(pending.cached("c", "a"));
    }

    @Test void aFailureWithANewerWriteQueuedIsLeftToThatWrite() {
        PendingWrites pending = new PendingWrites();
        JsonObject first = record("1");
        JsonObject second = record("2");
        pending.begin("c", "a", first);
        pending.begin("c", "a", second);
        pending.end("c", "a", first, false);
        assertTrue(pending.failed().isEmpty());
        assertSame(second, pending.cached("c", "a"));
        pending.end("c", "a", second, false);
        List<PendingWrites.Failed> failed = pending.failed();
        assertEquals(1, failed.size());
        assertSame(second, failed.get(0).value(), "the newest value is the one retried");
    }

    @Test void aFailedDeleteIsKeptAsADelete() {
        PendingWrites pending = new PendingWrites();
        pending.begin("c", "a", PendingWrites.TOMBSTONE);
        pending.end("c", "a", PendingWrites.TOMBSTONE, false);
        assertSame(PendingWrites.TOMBSTONE, pending.failed().get(0).value());
        assertTrue(pending.snapshot("c").containsKey("a"), "reads keep treating it as deleted");
    }
}
