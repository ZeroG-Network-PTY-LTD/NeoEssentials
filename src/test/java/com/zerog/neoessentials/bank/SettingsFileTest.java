package com.zerog.neoessentials.bank;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zerog.neoessentials.auctionhouse.AuctionSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** bank.json and auction.json from an older version get the settings they lack, and nothing else changes. */
class SettingsFileTest {
    @TempDir Path dir;

    /** A bank.json as it was written before the {@code notices} section existed, with an owner's own values and an unknown key. */
    static final String OLD_BANK_JSON = """
        {
          "version": 1,
          "mainCurrency": "euro",
          "currencies": [
            {
              "id": "euro",
              "symbol": "€",
              "name": "euro",
              "namePlural": "euros",
              "decimals": 2,
              "startingBalance": 250.50,
              "maximumBalance": 5000000,
              "allowNegative": false
            }
          ],
          "pay": {
            "taxPercent": 2.5,
            "maximumAmount": 750,
            "acceptByDefault": false
          },
          "inactiveAccounts": {
            "remove": false,
            "afterDays": 90
          },
          "ownerNote": "kept as it is"
        }
        """;

    Path write(String name, String text) throws IOException {
        Path file = dir.resolve(name);
        Files.writeString(file, text);
        return file;
    }

    static JsonObject json(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    @Test void anOldBankJsonGainsTheMissingSettingsWithTheirDefaults() throws IOException {
        Path file = write("bank.json", OLD_BANK_JSON);
        BankSettings settings = BankSettings.loadOrCreate(file, dir.resolve("economy.json"));
        assertTrue(settings.showBalanceChanges());
        JsonObject after = json(file);
        assertTrue(after.getAsJsonObject("notices").get("balanceChanges").getAsBoolean());
        assertEquals(BankSettings.PayConfirm.OFF, settings.pay().confirm(), "/pay keeps paying at once");
        JsonObject confirm = after.getAsJsonObject("pay").getAsJsonObject("confirm");
        assertFalse(confirm.get("byDefault").getAsBoolean());
        assertEquals(0, confirm.get("fromAmount").getAsBigDecimal().signum());
        assertEquals(30, confirm.get("seconds").getAsInt());
    }

    @Test void aHalfFilledConfirmSectionGetsTheRestFilledIn() throws IOException {
        Path file = write("bank.json", OLD_BANK_JSON.replace("\"acceptByDefault\": false",
            "\"acceptByDefault\": false, \"confirm\": { \"byDefault\": true, \"fromAmount\": 100 }"));
        BankSettings settings = BankSettings.loadOrCreate(file, dir.resolve("economy.json"));
        assertEquals(new BankSettings.PayConfirm(true, new BigDecimal("100"), 30), settings.pay().confirm());
        assertEquals(30, json(file).getAsJsonObject("pay").getAsJsonObject("confirm").get("seconds").getAsInt());
    }

    @Test void everyValueTheOwnerSetAndUnknownKeysStay() throws IOException {
        Path file = write("bank.json", OLD_BANK_JSON);
        JsonObject before = json(file);
        BankSettings.loadOrCreate(file, dir.resolve("economy.json"));
        JsonObject after = json(file);
        after.remove("notices");
        after.getAsJsonObject("pay").remove("confirm");
        assertEquals(before, after, "only the missing settings were added");
        assertEquals("kept as it is", after.get("ownerNote").getAsString());
        assertEquals(new BigDecimal("250.50"), after.getAsJsonArray("currencies").get(0).getAsJsonObject().get("startingBalance").getAsBigDecimal());
        assertFalse(after.getAsJsonObject("pay").get("acceptByDefault").getAsBoolean());
        assertTrue(Files.readString(file).contains("€"), "not escaped");
    }

    @Test void aMissingKeyInsideASectionGetsTheValueInUseNow() throws IOException {
        // Without acceptByDefault the old code read false, so false is what gets written.
        Path file = write("bank.json", OLD_BANK_JSON.replace(",\n    \"acceptByDefault\": false", ""));
        assertFalse(json(file).getAsJsonObject("pay").has("acceptByDefault"));
        BankSettings settings = BankSettings.loadOrCreate(file, dir.resolve("economy.json"));
        assertFalse(settings.pay().acceptByDefault());
        assertFalse(json(file).getAsJsonObject("pay").get("acceptByDefault").getAsBoolean());
    }

    @Test void aCompleteFileIsNotWritten() throws IOException {
        Path file = write("bank.json", OLD_BANK_JSON);
        BankSettings.loadOrCreate(file, dir.resolve("economy.json"));
        String once = Files.readString(file);
        Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(1_000_000));
        BankSettings.loadOrCreate(file, dir.resolve("economy.json"));
        assertEquals(once, Files.readString(file));
        assertEquals(1_000_000, Files.getLastModifiedTime(file).toMillis(), "nothing to add, so not written again");
    }

    @Test void aBrokenFileIsLeftUntouched() throws IOException {
        String broken = OLD_BANK_JSON.replace("\"pay\": {", "\"pay\": {{");
        Path file = write("bank.json", broken);
        assertThrows(IOException.class, () -> BankSettings.loadOrCreate(file, dir.resolve("economy.json")));
        assertEquals(broken, Files.readString(file));
    }

    @Test void aFileMissingARequiredSectionIsLeftUntouchedAndRefused() throws IOException {
        String noPay = OLD_BANK_JSON.replaceAll("(?s)\"pay\": \\{.*?\\},", "");
        Path file = write("bank.json", noPay);
        assertThrows(IOException.class, () -> BankSettings.loadOrCreate(file, dir.resolve("economy.json")));
        assertEquals(noPay, Files.readString(file));
    }

    @Test void aFileWithCommentsIsReadButNotRewritten() throws IOException {
        String commented = OLD_BANK_JSON.replace("\"version\": 1,", "// my settings\n  \"version\": 1,");
        Path file = write("bank.json", commented);
        BankSettings settings = BankSettings.loadOrCreate(file, dir.resolve("economy.json"));
        assertTrue(settings.showBalanceChanges());
        assertEquals(commented, Files.readString(file), "rewriting would lose the comment");
    }

    @Test void anOldAuctionJsonGainsTheMissingSettings() throws IOException {
        Path file = write("auction.json", """
            {
              "version": 1,
              "maxItemsPerPlayer": 4,
              "auctionSecondsDuration": 3600,
              "maxPages": 9,
              "minimumPrice": 1,
              "maximumPrice": 500,
              "listingFee": 0.25
            }
            """);
        AuctionSettings settings = AuctionSettings.loadOrCreate(file, dir.resolve("auctionhouse.json"));
        assertEquals(4, settings.maxItemsPerPlayer());
        JsonObject after = json(file);
        assertEquals(0, after.get("listingFeePercent").getAsDouble());
        assertEquals(0, after.get("salesTaxPercent").getAsDouble());
        assertEquals(4, after.get("maxItemsPerPlayer").getAsInt());
        assertEquals(new BigDecimal("0.25"), after.get("listingFee").getAsBigDecimal());
    }

    @Test void addMissingGoesIntoSectionsAndLeavesListsAlone() {
        JsonObject target = JsonParser.parseString("{\"a\": {\"x\": 1}, \"list\": [{\"k\": 1}]}").getAsJsonObject();
        JsonObject defaults = JsonParser.parseString("{\"a\": {\"x\": 2, \"y\": 3}, \"list\": [{\"k\": 9, \"j\": 1}], \"b\": true}").getAsJsonObject();
        assertEquals(List.of("a.y", "b"), SettingsFile.addMissing(target, defaults, ""));
        assertEquals(1, target.getAsJsonObject("a").get("x").getAsInt());
        assertEquals(3, target.getAsJsonObject("a").get("y").getAsInt());
        assertFalse(target.getAsJsonArray("list").get(0).getAsJsonObject().has("j"));
    }
}
