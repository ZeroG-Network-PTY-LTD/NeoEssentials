package com.zerog.neoessentials.chat;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.chat.MuteManager.MuteEntry;
import com.zerog.neoessentials.storage.FailingStore;
import com.zerog.neoessentials.storage.JsonFileDataStore;
import com.zerog.neoessentials.storage.StoreReadException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Mutes are read off the server thread; a failed read is retried and never loses a mute or an unmute. */
class MuteBookTest {
    @TempDir Path dir;
    JsonFileDataStore inner;
    FailingStore store;

    @BeforeEach void open() {
        inner = new JsonFileDataStore(dir.resolve("store").toFile());
        store = new FailingStore(inner, MuteBook.PLAYER_COLLECTION, MuteBook.IP_COLLECTION);
    }

    @AfterEach void close() { inner.close(); }

    MuteBook book() { return new MuteBook(store, name -> dir.resolve(name).toFile(), () -> true); }

    static JsonObject storedMute(String id, String target, long muteTime) {
        MuteEntry e = new MuteEntry(target, "spam", "Admin");
        e.id = id;
        e.muteTime = muteTime;
        return MuteBook.toJson(e);
    }

    @Test void aFailedReadThrowsAndStoredMutesCountOnceRead() throws Exception {
        inner.put(MuteBook.PLAYER_COLLECTION, "m1", storedMute("m1", "bob", 1000));
        MuteBook book = book();
        assertThrows(StoreReadException.class, book::load);
        assertFalse(book.loaded());
        assertNull(book.player("Bob"));
        store.heal();
        book.load();
        assertNotNull(book.player("Bob"));
        assertEquals("spam", book.player("bob").reason);
    }

    @Test void aMuteMadeBeforeTheReadIsSavedAtOnceAndKept() throws Exception {
        MuteBook book = book();
        assertThrows(StoreReadException.class, book::load);
        book.mute("Carol", "caps", "Mod", 0);
        assertNotNull(book.player("carol"));
        assertEquals(1, inner.readAll(MuteBook.PLAYER_COLLECTION).size(), "saved at once, as its own record");
        store.heal();
        book.load();
        assertNotNull(book.player("carol"));
        assertEquals(1, book.playerHistory("carol").size(), "read back once, not twice");
    }

    @Test void anUnmuteBeforeTheReadLiftsTheStoredMute() throws Exception {
        inner.put(MuteBook.PLAYER_COLLECTION, "m1", storedMute("m1", "bob", System.currentTimeMillis() - 60_000));
        MuteBook book = book();
        assertThrows(StoreReadException.class, book::load);
        book.unmute("Bob", "Mod");
        store.heal();
        book.load();
        assertNull(book.player("bob"), "the unmute made before the read still counts");
        JsonObject saved = inner.read(MuteBook.PLAYER_COLLECTION, "m1");
        assertFalse(saved.get("active").getAsBoolean());
        assertEquals("Mod", saved.get("unmutedBy").getAsString());
    }

    @Test void theOldFilesAreImportedOnlyIntoAStoreThatWasReallyRead() throws Exception {
        Files.writeString(dir.resolve("mutes.json"), "{ \"Dave\": 0 }");
        MuteBook book = book();
        assertThrows(StoreReadException.class, book::load);
        assertTrue(inner.readAll(MuteBook.PLAYER_COLLECTION).isEmpty(), "a failed read is not an empty store");
        store.heal();
        book.load();
        assertNotNull(book.player("dave"));
        assertEquals(1, inner.readAll(MuteBook.PLAYER_COLLECTION).size());
    }

    @Test void anExpiredMuteIsArchived() throws Exception {
        store.heal();
        MuteBook book = book();
        book.load();
        book.mute("Erin", null, null, 1);
        Thread.sleep(20);
        assertNull(book.player("erin"));
        assertTrue(book.mutedPlayers().isEmpty());
        assertEquals(1, book.allPlayerHistory().size());
    }
}
