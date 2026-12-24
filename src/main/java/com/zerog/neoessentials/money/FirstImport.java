package com.zerog.neoessentials.money;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.LegacyBalances;
import com.zerog.neoessentials.bank.Records;
import com.zerog.neoessentials.storage.ImportMarkers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Brings the old economy's data into the new one, once per part, with the rules of
 * {@link ImportMarkers}: a part counts as done when its record in {@code bank_imports} exists,
 * written after the part's data is saved. A part that fails, because old data could not be read
 * or new data could not be saved, writes no marker and runs again at the next start. Running
 * again never doubles anything: balances can only be imported into an empty ledger, old history
 * is added to a statement once, and the other parts keep values that already exist.
 *
 * <p>Balances must come over before the first payment, so if they fail the economy stays off.
 * The other parts are only logged as failed, in the server log and the bank's admin records, and
 * the economy starts without them.
 *
 * <p>The old data is only read. Every part writes a report to the bank records, listing what was
 * brought over and every record that could not be read.
 */
final class FirstImport {
    private static final Logger LOGGER = LoggerFactory.getLogger(FirstImport.class);
    static final String MARKERS = "bank_imports";

    private final Saves saves;
    private final Records records;
    private final ImportMarkers markers;
    private final OldData.LegacyFiles legacy;
    private OldData.Found<JsonObject> balances;

    private FirstImport(Saves saves, Records records, OldData.LegacyFiles legacy) {
        this.saves = saves;
        this.records = records;
        this.markers = new ImportMarkers(saves.store(), MARKERS, Clock.systemUTC());
        this.legacy = legacy;
    }

    /**
     * Runs the parts that are not done yet.
     *
     * @return the old history of each player, oldest first, for statements; empty if it could not be read
     * @throws IOException if the balances could not be read or written; the economy must then stay off
     */
    static Map<UUID, List<String>> run(Bank bank, Currency currency, Records records, Saves saves, PayToggles toggles,
                                       Prices prices, Activity activity, OldData.LegacyFiles legacy) throws IOException {
        FirstImport i = new FirstImport(saves, records, legacy);
        OldData.Found<List<String>> history = null;
        try {
            history = OldData.history(saves.store(), legacy);
        } catch (IOException e) {
            i.failed("transaction history", e);
        }
        if (history != null) {
            OldData.Found<List<String>> found = history;
            // First, so it sits above the import transaction in each statement.
            i.optional("transaction_history", "transaction history", () -> i.history(found));
        }
        try {
            i.markers.runOnce("balances", () -> i.balances(bank, currency));
        } catch (IOException e) {
            throw new IOException("the old balances were not imported, because " + midSentence(e.getMessage())
                + ". The economy stays off so nobody pays before they are in; the import runs again at the next start", e);
        }
        i.optional("last_activity", "last activity", () -> i.activity(activity));
        i.optional("pay_toggles", "pay toggles", () -> i.payToggles(toggles));
        i.optional("item_prices", "item prices", () -> i.prices(prices));

        Map<UUID, List<String>> oldHistory = new HashMap<>();
        if (history != null) history.values().forEach((id, lines) -> oldHistory.put(UUID.fromString(id), List.copyOf(lines)));
        return oldHistory;
    }

    /**
     * A message that starts a sentence, made to go on after "because": "The storage collection" becomes
     * "the storage collection", and "A file is missing" becomes "a file is missing". A first word with
     * more capitals, such as "MySQL", stays as it is, and so does "I".
     */
    static String midSentence(String message) {
        if (message == null || message.isEmpty()) return "of an unknown error";
        int space = message.indexOf(' ');
        String firstWord = space < 0 ? message : message.substring(0, space);
        boolean plainWord = Character.isUpperCase(firstWord.charAt(0)) && !firstWord.equals("I")
            && firstWord.substring(1).chars().noneMatch(Character::isUpperCase);
        return plainWord ? Character.toLowerCase(message.charAt(0)) + message.substring(1) : message;
    }

    /** A part the economy can start without: a failure is logged and the part runs again next time. */
    private void optional(String part, String what, ImportMarkers.Step step) {
        try {
            markers.runOnce(part, step);
        } catch (IOException e) {
            failed(what, e);
        }
    }

    private void failed(String what, IOException e) {
        String text = "Economy import of " + what + " FAILED and runs again at the next start: " + e.getMessage();
        LOGGER.error(text, e);
        records.admin(text);
    }

    private OldData.Found<JsonObject> oldBalances() throws IOException {
        if (balances == null) balances = OldData.balances(saves.store(), legacy);
        return balances;
    }

    private int history(OldData.Found<List<String>> history) throws IOException {
        List<String> lines = new ArrayList<>();
        history.values().forEach((id, entries) -> {
            if (entries.isEmpty()) return;
            records.oldHistory(AccountId.player(UUID.fromString(id)), history.source(), entries);
            lines.add(id + "  " + entries.size() + " entries, see accounts/player-" + id + ".log");
        });
        records.importReport("transaction history", history.source(), lines, history.problems());
        if (!records.flush()) throw new IOException("the old history could not be written to the bank records yet");
        LOGGER.info("Economy import: old history of {} players added to their statements, {} records could not be read",
            lines.size(), history.problems().size());
        return history.count();
    }

    private int balances(Bank bank, Currency currency) throws IOException {
        OldData.Found<JsonObject> found = oldBalances();
        LegacyBalances old = LegacyBalances.read(found.values(), currency);
        List<String> problems = new ArrayList<>(found.problems());
        problems.addAll(old.problems());
        BigDecimal oldTotal = BigDecimal.ZERO;
        for (Map.Entry<String, JsonObject> e : found.values().entrySet()) {
            try {
                UUID.fromString(e.getKey());
                oldTotal = oldTotal.add(e.getValue().get("balance").getAsBigDecimal());
            } catch (RuntimeException unreadable) {
                // Already listed as a problem by LegacyBalances.
            }
        }
        long newTotal = old.units().values().stream().mapToLong(Long::longValue).sum();
        boolean imported = bank.importOpeningBalances(old.units(), currency, "Balances from the old economy, " + found.source());
        records.importedBalances(found.source(), new LegacyBalances(imported ? old.units() : Map.of(), problems), currency);
        String totals = "Economy import: the old balances of " + old.units().size() + " players add up to " + oldTotal.toPlainString()
            + "; the bank " + (imported ? "received " + currency.toAmount(newTotal).toPlainString()
            + " (difference " + oldTotal.subtract(currency.toAmount(newTotal)).toPlainString() + " from rounding to "
            + currency.decimals() + " decimals)"
            : old.units().isEmpty() ? "had nothing to import" : "already had transactions, so nothing was imported")
            + ". " + problems.size() + " records could not be read.";
        LOGGER.info(totals);
        records.admin(totals);
        return found.count();
    }

    private int activity(Activity activity) throws IOException {
        OldData.Found<Long> times = OldData.activity(oldBalances());
        Map<UUID, Long> parsed = new LinkedHashMap<>();
        times.values().forEach((id, time) -> parsed.put(UUID.fromString(id), time));
        long importedAt = System.currentTimeMillis();
        int added = activity.importOld(parsed, importedAt);
        List<String> lines = new ArrayList<>();
        parsed.forEach((id, time) -> lines.add(id + "  last active " + Instant.ofEpochMilli(time)
            + (time < importedAt ? ", counted from the import (" + Instant.ofEpochMilli(importedAt) + ") for inactive accounts" : "")));
        saves.sync();
        report("last activity", times, lines, added);
        return added;
    }

    private int payToggles(PayToggles toggles) throws IOException {
        OldData.Found<Boolean> old = OldData.payToggles(saves.store(), legacy);
        Map<UUID, Boolean> parsed = new LinkedHashMap<>();
        old.values().forEach((id, accepts) -> parsed.put(UUID.fromString(id), accepts));
        int added = toggles.importOld(parsed);
        List<String> lines = new ArrayList<>();
        parsed.forEach((id, accepts) -> lines.add(id + "  " + (accepts ? "accepts payments" : "refuses payments")));
        saves.sync();
        report("pay toggles", old, lines, added);
        return added;
    }

    private int prices(Prices prices) throws IOException {
        OldData.Found<BigDecimal> old = OldData.worth(saves.store(), legacy);
        List<String> lines = new ArrayList<>();
        List<String> problems = new ArrayList<>(old.problems());
        Map<String, BigDecimal> usable = new LinkedHashMap<>();
        old.values().forEach((id, price) -> {
            if (price.signum() > 0) {
                usable.put(id, price);
                lines.add(Prices.normalize(id) + "  " + price.toPlainString());
            } else {
                problems.add(id + ": price " + price.toPlainString() + " is not above zero");
            }
        });
        int added = prices.importOld(usable);
        saves.sync();
        report("item prices", new OldData.Found<>(old.source(), old.values(), problems), lines, added);
        return added;
    }

    private void report(String what, OldData.Found<?> found, List<String> lines, int added) {
        records.importReport(what, found.source(), lines, found.problems());
        LOGGER.info("Economy import of {} from {}: {} read, {} new, {} could not be read",
            what, found.source(), found.count(), added, found.problems().size());
    }
}
