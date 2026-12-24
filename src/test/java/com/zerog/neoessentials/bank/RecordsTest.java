package com.zerog.neoessentials.bank;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;

import static com.zerog.neoessentials.bank.BankTest.ALICE;
import static com.zerog.neoessentials.bank.BankTest.BOB;
import static com.zerog.neoessentials.bank.BankTest.COINS;
import static com.zerog.neoessentials.bank.BankTest.pay;
import static org.junit.jupiter.api.Assertions.*;

class RecordsTest {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneId.of("Europe/Amsterdam"));
    static final String DAY = "2026-12-17";

    @TempDir Path dir;
    Map<AccountId, String> names = new java.util.concurrent.ConcurrentHashMap<>(Map.of(ALICE, "Alice", BOB, "Bob"));

    Path folder() { return dir.resolve("records"); }
    Bank bank() throws IOException {
        return new Bank(new FileLedger(dir.resolve("ledger")), BankTest.RULES, List.of(COINS), CLOCK);
    }
    Records records(Bank bank) { return new Records(folder(), bank, names::get, CLOCK); }
    String read(String path) throws IOException { return Files.readString(folder().resolve(path)); }
    static Path statement(AccountId account) { return Path.of("accounts", account.kind() + "-" + account.id() + ".log"); }

    /** The transaction numbers in a log file, in the order they appear. */
    List<Long> numbers(Path relative) throws IOException {
        List<Long> found = new ArrayList<>();
        for (String line : Files.readAllLines(folder().resolve(relative))) {
            long seq = Records.seqOf(line);
            if (seq > 0) found.add(seq);
        }
        return found;
    }

    Map<String, String> transactionLogs() throws IOException {
        Map<String, String> files = new TreeMap<>();
        for (String sub : List.of("transactions", "accounts", "reasons")) {
            try (Stream<Path> all = Files.walk(folder().resolve(sub))) {
                for (Path f : all.filter(Files::isRegularFile).toList()) files.put(folder().relativize(f).toString(), Files.readString(f));
            }
        }
        return files;
    }

    @Test void everyLogIsWrittenReadably() throws IOException {
        try (Bank bank = bank()) {
            Records records = records(bank);
            BankTest.withAliceAndBob(bank);
            assertTrue(bank.pay(pay(ALICE, BOB, 2_550).move(ALICE, AccountId.TAX, COINS, 50).note("for the house")).ok());
            records.close();
        }
        String daily = read("transactions/" + DAY + ".log");
        String line = daily.lines().filter(l -> Records.seqOf(l) == 3).findFirst().orElseThrow();
        assertTrue(line.startsWith("2026-12-17 13:00:00 +01:00  #3 "), line);
        for (String part : List.of("pay", "$26.00", "Alice -> Bob, tax", "by test", "Alice $100.00 -> $74.00",
                                   "Bob $0.00 -> $25.50", "tax $0.00 -> $0.50", "\"for the house\"")) {
            assertTrue(line.contains(part), part + " missing in: " + line);
        }
        String alice = read(statement(ALICE).toString());
        assertTrue(alice.contains("# Name: Alice"));
        String paid = alice.lines().filter(l -> Records.seqOf(l) == 3).findFirst().orElseThrow();
        assertTrue(paid.contains("-$26.00") && paid.contains("$100.00 -> $74.00") && paid.contains("to Bob, tax"), paid);
        assertTrue(read("accounts/system-tax.log").contains("+$0.50"));
        assertTrue(read("accounts/system-server.log").contains("-$100.00"));
        assertEquals(List.of(3L), numbers(Path.of("reasons", "pay", "2026-12.log")));
        assertEquals(List.of(1L, 2L), numbers(Path.of("reasons", "account", "2026-12.log")));
        String balances = read("balances/" + DAY + ".txt");
        assertTrue(balances.contains("Money in circulation: $99.50 in 2 accounts"), balances);
        String aliceRow = balances.lines().filter(l -> l.contains(ALICE.toString())).findFirst().orElseThrow();
        assertTrue(aliceRow.trim().startsWith("Alice "), "the name stands next to the id: " + aliceRow);
    }

    /** A long reason from a mod used to push every column after it out of line. */
    @Test void longReasonsKeepTheColumnsInLine() throws IOException {
        String longReason = "mymod:quest.reward.for.a.very.long.chain";
        try (Bank bank = bank()) {
            Records records = records(bank);
            BankTest.withAliceAndBob(bank);
            assertTrue(bank.pay(pay(ALICE, BOB, 100)).ok());
            assertTrue(bank.pay(Payment.of(longReason, "test").move(ALICE, BOB, COINS, 100)).ok());
            assertFalse(bank.pay(Payment.of(longReason, "test").move(BOB, ALICE, COINS, 1_000_000)).ok());
            assertFalse(bank.pay(pay(BOB, ALICE, 1_000_000)).ok());
            records.close();
        }
        for (String file : List.of("transactions/" + DAY + ".log", statement(ALICE).toString())) {
            List<String> lines = read(file).lines().filter(l -> Records.seqOf(l) >= 3).toList();
            assertEquals(2, lines.size(), file);
            assertEquals(lines.get(0).indexOf(" by "), lines.get(1).indexOf(" by "), "columns line up in " + file + ":\n" + String.join("\n", lines));
            assertTrue(lines.get(1).endsWith("reason: " + longReason), "the full reason is at the end: " + lines.get(1));
        }
        List<String> refused = read("refused/" + DAY + ".log").lines().filter(l -> l.contains("refused")).toList();
        assertEquals(2, refused.size(), String.join("\n", refused));
        assertEquals(refused.get(0).indexOf(" by "), refused.get(1).indexOf(" by "), String.join("\n", refused));
    }

    /** The import may run again after a crash between writing old history and noting it done. */
    @Test void oldHistoryIsAddedToAStatementOnlyOnce() throws IOException {
        try (Bank bank = bank()) {
            Records records = records(bank);
            records.oldHistory(ALICE, "the old file", List.of("Received 5 from Bob"));
            assertTrue(records.flush());
            records.close();
            Records again = records(bank);
            again.oldHistory(ALICE, "the old file", List.of("Received 5 from Bob"));
            again.close();
        }
        String alice = read(statement(ALICE).toString());
        assertEquals(1, alice.split("# Old history from", -1).length - 1, alice);
    }

    /** An import report is not in the ledger, so a write error must not lose it. */
    @Test void anImportReportThatHitAWriteErrorIsWrittenLater() throws IOException {
        try (Bank bank = bank()) {
            Records records = records(bank);
            records.flush();
            Path blocker = folder().resolve("imports");
            Files.createDirectories(folder());
            Files.writeString(blocker, "not a folder");
            records.importReport("pay toggles", "the old file", List.of("a"), List.of());
            assertFalse(records.flush(), "not written yet");
            Files.delete(blocker);
            assertTrue(records.flush(), "written once the folder can be made");
            records.close();
        }
        try (Stream<Path> reports = Files.list(folder().resolve("imports"))) {
            assertEquals(1, reports.count());
        }
        String admin = read("admin/2026-12.log");
        assertEquals(1, admin.split("Import of pay toggles", -1).length - 1, admin);
    }

    /** A mod's reason ({@code mymod:quest.reward}, through the economy API) gets its own folder, away from built-in kinds. */
    @Test void aModsReasonIsFiledUnderItsModId() throws IOException {
        try (Bank bank = bank()) {
            Records records = records(bank);
            BankTest.withAliceAndBob(bank);
            assertTrue(bank.pay(Payment.of("mymod:quest.reward", "mymod").move(AccountId.SERVER, ALICE, COINS, 500).note("Quest 7")).ok());
            records.close();
        }
        assertEquals(List.of(3L), numbers(Path.of("reasons", "mod-mymod", "2026-12.log")));
        String line = read("transactions/" + DAY + ".log").lines().filter(l -> Records.seqOf(l) == 3).findFirst().orElseThrow();
        assertTrue(line.contains("mymod:quest.reward") && line.contains("by mymod") && line.contains("\"Quest 7\""), line);
        assertEquals("mod-mymod", Records.kind("mymod:quest.reward"));
        assertEquals("shop", Records.kind("shop.buy"));
        assertFalse(Records.kind("mod:x").equals(Records.kind("mod.x")), "a mod id can't land in a built-in kind's folder");
    }

    @Test void theDaysBalancesWaitForTheFirstTransaction() throws IOException {
        try (Bank bank = bank()) {
            Records records = records(bank);
            records.flush();
            assertFalse(Files.exists(folder().resolve("balances").resolve(DAY + ".txt")));
            BankTest.withAliceAndBob(bank);
            records.close();
        }
        assertTrue(read("balances/" + DAY + ".txt").contains("in 2 accounts"));
    }

    @Test void playerTextCannotForgeALine() throws IOException {
        names.put(BOB, "Bob\n2026-12-17 13:00:00 +01:00  #77");
        try (Bank bank = bank()) {
            Records records = records(bank);
            BankTest.withAliceAndBob(bank);
            bank.pay(pay(ALICE, BOB, 5).note("hi\r\n2026-12-17 13:00:00 +01:00  #99 fake\u202E\u0000\u2028"));
            records.close();
        }
        for (String file : List.of("transactions/" + DAY + ".log", statement(ALICE).toString(), statement(BOB).toString())) {
            List<String> lines = Files.readAllLines(folder().resolve(file));
            assertTrue(lines.stream().noneMatch(l -> l.startsWith("2026-12-17 13:00:00 +01:00  #77") || l.startsWith("2026-12-17 13:00:00 +01:00  #99")), file);
            assertTrue(lines.stream().noneMatch(l -> l.chars().anyMatch(c -> c < 32 || c == 0x202E || c == 0x2028)), file);
        }
        assertEquals(List.of(1L, 2L, 3L), numbers(Path.of("transactions", DAY + ".log")));
    }

    @Test void missedTransactionsAreCaughtUpOnceAfterACrash() throws IOException {
        try (Bank bank = bank()) {
            Records records = records(bank);
            BankTest.withAliceAndBob(bank);
            for (int i = 0; i < 3; i++) bank.pay(pay(ALICE, BOB, 10));
            records.close();
            // The server died after these were in the ledger but before they reached the logs.
            for (int i = 0; i < 2; i++) bank.pay(pay(BOB, ALICE, 1));
        }
        // And the note of how far the logs got was older than the logs themselves.
        Files.writeString(folder().resolve("written.txt"), "2\n");
        try (Bank bank = bank()) {
            records(bank).close();
        }
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L), numbers(Path.of("transactions", DAY + ".log")));
        assertEquals(List.of(1L, 3L, 4L, 5L, 6L, 7L), numbers(statement(ALICE)));
        String last = Files.readAllLines(folder().resolve(statement(ALICE))).stream().filter(l -> Records.seqOf(l) == 7).findFirst().orElseThrow();
        assertTrue(last.contains("$99.71 -> $99.72"), last);
        assertEquals("7", read("written.txt").lines().findFirst().orElseThrow());
        assertTrue(read("admin/2026-12.log").contains("Caught up"));
    }

    @Test void deletedLogsAreRebuiltTheSame() throws IOException {
        try (Bank bank = bank()) {
            Records records = records(bank);
            BankTest.withAliceAndBob(bank);
            for (int i = 1; i <= 20; i++) bank.pay(pay(i % 2 == 0 ? ALICE : BOB, i % 2 == 0 ? BOB : ALICE, i).note("no " + i));
            bank.pay(pay(AccountId.SERVER, ALICE, 5).move(ALICE, AccountId.TAX, COINS, 1));
            records.close();
        }
        Map<String, String> original = transactionLogs();
        assertEquals(7, original.size());

        Files.delete(folder().resolve("transactions").resolve(DAY + ".log"));
        Files.delete(folder().resolve(statement(BOB)));
        try (Bank bank = bank()) {
            Records records = records(bank);
            records.rebuild();
            records.close();
        }
        assertEquals(original, transactionLogs());

        try (Stream<Path> all = Files.walk(folder())) {
            for (Path f : all.filter(Files::isRegularFile).filter(f -> !f.startsWith(folder().resolve("admin"))).toList()) {
                if (!f.getFileName().toString().equals("written.txt") && !f.startsWith(folder().resolve("balances"))) Files.delete(f);
            }
        }
        Files.delete(folder().resolve("written.txt"));
        try (Bank bank = bank()) {
            records(bank).close();
        }
        assertEquals(original, transactionLogs());
    }

    @Test void aFloodOfRefusalsBecomesACount() throws IOException {
        try (Bank bank = bank()) {
            Records records = records(bank);
            BankTest.withAliceAndBob(bank);
            for (int i = 0; i < 1_000; i++) assertFalse(bank.pay(pay(BOB, ALICE, 500)).ok());
            assertFalse(bank.pay(pay(ALICE, BOB, 0)).ok());
            records.close();
        }
        List<String> lines = Files.readAllLines(folder().resolve("refused").resolve(DAY + ".log"));
        assertEquals(4, lines.size(), String.join("\n", lines));
        assertTrue(lines.get(1).contains("refused") && lines.get(1).contains("$5.00") && lines.get(1).contains("Bob -> Alice")
            && lines.get(1).contains("why: insufficient funds (Bob)"), lines.get(1));
        assertTrue(lines.get(2).contains("the same refusal 999 more times"), lines.get(2));
        assertTrue(lines.get(3).contains("why: invalid payment (Alice)"), lines.get(3));
    }

    @Test void fileNamesStayInsideTheFolder() throws IOException {
        AccountId odd = AccountId.system("../../evil\nname");
        try (Bank bank = bank()) {
            Records records = records(bank);
            BankTest.withAliceAndBob(bank);
            assertTrue(bank.pay(pay(odd, BOB, 5)).ok());
            records.close();
        }
        try (Stream<Path> accounts = Files.list(folder().resolve("accounts"))) {
            List<String> files = accounts.map(f -> f.getFileName().toString()).filter(f -> f.contains("evil")).toList();
            assertEquals(1, files.size());
            assertTrue(files.get(0).matches("system-______evil_name-[0-9a-f]{8}\\.log"), files.get(0));
        }
        try (Stream<Path> top = Files.list(dir)) {
            assertEquals(List.of("ledger", "records"), top.map(f -> f.getFileName().toString()).sorted().toList());
        }
    }

    @Test void manyAccountsDoNotKeepManyFilesOpen() throws IOException {
        try (Bank bank = bank()) {
            Records records = records(bank);
            for (int i = 0; i < 100; i++) bank.openAccount(AccountId.player(new UUID(7, i)), COINS, 100, "test");
            records.flush();
            assertTrue(records.openFiles() <= 32, "open: " + records.openFiles());
            records.close();
        }
        try (Stream<Path> accounts = Files.list(folder().resolve("accounts"))) {
            assertEquals(101, accounts.count());
        }
    }

    @Test void importsAreReportedWithEveryProblem() throws IOException {
        LegacyBalances old = LegacyBalances.read(LegacyImportTest.records(LegacyImportTest.OLD_BALANCES), COINS);
        try (Bank bank = bank()) {
            Records records = records(bank);
            assertTrue(bank.importOpeningBalances(old.units(), COINS, "From NeoEssentials 1.0.9"));
            records.importedBalances("store/economy_balances.json", old, COINS);
            records.close();
        }
        try (Stream<Path> reports = Files.list(folder().resolve("imports"))) {
            String report = Files.readString(reports.findFirst().orElseThrow());
            assertTrue(report.contains("Brought over: 3"), report);
            assertTrue(report.contains("66930b52-7e99-350e-a698-19d8238f7911") && report.contains("$5,100.13"), report);
            assertTrue(report.contains("Could not be read, NOT brought over: 2"), report);
            assertTrue(report.contains("not-a-player"), report);
        }
        assertTrue(read("admin/2026-12.log").contains("Import of balances from store/economy_balances.json: 3 brought over, 2 could not be read"));
        String daily = read("transactions/" + DAY + ".log");
        assertTrue(daily.contains("account.import"), daily);
    }

    @Test void brokenRecordsNeverStopAPayment() throws IOException {
        Files.writeString(folder(), "not a folder");
        try (Bank bank = bank()) {
            bank.addListener(new BankListener() {
                @Override public void committed(Transaction transaction) { throw new IllegalStateException("listener bug"); }
            });
            Records records = records(bank);
            BankTest.withAliceAndBob(bank);
            assertTrue(bank.pay(pay(ALICE, BOB, 5)).ok());
            records.close();
            assertEquals(5, BankTest.balance(bank, BOB));
        }
    }
}
