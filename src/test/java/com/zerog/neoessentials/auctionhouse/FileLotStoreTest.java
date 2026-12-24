package com.zerog.neoessentials.auctionhouse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** The journal behind the auction house on servers without MySQL. */
class FileLotStoreTest {
    static final UUID ALICE = new UUID(0, 1);
    static final Instant NOW = Instant.parse("2026-12-17T12:00:00Z");

    @TempDir Path dir;

    static Lot draft(int n) {
        return Lot.listing(ALICE, "Alice", "{\"id\":\"minecraft:stone\",\"count\":" + n + "}", "minecraft:stone", n, "Stone", "coins", 100L * n,
            NOW, NOW.plusSeconds(3600));
    }

    Path journal() { return dir.resolve("journal.jsonl"); }

    @Test void aSecondServerCantOpenTheSameFolder() throws IOException {
        try (FileLotStore store = new FileLotStore(dir)) {
            assertThrows(IOException.class, () -> new FileLotStore(dir));
        }
    }

    @Test void aChangeOnlyAppliesToTheVersionItWasMadeFrom() throws IOException {
        try (FileLotStore store = new FileLotStore(dir)) {
            Lot lot = store.add(draft(1));
            Lot claimed = store.change(lot, lot.claimedBy(new Lot.Claim(UUID.randomUUID(), "b", "t", NOW))).orElseThrow();
            assertEquals(2, claimed.version());
            assertTrue(store.change(lot, lot.done()).isEmpty(), "an old version can't be changed");
            assertTrue(store.change(claimed, claimed.done()).isPresent());
            assertTrue(store.loadAll().isEmpty(), "handed out");
        }
        try (FileLotStore store = new FileLotStore(dir)) {
            assertTrue(store.loadAll().isEmpty());
            assertEquals(2, store.add(draft(2)).id(), "ids are never used twice");
        }
    }

    @Test void aLineCutOffByACrashIsDroppedAndKept() throws IOException {
        try (FileLotStore store = new FileLotStore(dir)) {
            store.add(draft(1));
        }
        Files.writeString(journal(), "1234abcd {\"lot\":{\"id\":2", StandardOpenOption.APPEND);
        try (FileLotStore store = new FileLotStore(dir)) {
            assertEquals(1, store.loadAll().size());
            assertEquals(2, store.add(draft(2)).id());
        }
        try (Stream<Path> files = Files.list(dir)) {
            assertEquals(1, files.filter(f -> f.getFileName().toString().startsWith("unfinished-")).count());
        }
        try (FileLotStore store = new FileLotStore(dir)) {
            assertEquals(2, store.loadAll().size());
        }
    }

    @Test void damageInsideTheJournalStopsIt() throws IOException {
        try (FileLotStore store = new FileLotStore(dir)) {
            store.add(draft(1));
            store.add(draft(2));
        }
        String text = Files.readString(journal());
        Files.writeString(journal(), text.replaceFirst("\"count\":1", "\"count\":9"));
        IOException e = assertThrows(IOException.class, () -> new FileLotStore(dir));
        assertTrue(e.getMessage().contains("line 1"), e.getMessage());
    }

    @Test void theJournalIsRewrittenWhenItGrowsAndTheOldOneIsKept() throws IOException {
        Lot kept;
        try (FileLotStore store = new FileLotStore(dir, 2_000)) {
            assertTrue(store.importOnce("old", List.of(draft(1).withId(40))));
            kept = store.add(draft(2));
            for (int i = 0; i < 30; i++) {
                Lot lot = store.add(draft(3));
                store.change(lot, lot.done());
            }
        }
        try (Stream<Path> files = Files.list(dir.resolve("history"))) {
            assertFalse(files.toList().isEmpty());
        }
        assertTrue(Files.size(journal()) < 6_000, "the journal holds only what is current");
        try (FileLotStore store = new FileLotStore(dir, 2_000)) {
            assertEquals(List.of(40L, kept.id()), store.loadAll().stream().map(Lot::id).toList());
            assertFalse(store.importOnce("old", List.of(draft(1).withId(41))), "the import marker survives the rewrite");
            assertEquals(kept.id() + 31, store.add(draft(4)).id(), "and so does the next id");
        }
    }

    @Test void anImportIsOneLineAndHappensOnce() throws IOException {
        try (FileLotStore store = new FileLotStore(dir)) {
            assertTrue(store.importOnce("m", List.of(draft(1).withId(7), draft(2).withId(9))));
            assertFalse(store.importOnce("m", List.of(draft(3).withId(11))));
            assertEquals(10, store.add(draft(4)).id());
        }
        assertEquals(2, Files.readAllLines(journal(), StandardCharsets.UTF_8).size()); // the import, and the new lot
        try (FileLotStore store = new FileLotStore(dir)) {
            assertEquals(List.of(7L, 9L, 10L), store.loadAll().stream().map(Lot::id).toList());
            assertFalse(store.importOnce("m", List.of()));
        }
    }
}
