package com.zerog.neoessentials.chat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.zerog.neoessentials.storage.DataStore;
import com.zerog.neoessentials.storage.FailingStore;
import com.zerog.neoessentials.storage.JsonFileDataStore;
import com.zerog.neoessentials.storage.StoreReadException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Ignore lists are read off the server thread. A failed read must not count as "nobody ignores
 * anyone" for good, and changes made before the read must neither get lost nor overwrite the
 * stored lists.
 */
class IgnoreListsTest {
    @TempDir Path dir;
    JsonFileDataStore inner;
    FailingStore store;

    @BeforeEach void open() {
        inner = new JsonFileDataStore(dir.resolve("store").toFile());
        store = new FailingStore(inner, IgnoreLists.COLLECTION);
    }

    @AfterEach void close() { inner.close(); }

    static JsonObject list(String... names) {
        JsonObject record = new JsonObject();
        JsonArray array = new JsonArray();
        for (String n : names) array.add(n);
        record.add("ignored", array);
        return record;
    }

    static Set<String> stored(DataStore store, String player) throws StoreReadException {
        JsonObject record = store.read(IgnoreLists.COLLECTION, player);
        Set<String> names = new HashSet<>();
        if (record != null) record.getAsJsonArray("ignored").forEach(e -> names.add(e.getAsString()));
        return names;
    }

    IgnoreLists lists(File legacy) { return new IgnoreLists(store, legacy, () -> true); }

    @Test void aFailedReadThrowsAndTheListsAreReadOnceStorageAnswers() throws Exception {
        inner.put(IgnoreLists.COLLECTION, "alice", list("bob"));
        IgnoreLists lists = lists(null);
        assertThrows(StoreReadException.class, lists::load);
        assertFalse(lists.loaded());
        assertFalse(lists.isIgnoring("Alice", "Bob"));
        store.heal();
        lists.load();
        assertTrue(lists.loaded());
        assertTrue(lists.isIgnoring("Alice", "Bob"));
        assertTrue(lists.isIgnoring("alice", "BOB"), "names compare without case");
    }

    @Test void changesBeforeTheReadAreAppliedOnTopOfTheStoredList() throws Exception {
        inner.put(IgnoreLists.COLLECTION, "alice", list("bob", "carol"));
        IgnoreLists lists = lists(null);
        assertThrows(StoreReadException.class, lists::load);
        lists.ignore("Alice", "Dave");
        lists.unignore("Alice", "Carol");
        assertTrue(lists.isIgnoring("alice", "dave"), "a change counts at once");
        assertEquals(Set.of("bob", "carol"), stored(inner, "alice"), "the stored list is not overwritten before it was read");
        store.heal();
        lists.load();
        assertEquals(Set.of("bob", "dave"), lists.list("alice"));
        assertEquals(Set.of("bob", "dave"), stored(inner, "alice"));
    }

    @Test void afterTheReadChangesAreSavedAtOnce() throws Exception {
        store.heal();
        IgnoreLists lists = lists(null);
        lists.load();
        lists.ignore("Alice", "Bob");
        assertEquals(Set.of("bob"), stored(inner, "alice"));
        lists.unignore("Alice", "Bob");
        assertNull(inner.read(IgnoreLists.COLLECTION, "alice"), "an empty list is removed");
        assertFalse(lists.isIgnoring("alice", "bob"));
    }

    @Test void theOldFileIsImportedOnlyIntoAStoreThatWasReallyRead() throws Exception {
        Path legacy = dir.resolve("ignore_lists.json");
        Files.writeString(legacy, "{ \"alice\": [\"bob\"] }");
        IgnoreLists lists = lists(legacy.toFile());
        assertThrows(StoreReadException.class, lists::load);
        assertNull(inner.read(IgnoreLists.COLLECTION, "alice"), "a failed read is not an empty store");
        store.heal();
        lists.load();
        assertTrue(lists.isIgnoring("alice", "bob"));
        assertEquals(Set.of("bob"), stored(inner, "alice"));
    }

    @Test void theOldFileIsNotImportedOverStoredLists() throws IOException, StoreReadException {
        Path legacy = dir.resolve("ignore_lists.json");
        Files.writeString(legacy, "{ \"alice\": [\"old\"] }");
        inner.put(IgnoreLists.COLLECTION, "alice", list("bob"));
        store.heal();
        IgnoreLists lists = lists(legacy.toFile());
        lists.load();
        assertEquals(Set.of("bob"), lists.list("alice"));
    }
}
