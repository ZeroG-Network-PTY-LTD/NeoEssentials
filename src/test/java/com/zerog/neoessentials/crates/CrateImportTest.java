package com.zerog.neoessentials.crates;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zerog.neoessentials.storage.DataStore;
import com.zerog.neoessentials.storage.FailingStore;
import com.zerog.neoessentials.storage.JsonFileDataStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** The first start of the new crates on a server that used the old ones. */
class CrateImportTest {
    static final UUID ALICE = CrateBookTest.ALICE;
    static final UUID BOB = CrateBookTest.BOB;
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneOffset.UTC);

    /** As in a real store/crate_keys.json, plus records the old code could have left behind. */
    static final String OLD_KEYS = """
        {
          "165050d9-86e2-3846-9415-a9ba682ff149:vote": {
            "count": 3
          },
          "165050d9-86e2-3846-9415-a9ba682ff149:common": {
            "count": 1
          },
          "ec9241e2-5d64-3e78-a7a8-7cf43ac66ce9:Common": {
            "count": 0
          },
          "not-a-uuid:common": {
            "count": 4
          },
          "ec9241e2-5d64-3e78-a7a8-7cf43ac66ce9:rare": {
            "count": "many"
          }
        }""";
    /** What CrateManager.setBlock and CrateHologramManager wrote. */
    static final String OLD_BLOCKS = """
        {
          "minecraft:overworld@10,64,-3": { "crateId": "common" },
          "minecraft:the_nether@0,70,0": { "crateId": "vote" },
          "garbage": { "crateId": "common" }
        }""";
    static final String OLD_HOLOGRAMS = """
        {
          "minecraft:overworld@10,64,-3": { "hologramId": "crate_common" },
          "minecraft:overworld@1,2,3": { "hologramId": "crate_common_2" }
        }""";
    /** What CrateManager.logHistory wrote. */
    static final String OLD_HISTORY = """
        {
          "165050d9-86e2-3846-9415-a9ba682ff149:1765900000000": {
            "player": "165050d9-86e2-3846-9415-a9ba682ff149", "crate": "common", "reward": "diamonds", "timestamp": 1765900000000
          },
          "165050d9-86e2-3846-9415-a9ba682ff149:1765800000000": {
            "player": "165050d9-86e2-3846-9415-a9ba682ff149", "crate": "common", "reward": "iron", "timestamp": 1765800000000
          },
          "ec9241e2-5d64-3e78-a7a8-7cf43ac66ce9:17": { "crate": "common" }
        }""";

    @TempDir Path dir;

    Path store() { return dir.resolve("neoessentials/store"); }

    void writeOldData() throws IOException {
        Files.createDirectories(store());
        Files.writeString(store().resolve("crate_keys.json"), OLD_KEYS);
        Files.writeString(store().resolve("crate_blocks.json"), OLD_BLOCKS);
        Files.writeString(store().resolve("crate_block_holograms.json"), OLD_HOLOGRAMS);
        Files.writeString(store().resolve("crate_history.json"), OLD_HISTORY);
    }

    Map<Path, String> files(Path folder) throws IOException {
        Map<Path, String> found = new HashMap<>();
        try (Stream<Path> all = Files.walk(folder)) {
            for (Path f : all.filter(Files::isRegularFile).toList()) found.put(folder.relativize(f), Files.readString(f));
        }
        return found;
    }

    /** One start of a server with its own crate folder: import, then close. */
    CrateState start(Path crates, String... failing) throws IOException {
        DataStore store = new FailingStore(new JsonFileDataStore(store().toFile()), failing);
        try (Journal journal = new Journal(crates.resolve("journal"), CLOCK)) {
            CrateBook book = new CrateBook(journal, new Random(1));
            CrateImport.run(store, book, journal, crates.resolve("imports"), CLOCK);
            return journal.state();
        } finally {
            store.close();
        }
    }

    List<String> journalLines(Path crates) throws IOException {
        List<String> lines = new ArrayList<>();
        try (Stream<Path> files = Files.list(crates.resolve("journal"))) {
            for (Path f : files.filter(f -> f.toString().endsWith(".log")).sorted().toList()) lines.addAll(Files.readAllLines(f));
        }
        return lines;
    }

    @Test void oldKeysBlocksAndHistoryComeOverOnceAndTheOldFilesStayAsTheyWere() throws IOException {
        writeOldData();
        Map<Path, String> before = files(store());
        Path crates = dir.resolve("neoessentials/crates");

        CrateState s = start(crates);
        assertEquals(3, s.keys(ALICE, "vote"));
        assertEquals(1, s.keys(ALICE, "common"));
        assertEquals(Map.of(), s.keys(BOB), "zero keys and unreadable records bring nothing");
        assertEquals(new CrateState.Block("common", "crate_common"), s.block("minecraft:overworld@10,64,-3"));
        assertEquals(new CrateState.Block("vote", ""), s.block("minecraft:the_nether@0,70,0"));
        assertEquals(2, s.blocks().size());
        assertTrue(s.imported("keys") && s.imported("blocks") && s.imported("history"));

        List<String> history = journalLines(crates).stream().filter(l -> l.contains("history.old")).toList();
        assertEquals(2, history.size());
        assertTrue(history.get(0).contains("reward=iron") && history.get(1).contains("reward=diamonds"), "oldest first: " + history);

        // Again: nothing doubles.
        CrateState again = start(crates);
        assertEquals(3, again.keys(ALICE, "vote"));
        assertEquals(2, journalLines(crates).stream().filter(l -> l.contains("history.old")).count());

        // The old records are only read. The store adds its own marker collection, nothing else changes.
        Map<Path, String> after = files(store());
        after.remove(Path.of("crate_imports.json"));
        assertEquals(before, after);
    }

    @Test void everyRecordThatCanNotBeReadIsReported() throws IOException {
        writeOldData();
        Path crates = dir.resolve("neoessentials/crates");
        start(crates);
        Map<Path, String> reports = files(crates.resolve("imports"));
        assertEquals(3, reports.size());
        String keys = reports.entrySet().stream().filter(e -> e.getKey().toString().endsWith("-keys.txt")).findFirst().orElseThrow().getValue();
        assertTrue(keys.contains("Could not be read, NOT brought over: 2"), keys);
        assertTrue(keys.contains("not-a-uuid:common") && keys.contains("\"many\""), keys);
        String blocks = reports.entrySet().stream().filter(e -> e.getKey().toString().endsWith("-blocks.txt")).findFirst().orElseThrow().getValue();
        assertTrue(blocks.contains("garbage") && blocks.contains("crate_common_2"), blocks);
        String history = reports.entrySet().stream().filter(e -> e.getKey().toString().endsWith("-history.txt")).findFirst().orElseThrow().getValue();
        assertTrue(history.contains("Could not be read, NOT brought over: 1"), history);
    }

    @Test void serversSharingADataStoreImportTheKeysOnlyOnceButEachGetsTheBlocks() throws IOException {
        writeOldData();
        start(dir.resolve("server1/crates"));
        CrateState second = start(dir.resolve("server2/crates"));
        assertEquals(0, second.keys(ALICE, "vote"), "the second server must not hand the same keys out again");
        assertTrue(second.imported("keys"));
        assertTrue(journalLines(dir.resolve("server2/crates")).stream().anyMatch(l -> l.contains("already imported by a server sharing this DataStore")));
        // Each server keeps its crate blocks in its own journal, as the old code read them from the shared store on each.
        assertEquals(new CrateState.Block("common", "crate_common"), second.block("minecraft:overworld@10,64,-3"));
        assertEquals(2, second.blocks().size());
        assertEquals(2, journalLines(dir.resolve("server2/crates")).stream().filter(l -> l.contains("history.old")).count());
        // And a third start of the second server brings nothing in twice.
        CrateState again = start(dir.resolve("server2/crates"));
        assertEquals(2, again.blocks().size());
        assertEquals(2, journalLines(dir.resolve("server2/crates")).stream().filter(l -> l.contains("history.old")).count());
    }

    @Test void aServerWithoutOldDataStartsEmpty() throws IOException {
        CrateState s = start(dir.resolve("neoessentials/crates"));
        assertTrue(s.blocks().isEmpty());
        assertTrue(s.imported("keys"));
    }

    @Test void theBundledCratesFileReads() throws IOException {
        JsonObject root = JsonParser.parseString(Files.readString(Path.of("src/main/resources/data/config/neoessentials/crates.json"))).getAsJsonObject();
        List<String> problems = new ArrayList<>();
        Map<String, CrateDefinition> crates = CrateDefinition.all(root, problems);
        assertEquals(List.of(), problems);
        CrateDefinition common = crates.get("common");
        assertEquals(CrateDefinition.Animation.ROULETTE, common.animation());
        assertEquals(List.of("diamonds", "iron", "emerald_block"), common.rewards().stream().map(CrateDefinition.Reward::id).toList());
        assertEquals(5 * 100.0 / 85, common.chance(common.rewards().get(2)), 1e-9);
        assertTrue(common.rewards().get(2).broadcastRare());
    }

    @Test void aBadCrateIsLeftOutAndNamed() {
        JsonObject root = JsonParser.parseString("""
            { "crates": {
                "good": { "displayName": "Good", "rewards": [ { "weight": 1, "money": 5 }, { "weight": 2 } ] },
                "bad": { "rewards": [ { "money": -5 } ] }
            } }""").getAsJsonObject();
        List<String> problems = new ArrayList<>();
        Map<String, CrateDefinition> crates = CrateDefinition.all(root, problems);
        assertEquals(List.of("good"), List.copyOf(crates.keySet()));
        assertEquals(List.of("reward1", "reward2"), crates.get("good").rewards().stream().map(CrateDefinition.Reward::id).toList());
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).startsWith("crate 'bad'"));
    }

    void setMarker(String state, String token) {
        JsonFileDataStore store = new JsonFileDataStore(store().toFile());
        JsonObject marker = new JsonObject();
        marker.addProperty("state", state);
        marker.addProperty("token", token);
        marker.addProperty("time", "2026-12-17T11:00:00Z");
        store.put(CrateImport.MARKERS, "keys", marker);
        store.close();
    }

    JsonObject marker() {
        JsonFileDataStore store = new JsonFileDataStore(store().toFile());
        try {
            return store.get(CrateImport.MARKERS, "keys");
        } finally {
            store.close();
        }
    }

    @Test void aFailedReadKeepsTheCratesOffAndImportsNothing() throws IOException {
        writeOldData();
        Path crates = dir.resolve("neoessentials/crates");
        assertThrows(IOException.class, () -> start(crates, OldCrateData.KEYS));
        assertNull(marker(), "no claim on the keys either");
        assertTrue(journalLines(crates).stream().noneMatch(l -> l.contains("import")), "nothing is noted as imported");

        CrateState s = start(crates);
        assertEquals(3, s.keys(ALICE, "vote"), "the next start imports them");
        assertEquals("done", marker().get("state").getAsString());
    }

    @Test void aFailedReadOfTheBlocksIsNotNoBlocks() throws IOException {
        writeOldData();
        Path crates = dir.resolve("neoessentials/crates");
        assertThrows(IOException.class, () -> start(crates, OldCrateData.HOLOGRAMS));
        CrateState s = start(crates);
        assertEquals(2, s.blocks().size());
        assertEquals(new CrateState.Block("common", "crate_common"), s.block("minecraft:overworld@10,64,-3"));
    }

    /** Another server sharing the store claimed the keys and has not finished: skip them, ask again next time. */
    @Test void keysClaimedByAnotherServerAreLeftToIt() throws IOException {
        writeOldData();
        setMarker("claimed", "someone-else");
        Path crates = dir.resolve("server2/crates");
        CrateState s = start(crates);
        assertEquals(0, s.keys(ALICE, "vote"));
        assertFalse(s.imported("keys"), "not done here, so the next start checks again");
        assertTrue(s.imported("blocks"));

        setMarker("done", "someone-else");
        CrateState later = start(crates);
        assertEquals(0, later.keys(ALICE, "vote"));
        assertTrue(later.imported("keys"));
        assertTrue(journalLines(crates).stream().anyMatch(l -> l.contains("already imported by a server sharing this DataStore")));
    }

    /** A crash after the claim but before the import: the claim is this server's own, so it finishes. */
    @Test void aServerFinishesItsOwnClaimAfterACrash() throws IOException {
        writeOldData();
        Path crates = dir.resolve("neoessentials/crates");
        Files.createDirectories(crates);
        Files.writeString(crates.resolve("import-claim-keys.txt"), "my-token\n");
        setMarker("claimed", "my-token");

        CrateState s = start(crates);
        assertEquals(3, s.keys(ALICE, "vote"));
        assertEquals("done", marker().get("state").getAsString());
        assertFalse(Files.exists(crates.resolve("import-claim-keys.txt")), "the claim is finished");

        // Another server now sees it done and imports nothing.
        CrateState other = start(dir.resolve("server2/crates"));
        assertEquals(0, other.keys(ALICE, "vote"));
    }
}
