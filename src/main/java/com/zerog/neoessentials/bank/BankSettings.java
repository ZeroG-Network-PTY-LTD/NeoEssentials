package com.zerog.neoessentials.bank;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * The settings in {@code bank.json}.
 *
 * @param mainCurrency the id of the currency used by commands, shops and Vault
 */
public record BankSettings(int version, String mainCurrency, List<CurrencySettings> currencies,
                           PaySettings pay, InactiveAccounts inactiveAccounts, Notices notices) {
    private static final int VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** Amounts are whole or decimal numbers of the currency, not units. */
    public record CurrencySettings(String id, String symbol, String name, String namePlural, int decimals,
                                   BigDecimal startingBalance, BigDecimal maximumBalance, boolean allowNegative) {
        public Currency toCurrency() { return new Currency(id, symbol, decimals); }
    }
    /**
     * {@code /pay}'s settings. {@code confirm}: whether {@code /pay} asks before it pays (see
     * {@link PayConfirm}). Missing in files from before it existed, which means off.
     */
    public record PaySettings(double taxPercent, BigDecimal maximumAmount, boolean acceptByDefault, PayConfirm confirm) {
        public PaySettings(double taxPercent, BigDecimal maximumAmount, boolean acceptByDefault) {
            this(taxPercent, maximumAmount, acceptByDefault, PayConfirm.OFF);
        }

        /** The same settings with any missing {@code confirm} values filled in. */
        PaySettings completed() {
            return new PaySettings(taxPercent, maximumAmount, acceptByDefault, confirm == null ? PayConfirm.OFF : confirm.completed());
        }
    }
    /**
     * Whether {@code /pay} asks before it pays, with Confirm and Cancel buttons in chat.
     *
     * @param byDefault  on for players who never used {@code /payconfirmtoggle}; a player's own
     *                   choice always wins
     * @param fromAmount only payments of at least this much ask; 0 means every payment
     * @param seconds    how long the question stays open
     */
    public record PayConfirm(boolean byDefault, BigDecimal fromAmount, int seconds) {
        public static final int DEFAULT_SECONDS = 30;
        public static final PayConfirm OFF = new PayConfirm(false, BigDecimal.ZERO, DEFAULT_SECONDS);

        PayConfirm completed() {
            BigDecimal from = fromAmount == null || fromAmount.signum() < 0 ? BigDecimal.ZERO : fromAmount;
            return new PayConfirm(byDefault, from, seconds > 0 ? seconds : DEFAULT_SECONDS);
        }
    }
    public record InactiveAccounts(boolean remove, int afterDays) {}
    /**
     * What players are shown. {@code balanceChanges}: a line above the hotbar whenever their
     * balance changes, such as {@code +$10.00 shop sale · Balance $110.00}.
     */
    public record Notices(boolean balanceChanges) {}

    /** Whether players see their balance changes. On when bank.json has no {@code notices} section (older files). */
    public boolean showBalanceChanges() { return notices == null || notices.balanceChanges(); }

    public static BankSettings defaults() { return fromLegacy(new JsonObject()); }

    /** Takes over the values of the old {@code economy.json}. Missing or unusable ones get the old default. */
    static BankSettings fromLegacy(JsonObject old) {
        CurrencySettings coins = new CurrencySettings("coins", text(old, "currencySymbol", "$"),
            text(old, "currencyName", "coins"), text(old, "currencyNamePlural", "coins"), 2,
            amount(old, "startingBalance", "100"), amount(old, "maxBalance", "999999999.99"),
            flag(old, "allowNegativeBalances", false));
        return new BankSettings(VERSION, coins.id(), List.of(coins),
            new PaySettings(amount(old, "taxPercentage", "0").doubleValue(), amount(old, "maxTransferAmount", "10000"),
                flag(old, "paytoggleDefault", true)),
            new InactiveAccounts(flag(old, "cleanupInactiveAccounts", true),
                amount(old, "inactiveAccountCleanupDays", "30").intValue()),
            new Notices(true));
    }

    /**
     * Reads {@code bank.json}. The first time, when it doesn't exist yet, it is created from the old
     * {@code economy.json}, which itself is left alone. A file from an older version gets the
     * settings it lacks written in, with the values already in use ({@link SettingsFile}); a file
     * that can't be used is never written.
     */
    public static BankSettings loadOrCreate(Path file, Path legacyFile) throws IOException {
        if (Files.exists(file)) {
            String text = Files.readString(file);
            BankSettings settings = read(file, text);
            SettingsFile.complete(file, text, GSON.toJsonTree(settings).getAsJsonObject(), GSON);
            return settings;
        }
        BankSettings settings = Files.exists(legacyFile) ? fromLegacy(object(legacyFile)) : defaults();
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, GSON.toJson(settings));
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        return settings;
    }

    /**
     * The sections {@code currencies}, {@code pay} and {@code inactiveAccounts} must be there;
     * without them the file can't be used. A missing {@code notices} section or {@code pay.confirm}
     * values mean the default, and the settings returned say so, so they are written into the file.
     */
    private static BankSettings read(Path file, String text) throws IOException {
        try {
            BankSettings s = GSON.fromJson(object(file, text), BankSettings.class);
            if (s.currencies == null || s.pay == null || s.inactiveAccounts == null) throw new JsonParseException("a section is missing");
            s.main();
            return new BankSettings(s.version, s.mainCurrency, s.currencies, s.pay.completed(), s.inactiveAccounts,
                s.notices == null ? new Notices(true) : s.notices);
        } catch (RuntimeException e) {
            throw new IOException(file.getFileName() + " can't be used: " + e.getMessage(), e);
        }
    }

    /** Accepts {@code //} comments, like the other config files. */
    private static JsonObject object(Path file) throws IOException {
        return object(file, Files.readString(file));
    }

    private static JsonObject object(Path file, String text) throws IOException {
        try {
            return JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException(file.getFileName() + " is not valid JSON: " + e.getMessage(), e);
        }
    }

    public CurrencySettings main() {
        return currencies.stream().filter(c -> c.id().equals(mainCurrency)).findFirst()
            .orElseThrow(() -> new IllegalStateException("mainCurrency '" + mainCurrency + "' is not in the currencies list"));
    }

    private static String text(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    private static boolean flag(JsonObject o, String key, boolean fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsBoolean() : fallback;
    }

    private static BigDecimal amount(JsonObject o, String key, String fallback) {
        try {
            if (o.has(key)) return o.get(key).getAsBigDecimal();
        } catch (RuntimeException unusable) {
            // The old code fell back to the default here as well.
        }
        return new BigDecimal(fallback);
    }
}
