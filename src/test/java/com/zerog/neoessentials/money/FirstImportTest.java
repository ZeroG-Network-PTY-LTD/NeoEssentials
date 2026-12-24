package com.zerog.neoessentials.money;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.AccountRules;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.FileLedger;
import com.zerog.neoessentials.bank.Records;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** The first start of the bank on a server that used the old economy. */
class FirstImportTest {
    static final Currency COINS = MoneyTest.COINS;
    static final UUID ALICE = MoneyTest.ALICE;
    static final UUID BOB = MoneyTest.BOB;
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneOffset.UTC);

    @TempDir Path dir;

    Path data() { return dir.resolve("neoessentials"); }
    Path config() { return dir.resolve("config"); }

    void write(Path file, String json) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, json);
    }

    /** Every file under the folder with its content, to show nothing old was changed. */
    Map<Path, String> snapshot(Path folder) throws IOException {
        Map<Path, String> files = new HashMap<>();
        if (!Files.exists(folder)) return files;
        try (Stream<Path> all = Files.walk(folder)) {
            for (Path f : all.filter(Files::isRegularFile).toList()) files.put(folder.relativize(f), Files.readString(f));
        }
        return files;
    }

    /**
     * One start: opens everything, imports, closes. Returns the balances afterwards.
     *
     * @param failing storage collections whose reads fail at this start
     */
    Map<AccountId, Long> start(String... failing) throws IOException {
        FailingStore store = new FailingStore(new JsonFileDataStore(data().resolve("store").toFile()), failing);
        Saves saves = new Saves(store);
        Bank bank = new Bank(new FileLedger(data().resolve("bank/ledger")), AccountRules.between(Long.MIN_VALUE, Long.MAX_VALUE), List.of(COINS), CLOCK);
        Records records = new Records(data().resolve("bank/records"), bank, a -> null, CLOCK);
        try {
            OldData.LegacyFiles legacy = OldData.LegacyFiles.in(data(), config());
            FirstImport.run(bank, COINS, records, saves, new PayToggles(saves, true, false), new Prices(saves), new Activity(saves), legacy);
            return bank.balances(COINS);
        } finally {
            records.close();
            bank.close();
            saves.close();
            store.close();
        }
    }

    @Test void importsTheOldFilesFromBeforeTheDataStoreOnceAndLeavesThemAlone() throws IOException {
        write(data().resolve("balances.json"), """
            { "_comment": "skipped", "%s": "12.345", "%s": 7, "not-a-uuid": "1" }""".formatted(ALICE, BOB));
        write(data().resolve("balances_activity.json"), """
            { "%s": 1700000000000 }""".formatted(ALICE));
        write(data().resolve("paytoggles.json"), """
            { "%s": false, "%s": "maybe" }""".formatted(ALICE, BOB));
        write(data().resolve("transaction_history.json"), """
            { "%s": ["Received 5 from Bob", "Paid 2 to Bob"] }""".formatted(ALICE));
        write(config().resolve("worth.json"), """
            { "worth": { "diamond": 100, "minecraft:dirt": "0.5", "stone": 0, "bad": "x" } }""");
        Map<Path, String> before = snapshot(dir);
        long importStarted = System.currentTimeMillis();

        Map<AccountId, Long> balances = start();
        assertEquals(1234L, balances.get(AccountId.player(ALICE)), "12.345 is rounded half even to the cent");
        assertEquals(700L, balances.get(AccountId.player(BOB)));

        // The old files are exactly as they were.
        Map<Path, String> after = snapshot(dir);
        before.forEach((file, text) -> assertEquals(text, after.get(file), file.toString()));

        // A second start imports nothing again.
        Map<AccountId, Long> again = start();
        assertEquals(balances, again);

        JsonFileDataStore store = new JsonFileDataStore(data().resolve("store").toFile());
        try {
            assertEquals(false, store.get(PayToggles.COLLECTION, ALICE.toString()).get("accepts").getAsBoolean());
            assertNull(store.get(PayToggles.COLLECTION, BOB.toString()), "an unreadable toggle is reported, not guessed");
            assertEquals("100", store.get(Prices.COLLECTION, "minecraft:diamond").get("price").getAsString());
            assertEquals("0.5", store.get(Prices.COLLECTION, "minecraft:dirt").get("price").getAsString());
            assertNull(store.get(Prices.COLLECTION, "minecraft:stone"), "a price of zero is not a price");
            long aliceActive = store.get(Activity.COLLECTION, ALICE.toString()).get("time").getAsLong();
            assertTrue(aliceActive >= importStarted, "an old activity time from 2023 counts from the import, so the account is not closed at once");
        } finally {
            store.close();
        }

        String statement = Files.readString(data().resolve("bank/records/accounts/player-" + ALICE + ".log"));
        assertTrue(statement.contains("#   Received 5 from Bob"), statement);
        assertEquals(1, statement.split("# Old history from", -1).length - 1, "old history is added once, also after two starts");
        String imports = String.join("\n", snapshot(data().resolve("bank/records/imports")).values());
        assertTrue(imports.contains("not-a-uuid"), "unreadable balance listed: " + imports);
        assertTrue(imports.contains("maybe"), "unreadable pay toggle listed");
        assertTrue(imports.contains("bad"), "unreadable price listed");
    }

    @Test void prefersTheDataStoreCollectionsOverOlderFiles() throws IOException {
        write(data().resolve("store/economy_balances.json"), """
            { "%s": { "balance": "600.0", "lastActivity": 1765900000000 },
              "%s": { "balance": "broken" } }""".formatted(ALICE, BOB));
        write(data().resolve("balances.json"), """
            { "%s": "999" }""".formatted(ALICE));
        Map<AccountId, Long> balances = start();
        assertEquals(60000L, balances.get(AccountId.player(ALICE)));
        assertNull(balances.get(AccountId.player(BOB)), "a broken balance is reported, not imported");
        long total = balances.values().stream().mapToLong(Long::longValue).sum();
        assertEquals(0, total, "every unit came from the server account");
    }

    boolean marked(String part) {
        JsonFileDataStore store = new JsonFileDataStore(data().resolve("store").toFile());
        try {
            return store.get(FirstImport.MARKERS, part) != null;
        } finally {
            store.close();
        }
    }

    String adminLog() throws IOException {
        Path log = data().resolve("bank/records/admin/2026-12.log");
        return Files.exists(log) ? Files.readString(log) : "";
    }

    /** A database error after connecting must not look like "no old balances" and lock in an empty import. */
    @Test void aFailedBalanceReadNeverFallsBackToTheOldFile() throws IOException {
        write(data().resolve("store/economy_balances.json"), """
            { "%s": { "balance": "600.0" } }""".formatted(ALICE));
        write(data().resolve("balances.json"), """
            { "%s": "999" }""".formatted(ALICE));
        IOException off = assertThrows(IOException.class, () -> start("economy_balances"));
        assertTrue(off.getMessage().contains("old balances were not imported"), off.getMessage());
        assertFalse(marked("balances"), "no marker, so the next start tries again");

        Map<AccountId, Long> balances = start();
        assertEquals(60000L, balances.get(AccountId.player(ALICE)), "the next start imports the collection, not the stale file");
        assertTrue(marked("balances"));
    }

    @Test void aCorruptBalanceCollectionKeepsTheEconomyOff() throws IOException {
        write(data().resolve("store/economy_balances.json"), "{ \"%s\": { \"balance\": ".formatted(ALICE));
        write(data().resolve("balances.json"), """
            { "%s": "999" }""".formatted(ALICE));
        IOException off = assertThrows(IOException.class, this::start);
        assertFalse(marked("balances"));
        assertTrue(off.getMessage().contains("because the storage collection 'economy_balances'"),
            "no capital letter in the middle of the sentence: " + off.getMessage());
    }

    @Test void aCauseGoesOnMidSentence() {
        assertEquals("the storage collection 'x' could not be read", FirstImport.midSentence("The storage collection 'x' could not be read"));
        assertEquals("MySQL is down", FirstImport.midSentence("MySQL is down"), "a name in capitals stays");
        assertEquals("test: reading x failed", FirstImport.midSentence("test: reading x failed"));
        assertEquals("of an unknown error", FirstImport.midSentence(null));
        assertEquals("a file is missing", FirstImport.midSentence("A file is missing"), "a one-letter first word is lowered too");
        assertEquals("I could not read it", FirstImport.midSentence("I could not read it"));
        assertEquals("x", FirstImport.midSentence("X"));
    }

    @Test void aCorruptOldFileIsNotNoData() throws IOException {
        write(data().resolve("balances.json"), "{ \"%s\": ".formatted(ALICE));
        IOException off = assertThrows(IOException.class, this::start);
        assertTrue(off.getMessage().contains("balances.json"), off.getMessage());
        assertFalse(marked("balances"));
    }

    /** Settings the economy can start without: the part is logged as failed and runs again next time. */
    @Test void aFailedSettingsReadIsLoggedAndTriedAgain() throws IOException {
        write(data().resolve("store/pay_toggles.json"), """
            { "%s": { "enabled": false } }""".formatted(ALICE));
        write(data().resolve("paytoggles.json"), """
            { "%s": true }""".formatted(ALICE));
        start("pay_toggles");
        assertFalse(marked("pay_toggles"));
        assertTrue(marked("balances") && marked("item_prices"), "the other parts still ran");
        assertTrue(adminLog().contains("Economy import of pay toggles FAILED"), adminLog());

        start();
        assertTrue(marked("pay_toggles"));
        JsonFileDataStore store = new JsonFileDataStore(data().resolve("store").toFile());
        try {
            assertFalse(store.get(PayToggles.COLLECTION, ALICE.toString()).get("accepts").getAsBoolean(),
                "from the collection, not the older file");
        } finally {
            store.close();
        }
    }

    @Test void theEconomyDoesNotRunOnSettingsItCouldNotRead() {
        JsonFileDataStore inner = new JsonFileDataStore(data().resolve("store").toFile());
        FailingStore store = new FailingStore(inner, PayToggles.COLLECTION, Prices.COLLECTION, Activity.COLLECTION);
        Saves saves = new Saves(store);
        try {
            assertThrows(IOException.class, () -> new PayToggles(saves, true, false));
            assertThrows(IOException.class, () -> new Prices(saves));
            assertThrows(IOException.class, () -> new Activity(saves));
        } finally {
            saves.close();
            store.close();
        }
    }

    @Test void historyRecordsAreReadFromTheStore() throws IOException {
        write(data().resolve("store/transaction_history.json"), """
            { "%s": { "entries": ["one", "two"] }, "junk": { "entries": [] } }""".formatted(ALICE));
        JsonFileDataStore store = new JsonFileDataStore(data().resolve("store").toFile());
        try {
            OldData.Found<List<String>> found = OldData.history(store, OldData.LegacyFiles.in(data(), config()));
            assertEquals(List.of("one", "two"), found.values().get(ALICE.toString()));
            assertEquals(1, found.problems().size());
        } finally {
            store.close();
        }
    }

    @Test void legacyBalanceRecordsMergeBalanceAndActivity() throws IOException {
        write(data().resolve("balances_activity.json"), """
            { "%s": 5 }""".formatted(BOB));
        JsonFileDataStore store = new JsonFileDataStore(data().resolve("store").toFile());
        try {
            OldData.Found<JsonObject> found = OldData.balances(store, OldData.LegacyFiles.in(data(), config()));
            assertEquals(JsonParser.parseString("{\"lastActivity\":5,\"balance\":\"0\"}"), found.values().get(BOB.toString()));
            assertEquals(Map.of(BOB.toString(), 5L), OldData.activity(found).values());
        } finally {
            store.close();
        }
    }
}
