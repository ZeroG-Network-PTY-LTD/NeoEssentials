package com.zerog.neoessentials.auctionhouse;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.SettingsFile;
import com.zerog.neoessentials.money.Amounts;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The settings in {@code config/neoessentials/auction.json}. The first three keep the names they
 * had in the old {@code config/auctionhouse.json}, which is read once to make this file and left alone.
 *
 * @param maxItemsPerPlayer      how many lots a player may have for sale at once
 * @param auctionSecondsDuration how long a listing stays for sale, in real seconds, also while the server is off
 * @param maxPages               how many pages of listings the menus show
 * @param minimumPrice           the lowest price a listing may ask
 * @param maximumPrice           the highest price a listing may ask
 * @param listingFee             a fixed amount the seller pays to list, not paid back
 * @param listingFeePercent      a part of the asking price the seller pays to list, not paid back
 * @param salesTaxPercent        a part of the price that goes to the tax account instead of the seller
 */
public record AuctionSettings(int version, int maxItemsPerPlayer, long auctionSecondsDuration, int maxPages,
                              BigDecimal minimumPrice, BigDecimal maximumPrice,
                              BigDecimal listingFee, double listingFeePercent, double salesTaxPercent) {
    private static final int VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static AuctionSettings defaults() { return fromLegacy(new JsonObject()); }

    /** Takes over the old values. Missing or unusable ones get the old default. */
    static AuctionSettings fromLegacy(JsonObject old) {
        return new AuctionSettings(VERSION, (int) number(old, "maxItemsPerPlayer", 10), number(old, "auctionSecondsDuration", 604_800),
            (int) number(old, "maxPages", 50), new BigDecimal("0.01"), new BigDecimal("1000000000"), BigDecimal.ZERO, 0, 0);
    }

    /**
     * Reads auction.json. The first time it is made from the old file, which itself is left alone.
     * A file from an older version gets the settings it lacks written in, with the values already
     * in use ({@link SettingsFile}); a file that can't be used is never written.
     */
    public static AuctionSettings loadOrCreate(Path file, Path legacyFile) throws IOException {
        if (Files.exists(file)) {
            String text = Files.readString(file);
            AuctionSettings settings = read(file, text);
            SettingsFile.complete(file, text, GSON.toJsonTree(settings).getAsJsonObject(), GSON);
            return settings;
        }
        AuctionSettings settings = Files.exists(legacyFile) ? fromLegacyFile(legacyFile) : defaults();
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, GSON.toJson(settings));
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        return settings;
    }

    /** The old file was written by Gson; if it can't be read the old code used the defaults too. */
    private static AuctionSettings fromLegacyFile(Path legacyFile) {
        try {
            return fromLegacy(JsonParser.parseString(Files.readString(legacyFile)).getAsJsonObject());
        } catch (IOException | RuntimeException e) {
            return defaults();
        }
    }

    private static AuctionSettings read(Path file, String text) throws IOException {
        try {
            AuctionSettings s = GSON.fromJson(JsonParser.parseString(text), AuctionSettings.class);
            s.check();
            return s;
        } catch (RuntimeException e) {
            throw new IOException(file.getFileName() + " can't be used: " + e.getMessage(), e);
        }
    }

    private void check() {
        if (maxItemsPerPlayer < 0 || auctionSecondsDuration < 1 || maxPages < 1) {
            throw new IllegalArgumentException("maxItemsPerPlayer must be 0 or more, auctionSecondsDuration and maxPages 1 or more");
        }
        if (minimumPrice == null || maximumPrice == null || listingFee == null) throw new IllegalArgumentException("a price setting is missing");
        if (minimumPrice.signum() <= 0 || maximumPrice.compareTo(minimumPrice) < 0 || listingFee.signum() < 0) {
            throw new IllegalArgumentException("minimumPrice must be above 0 and at most maximumPrice, listingFee 0 or more");
        }
        if (listingFeePercent < 0 || listingFeePercent > 100 || salesTaxPercent < 0 || salesTaxPercent > 100) {
            throw new IllegalArgumentException("listingFeePercent and salesTaxPercent must be between 0 and 100");
        }
    }

    /** What listing at this price costs the seller, in units. */
    public long listingFee(long price, Currency currency) {
        return Math.addExact(currency.toUnitsRounded(listingFee), Amounts.percent(price, listingFeePercent));
    }

    /** The part of the price that goes to the tax account, in units. Never more than the price. */
    public long salesTax(long price) {
        return Math.min(price, Amounts.percent(price, salesTaxPercent));
    }

    public long minimumPrice(Currency currency) { return Math.max(1, currency.toUnitsRounded(minimumPrice)); }
    public long maximumPrice(Currency currency) { return currency.toUnitsRounded(maximumPrice); }

    private static long number(JsonObject o, String key, long fallback) {
        try {
            if (o.has(key)) return o.get(key).getAsLong();
        } catch (RuntimeException unusable) {
            // Fall back like Gson did for the old file.
        }
        return fallback;
    }
}
