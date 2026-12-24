package com.zerog.neoessentials.bank;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LegacyImportTest {
    /** The layout of a real economy.json from 1.0.9, comments included, with changed values. */
    static final String OLD_CONFIG = """
        {
          // DO NOT MODIFY: Used by NeoEssentials for automatic config updates.
          "_configVersion": 3,

          /* ================================================================
             NeoEssentials Economy Database  (economy.json)
          ================================================================ */

          "currencySymbol": "€",
          "currencyName": "euro",
          "currencyNamePlural": "euros",
          "startingBalance": 250.5,
          "maxBalance": 5000000.0,
          "taxPercentage": 2.5,
          "allowNegativeBalances": true,
          "logTransactions": true,
          "transactionHistoryLimit": 50,
          "maxTransferAmount": 750.0,
          "paytoggleDefault": false,
          "cleanupInactiveAccounts": false,
          "inactiveAccountCleanupDays": 90
        }""";
    /** The layout of a real store/economy_balances.json from 1.0.9. */
    static final String OLD_BALANCES = """
        {
          "66930b52-7e99-350e-a698-19d8238f7911": { "balance": "600.0", "lastActivity": 1765900000000 },
          "ec9241e2-5d64-3e78-a7a8-7cf43ac66ce9": { "balance": "5100.129999", "lastActivity": 1765900000000 },
          "38b25f0f-91f3-3ec0-8441-917e7fdc2191": { "balance": "-20", "lastActivity": 1765900000000 },
          "not-a-player": { "balance": "5" },
          "9c4a1e30-2d46-3cfa-a56b-8978f297d3c2": { "lastActivity": 1765900000000 }
        }""";

    @TempDir Path dir;

    static Map<String, JsonObject> records(String json) {
        Map<String, JsonObject> result = new LinkedHashMap<>();
        JsonParser.parseString(json).getAsJsonObject().entrySet().forEach(e -> result.put(e.getKey(), e.getValue().getAsJsonObject()));
        return result;
    }
    static AccountId player(String uuid) { return AccountId.parse("player:" + uuid); }

    @Test void oldSettingsAreCarriedOverAndTheOldFileIsLeftAlone() throws IOException {
        Path old = Files.writeString(dir.resolve("economy.json"), OLD_CONFIG);
        Path file = dir.resolve("bank.json");
        BankSettings s = BankSettings.loadOrCreate(file, old);
        assertEquals(new BankSettings.CurrencySettings("coins", "€", "euro", "euros", 2, new BigDecimal("250.5"),
            new BigDecimal("5000000.0"), true), s.main());
        assertEquals(new BankSettings.PaySettings(2.5, new BigDecimal("750.0"), false), s.pay());
        assertEquals(new BankSettings.InactiveAccounts(false, 90), s.inactiveAccounts());
        assertEquals(OLD_CONFIG, Files.readString(old));
        assertEquals(s, BankSettings.loadOrCreate(file, old));
    }

    @Test void afterTheFirstTimeOnlyTheNewFileCounts() throws IOException {
        Path old = Files.writeString(dir.resolve("economy.json"), OLD_CONFIG);
        Path file = dir.resolve("bank.json");
        BankSettings.loadOrCreate(file, old);
        Files.writeString(file, Files.readString(file).replace("€", "£"));
        assertEquals("£", BankSettings.loadOrCreate(file, old).main().symbol());
    }

    @Test void missingOrUnusableOldValuesGetTheOldDefaults() throws IOException {
        assertEquals(BankSettings.defaults(), BankSettings.loadOrCreate(dir.resolve("a.json"), dir.resolve("missing.json")));
        Path old = Files.writeString(dir.resolve("economy.json"), "{\"startingBalance\": \"lots\"}");
        assertEquals(BankSettings.defaults(), BankSettings.loadOrCreate(dir.resolve("b.json"), old));
        assertEquals(new BigDecimal("100"), BankSettings.defaults().main().startingBalance());
    }

    @Test void aBrokenFileIsReportedAndNotReplaced() throws IOException {
        Path file = Files.writeString(dir.resolve("bank.json"), "{ \"mainCurrency\": ");
        assertThrows(IOException.class, () -> BankSettings.loadOrCreate(file, dir.resolve("economy.json")));
        assertEquals("{ \"mainCurrency\": ", Files.readString(file));
        Files.writeString(file, "{}");
        assertThrows(IOException.class, () -> BankSettings.loadOrCreate(file, dir.resolve("economy.json")));
    }

    @Test void oldBalancesArriveInTheBank() throws IOException {
        BankSettings settings = BankSettings.defaults();
        Currency coins = settings.main().toCurrency();
        LegacyBalances old = LegacyBalances.read(records(OLD_BALANCES), coins);
        assertEquals(2, old.problems().size());
        assertTrue(old.problems().get(0).startsWith("not-a-player"));

        Path folder = dir.resolve("bank");
        try (Bank bank = new Bank(new FileLedger(folder), AccountRules.between(0, 1_000), List.of(coins), Clock.systemUTC())) {
            assertTrue(bank.importOpeningBalances(old.units(), coins, "From NeoEssentials 1.0.9"));
        }
        try (Bank bank = new Bank(new FileLedger(folder), AccountRules.between(0, 1_000), List.of(coins), Clock.systemUTC())) {
            assertFalse(bank.importOpeningBalances(old.units(), coins, "again"));
            assertEquals(60_000, bank.balance(player("66930b52-7e99-350e-a698-19d8238f7911"), coins).orElseThrow());
            assertEquals(510_013, bank.balance(player("ec9241e2-5d64-3e78-a7a8-7cf43ac66ce9"), coins).orElseThrow());
            assertEquals(-2_000, bank.balance(player("38b25f0f-91f3-3ec0-8441-917e7fdc2191"), coins).orElseThrow());
            assertTrue(bank.balance(player("9c4a1e30-2d46-3cfa-a56b-8978f297d3c2"), coins).isEmpty());
        }
    }
}
