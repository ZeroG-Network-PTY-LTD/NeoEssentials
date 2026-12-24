package com.zerog.neoessentials.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** The strict reads, atomic create and flush of the file stores, and the import markers built on them. */
class FileDataStoreTest {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC);

    @TempDir Path dir;

    static JsonObject record(String key, String value) {
        JsonObject o = new JsonObject();
        o.addProperty(key, value);
        return o;
    }

    @Test void aCorruptFileIsUnknownNotEmpty() throws IOException {
        Files.writeString(dir.resolve("pay_toggles.json"), "{ \"a\": { \"enabled\": true }, ");
        JsonFileDataStore store = new JsonFileDataStore(dir.toFile());
        try {
            assertTrue(store.getAll("pay_toggles").isEmpty(), "the lenient read still answers empty, as before");
            assertThrows(StoreReadException.class, () -> store.readAll("pay_toggles"));
            assertThrows(StoreReadException.class, () -> store.read("pay_toggles", "a"));
            assertThrows(StoreReadException.class, () -> store.create("pay_toggles", "b", record("x", "y")));
            try (Stream<Path> files = Files.list(dir)) {
                assertTrue(files.anyMatch(f -> f.getFileName().toString().startsWith("pay_toggles.json.corrupt-")), "a copy is kept");
            }
        } finally {
            store.close();
        }
    }

    @Test void aValueThatIsNotARecordMakesTheFileUnknown() throws IOException {
        Files.writeString(dir.resolve("worth.json"), "{ \"diamond\": 5 }");
        JsonFileDataStore store = new JsonFileDataStore(dir.toFile());
        try {
            assertThrows(StoreReadException.class, () -> store.readAll("worth"));
        } finally {
            store.close();
        }
    }

    @Test void aMissingFileIsReallyEmpty() throws IOException {
        JsonFileDataStore store = new JsonFileDataStore(dir.toFile());
        try {
            assertTrue(store.readAll("nothing_here").isEmpty());
            assertNull(store.read("nothing_here", "x"));
        } finally {
            store.close();
        }
    }

    @Test void aBrokenYamlFileIsUnknownToo() throws IOException {
        Files.writeString(dir.resolve("shops.yml"), "a: [unclosed");
        YamlFileDataStore store = new YamlFileDataStore(dir.toFile());
        try {
            assertThrows(StoreReadException.class, () -> store.readAll("shops"));
        } finally {
            store.close();
        }
    }

    @Test void createOnlyStoresTheFirstRecord() throws IOException {
        JsonFileDataStore store = new JsonFileDataStore(dir.toFile());
        try {
            assertTrue(store.create("claims", "keys", record("token", "first")));
            assertFalse(store.create("claims", "keys", record("token", "second")));
            assertEquals("first", store.read("claims", "keys").get("token").getAsString());
        } finally {
            store.close();
        }
    }

    @Test void flushWritesAtOnce() throws IOException {
        JsonFileDataStore store = new JsonFileDataStore(dir.toFile());
        try {
            store.put("prices", "minecraft:diamond", record("price", "100"));
            store.flush();
            // Without waiting out the two second delay.
            assertEquals("100", JsonParser.parseString(Files.readString(dir.resolve("prices.json")))
                .getAsJsonObject().getAsJsonObject("minecraft:diamond").get("price").getAsString());
        } finally {
            store.close();
        }
    }

    @Test void aSaveThatFailedIsReportedAndTriedAgain() throws IOException {
        JsonFileDataStore store = new JsonFileDataStore(dir.toFile());
        try {
            // A folder where the file should go: the rename onto it fails.
            Path blocker = dir.resolve("blocked.json");
            Files.createDirectories(blocker.resolve("inside"));
            store.put("blocked", "a", record("x", "y"));
            assertThrows(IOException.class, store::flush);
            assertThrows(IOException.class, store::flush, "still not saved, so still reported");
            Files.delete(blocker.resolve("inside"));
            Files.delete(blocker);
            store.flush();
            assertTrue(Files.readString(blocker).contains("\"x\""), "the change was kept and saved once it could be");
        } finally {
            store.close();
        }
    }

    @Test void aMarkerIsOnDiskOnlyAfterItsData() throws IOException {
        JsonFileDataStore store = new JsonFileDataStore(dir.toFile());
        ImportMarkers markers = new ImportMarkers(store, "test_imports", CLOCK);
        try {
            assertTrue(markers.runOnce("prices", () -> {
                store.put("prices", "minecraft:dirt", record("price", "0.5"));
                return 1;
            }));
            // Both files are already written: the data, then the marker.
            assertTrue(Files.readString(dir.resolve("prices.json")).contains("minecraft:dirt"));
            assertTrue(Files.readString(dir.resolve("test_imports.json")).contains("\"records\": 1"));
            assertFalse(markers.runOnce("prices", () -> { fail("a done part never runs again"); return 0; }));
        } finally {
            store.close();
        }
    }

    @Test void aStepThatFailsLeavesNoMarker() throws IOException {
        JsonFileDataStore store = new JsonFileDataStore(dir.toFile());
        ImportMarkers markers = new ImportMarkers(store, "test_imports", CLOCK);
        try {
            assertThrows(IOException.class, () -> markers.runOnce("balances", () -> {
                throw new StoreReadException("the old data could not be read");
            }));
            assertTrue(markers.due("balances"), "it runs again next time");
        } finally {
            store.close();
        }
    }

    @Test void aMarkerThatCanNotBeReadIsNotTakenForMissing() {
        JsonFileDataStore inner = new JsonFileDataStore(dir.toFile());
        FailingStore store = new FailingStore(inner, "test_imports");
        ImportMarkers markers = new ImportMarkers(store, "test_imports", CLOCK);
        try {
            assertThrows(StoreReadException.class, () -> markers.due("balances"));
            assertThrows(StoreReadException.class, () -> markers.runOnce("balances", () -> { fail("must not run"); return 0; }));
        } finally {
            store.close();
        }
    }

    @Test void aCollectionSavedOverAfterAFailedReadStaysUnknownAtTheNextStart() throws IOException {
        Files.writeString(dir.resolve("bank_names.json"), "{ \"a\": { \"name\": \"Steve\" }, ");
        JsonFileDataStore first = new JsonFileDataStore(dir.toFile());
        try {
            assertTrue(first.put("bank_names", "b", record("name", "Alex")), "lenient writes still work");
            first.flush();
        } finally {
            first.close();
        }
        assertTrue(Files.exists(dir.resolve("bank_names.json.unreadable")), "a note is left before the broken file is replaced");

        JsonFileDataStore second = new JsonFileDataStore(dir.toFile());
        try {
            assertEquals("Alex", second.get("bank_names", "b").get("name").getAsString());
            assertThrows(StoreReadException.class, () -> second.readAll("bank_names"),
                "the smaller valid file must not pass for the whole collection");
        } finally {
            second.close();
        }

        Files.delete(dir.resolve("bank_names.json.unreadable"));
        JsonFileDataStore third = new JsonFileDataStore(dir.toFile());
        try {
            assertEquals(1, third.readAll("bank_names").size(), "an admin deleting the note accepts the file");
        } finally {
            third.close();
        }
    }

    @Test void aCollectionThatWasReadFineGetsNoNote() throws IOException {
        JsonFileDataStore store = new JsonFileDataStore(dir.toFile());
        try {
            store.put("homes", "a", record("x", "y"));
            store.flush();
        } finally {
            store.close();
        }
        assertFalse(Files.exists(dir.resolve("homes.json.unreadable")));
    }
}
