package com.zerog.neoessentials.money;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Starting on an empty MySQL bank while the file ledger holds money is refused. */
class StorageSwitchGuardTest {
    @TempDir Path dir;

    @Test void onlyAWrittenLedgerFileCounts() throws IOException {
        Path ledger = dir.resolve("ledger");
        assertFalse(EconomyLifecycle.fileLedgerHasTransactions(ledger), "no folder");
        Files.createDirectories(ledger);
        assertFalse(EconomyLifecycle.fileLedgerHasTransactions(ledger), "empty folder");
        Files.writeString(ledger.resolve("ledger-000000000001.jsonl"), "");
        Files.writeString(ledger.resolve("notes.txt"), "something");
        assertFalse(EconomyLifecycle.fileLedgerHasTransactions(ledger), "an empty ledger file and other files");
        Files.writeString(ledger.resolve("ledger-000000000001.jsonl"), "abc {\"seq\":1}\n");
        assertTrue(EconomyLifecycle.fileLedgerHasTransactions(ledger));
    }
}
