package com.zerog.neoessentials.crates;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zerog.neoessentials.crates.CrateBook.Key;
import com.zerog.neoessentials.crates.CrateBook.Opening;
import com.zerog.neoessentials.crates.CrateBook.Refusal;
import com.zerog.neoessentials.crates.CrateState.Pending;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Keys, openings and hand-overs, and what a restart or crash does to them. */
class CrateBookTest {
    static final UUID ALICE = UUID.fromString("165050d9-86e2-3846-9415-a9ba682ff149");
    static final UUID BOB = UUID.fromString("ec9241e2-5d64-3e78-a7a8-7cf43ac66ce9");
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneId.of("Europe/Berlin"));
    /** The layout of the bundled crates.json, plus a money reward and a reward that is never won. */
    static final CrateDefinition COMMON = CrateDefinition.fromJson("Common", JsonParser.parseString("""
        {
          "displayName": "&7Common Crate",
          "animation": "roulette",
          "keyItem": { "item": "minecraft:tripwire_hook", "count": 1 },
          "rewards": [
            { "id": "diamonds", "weight": 30, "item": { "item": "minecraft:diamond", "count": 3 }, "broadcastRare": false },
            { "id": "cash", "weight": 20, "money": "250.50", "commands": ["say {player} got cash"] },
            { "id": "never", "weight": 0, "item": { "item": "minecraft:dirt", "count": 1 } }
          ]
        }""").getAsJsonObject());
    static final CrateDefinition EMPTY = CrateDefinition.fromJson("empty", JsonParser.parseString("{\"displayName\":\"Empty\"}").getAsJsonObject());

    @TempDir Path dir;

    Journal journal() throws IOException { return new Journal(dir.resolve("journal"), CLOCK); }

    @Test void keysAreGivenTakenAndRememberedAcrossRestarts() throws IOException {
        try (Journal j = journal()) {
            CrateBook book = new CrateBook(j, new Random(1));
            assertEquals(3, book.giveKeys(ALICE, "Alice", "Common", 3, "console", "vote PMC"));
            assertEquals(2, book.takeKeys(ALICE, "Alice", "common", 2, "console"));
            assertEquals(1, book.takeKeys(ALICE, "Alice", "common", 5, "console"), "takes only what there is");
            assertEquals(0, book.takeKeys(ALICE, "Alice", "common", 1, "console"));
            book.giveKeys(BOB, "Bob", "vote", 7, "vote", "");
        }
        try (Journal j = journal()) {
            assertEquals(0, j.state().keys(ALICE, "common"));
            assertEquals(7, j.state().keys(BOB, "VOTE"));
        }
    }

    @Test void openingSpendsOneKeyAndRecordsTheRewardUntilHandedOver() throws IOException {
        try (Journal j = journal()) {
            CrateBook book = new CrateBook(j, new Random(1));
            assertEquals(Refusal.NO_KEYS, book.open(ALICE, "Alice", COMMON, new Key.Virtual()).refusal());
            book.giveKeys(ALICE, "Alice", "common", 1, "console", "");
            Opening o = book.open(ALICE, "Alice", COMMON, new Key.Virtual());
            assertNull(o.refusal());
            assertEquals(0, book.state().keys(ALICE, "common"));
            assertEquals(List.of(o.opened()), book.state().pending(ALICE));
            assertEquals(Refusal.NO_KEYS, book.open(ALICE, "Alice", COMMON, new Key.Virtual()).refusal(), "one key, one opening");

            Pending handed = book.deliver(o.opened().id(), "Alice", "crates");
            assertEquals(o.opened(), handed);
            assertNull(book.deliver(o.opened().id(), "Alice", "crates"), "a reward is handed over once");
            assertTrue(book.state().pending(ALICE).isEmpty());
        }
    }

    @Test void aCrateWithoutRewardsKeepsTheKey() throws IOException {
        try (Journal j = journal()) {
            CrateBook book = new CrateBook(j, new Random(1));
            book.giveKeys(ALICE, "Alice", "empty", 1, "console", "");
            assertEquals(Refusal.NO_REWARDS, book.open(ALICE, "Alice", EMPTY, new Key.Virtual()).refusal());
            assertEquals(1, book.state().keys(ALICE, "empty"));
        }
    }

    @Test void aCrashBeforeTheHandOverKeepsTheRewardForTheNextJoin() throws IOException {
        long id;
        try (Journal j = journal()) {
            CrateBook book = new CrateBook(j, new Random(1));
            book.giveKeys(ALICE, "Alice", "common", 1, "console", "");
            id = book.open(ALICE, "Alice", COMMON, new Key.Virtual()).opened().id();
        }
        try (Journal j = journal()) {
            CrateBook book = new CrateBook(j, new Random(1));
            assertEquals(0, book.state().keys(ALICE, "common"), "the key stays spent");
            assertEquals(id, book.state().pending(ALICE).get(0).id());
            book.deliver(id, "Alice", "crates");
        }
        try (Journal j = journal()) {
            assertTrue(j.state().pending(ALICE).isEmpty(), "after the hand-over line it never comes back");
        }
    }

    @Test void theWonRewardIsKeptAsItWasWonAndNeverOneWithoutWeight() throws IOException {
        try (Journal j = journal()) {
            CrateBook book = new CrateBook(j, new Random(7));
            book.giveKeys(ALICE, "Alice", "common", 200, "console", "");
            Map<String, Integer> won = new HashMap<>();
            for (int i = 0; i < 200; i++) {
                Pending p = book.open(ALICE, "Alice", COMMON, new Key.Virtual()).opened();
                won.merge(p.rewardId(), 1, Integer::sum);
                assertEquals(COMMON.rewards().stream().filter(r -> r.id().equals(p.rewardId())).findFirst().orElseThrow().toJson(), p.reward());
            }
            assertNull(won.get("never"));
            assertTrue(won.get("diamonds") > won.get("cash"), "30 against 20: " + won);
        }
    }

    @Test void keyItemBatchesOpenAtMostAsOftenAsTheyHadKeys() throws IOException {
        try (Journal j = journal()) {
            CrateBook book = new CrateBook(j, new Random(1));
            String serial = book.mintKeyItems(ALICE, "Alice", "common", 2, "console");
            Key.Item key = new Key.Item(serial);
            assertNull(book.open(ALICE, "Alice", COMMON, key).refusal());
            // A copy of the stack, after a rollback or a glitch, carries the same batch.
            assertNull(book.open(BOB, "Bob", COMMON, key).refusal());
            assertEquals(Refusal.KEY_USED_UP, book.open(ALICE, "Alice", COMMON, key).refusal());
            assertEquals(Refusal.KEY_UNKNOWN, book.open(ALICE, "Alice", COMMON, new Key.Item("0123456789abcdef")).refusal());
            assertNull(book.open(ALICE, "Alice", COMMON, new Key.Item(null)).refusal(), "key items from before the rewrite still work");
        }
        try (Journal j = journal()) {
            assertEquals(new CrateState.Serial("common", 2, 2), j.state().serials.values().iterator().next());
        }
    }

    @Test void moneyThatCouldNotBePaidIsOwedAsItsOwnPendingReward() throws IOException {
        try (Journal j = journal()) {
            CrateBook book = new CrateBook(j, new Random(1));
            book.giveKeys(ALICE, "Alice", "common", 1, "console", "");
            Pending p = book.open(ALICE, "Alice", COMMON, new Key.Virtual()).opened();
            book.deliver(p.id(), "Alice", "crates");
            JsonObject rest = new JsonObject();
            rest.addProperty("money", "250.50");
            Pending owed = book.owe(p, rest, "economy off");
            assertTrue(owed.id() > p.id());
            assertEquals(List.of(owed), book.state().pending(ALICE));
        }
        try (Journal j = journal()) {
            assertEquals("250.50", j.state().pending(ALICE).get(0).reward().get("money").getAsString());
        }
    }

    @Test void aLineCutOffByACrashIsSetAsideAndNeverHappened() throws IOException {
        try (Journal j = journal()) {
            new CrateBook(j, new Random(1)).giveKeys(ALICE, "Alice", "common", 1, "console", "");
        }
        Path file = dir.resolve("journal/journal-000000000001.log");
        Files.writeString(file, "2026-12-17 13:00:00 +01:00  #2  keys.give  player=" + ALICE + " crate=common amount=5 ke",
            java.nio.file.StandardOpenOption.APPEND);
        try (Journal j = journal()) {
            assertEquals(1, j.state().keys(ALICE, "common"));
            assertEquals(1, j.state().seq());
            new CrateBook(j, new Random(1)).giveKeys(ALICE, "Alice", "common", 1, "console", "");
        }
        try (Journal j = journal()) {
            assertEquals(2, j.state().keys(ALICE, "common"));
        }
        try (var files = Files.list(dir.resolve("journal"))) {
            assertTrue(files.anyMatch(f -> f.getFileName().toString().startsWith("unfinished-")));
        }
    }

    @Test void aDamagedLineStopsTheCratesInsteadOfGuessing() throws IOException {
        try (Journal j = journal()) {
            CrateBook book = new CrateBook(j, new Random(1));
            book.giveKeys(ALICE, "Alice", "common", 1, "console", "");
            book.giveKeys(ALICE, "Alice", "common", 1, "console", "");
        }
        Path file = dir.resolve("journal/journal-000000000001.log");
        String text = Files.readString(file);
        Files.writeString(file, text.replace("#1  keys.give", "#1  keys.gift"));
        IOException e = assertThrows(IOException.class, this::journal);
        assertTrue(e.getMessage().contains("line 3"), e.getMessage());
    }

    @Test void largeJournalsStartFromTheSnapshotAndGiveTheSameState() throws IOException {
        String before;
        try (Journal j = new Journal(dir.resolve("journal"), CLOCK, 2_000)) {
            CrateBook book = new CrateBook(j, new Random(3));
            for (int i = 0; i < 40; i++) {
                book.giveKeys(i % 2 == 0 ? ALICE : BOB, "x", "common", 2, "console", "");
                Pending p = book.open(i % 2 == 0 ? ALICE : BOB, "x", COMMON, new Key.Virtual()).opened();
                if (i % 3 == 0) book.deliver(p.id(), "x", "crates");
            }
            before = j.state().toJson().toString();
            assertTrue(j.files().size() > 3);
        }
        try (Journal j = journal()) {
            assertEquals(before, j.state().toJson().toString());
        }
        Files.writeString(dir.resolve("journal/state.json"), "{ damaged");
        try (Journal j = journal()) {
            assertEquals(before, j.state().toJson().toString(), "without the snapshot every file is read");
        }
    }

    @Test void onlyOneServerCanUseAJournal() throws IOException {
        try (Journal j = journal()) {
            assertThrows(IOException.class, this::journal);
        }
    }

    @Test void aRefusedEntryWritesNothing() throws IOException {
        try (Journal j = journal()) {
            assertThrows(IllegalArgumentException.class, () -> j.write("deliver", Map.of("id", "99")));
            assertEquals(0, j.state().seq());
        }
        try (var files = Files.list(dir.resolve("journal"))) {
            assertTrue(files.noneMatch(f -> f.getFileName().toString().endsWith(".log")));
        }
    }

    @Test void theJournalIsReadableText() throws IOException {
        try (Journal j = journal()) {
            CrateBook book = new CrateBook(j, new Random(1));
            book.giveKeys(ALICE, "Alice", "common", 1, "console", "vote from \"PMC\"\nfake line");
            book.open(ALICE, "Alice", COMMON, new Key.Virtual());
        }
        List<String> lines = Files.readAllLines(dir.resolve("journal/journal-000000000001.log"), StandardCharsets.UTF_8);
        assertEquals(4, lines.size(), "two header lines, two entries; a note can't add a line: " + lines);
        assertTrue(lines.get(2).startsWith("2026-12-17 13:00:00 +01:00  #1  keys.give  player=" + ALICE + " name=Alice crate=common amount=1 keys=1 by=console note="), lines.get(2));
        assertTrue(lines.get(3).contains("  #2  open  id=1 player=" + ALICE + " name=Alice crate=common key=virtual keys=0 reward="), lines.get(3));
    }
}
