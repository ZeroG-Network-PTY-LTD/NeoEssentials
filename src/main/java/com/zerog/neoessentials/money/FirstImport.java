package com.zerog.neoessentials.money;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.LegacyBalances;
import com.zerog.neoessentials.bank.Records;
import com.zerog.neoessentials.storage.DataStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Brings the old economy's data into the new one, once per part. A part counts as done when its
 * record in {@code bank_imports} exists, written after the part itself, so a crash in the middle
 * only means the part runs again. Running again never doubles anything: balances can only be
 * imported into an empty ledger, and the other parts keep values that already exist.
 *
 * <p>The old data is only read. Every part writes a report to the bank records, listing what was
 * brought over and every record that could not be read.
 */
final class FirstImport {
    private static final Logger LOGGER = LoggerFactory.getLogger(FirstImport.class);
    static final String MARKERS = "bank_imports";

    private final DataStore store;
    private final Records records;

    private FirstImport(DataStore store, Records records) {
        this.store = store;
        this.records = records;
    }

    /** @throws IOException if the balances could not be written to the ledger; the economy must then stay off */
    static void run(Bank bank, Currency currency, Records records, Saves saves, PayToggles toggles, Prices prices,
                    Activity activity, OldData.LegacyFiles legacy, OldData.Found<List<String>> history) throws IOException {
        FirstImport i = new FirstImport(saves.store(), records);
        // History first, so it sits above the import transaction in each statement.
        if (i.due("transaction_history")) {
            i.history(history);
            records.flush();
            i.done("transaction_history", history.count());
        }
        OldData.Found<JsonObject> balances = OldData.balances(saves.store(), legacy);
        if (i.due("balances")) {
            i.balances(bank, currency, balances);
            i.done("balances", balances.count());
        }
        if (i.due("last_activity")) {
            OldData.Found<Long> times = OldData.activity(balances);
            Map<UUID, Long> parsed = new LinkedHashMap<>();
            times.values().forEach((id, time) -> parsed.put(UUID.fromString(id), time));
            int added = activity.importOld(parsed);
            List<String> lines = new ArrayList<>();
            parsed.forEach((id, time) -> lines.add(id + "  last active " + Instant.ofEpochMilli(time)));
            i.report("last activity", times, lines, added);
            saves.flush();
            i.done("last_activity", added);
        }
        if (i.due("pay_toggles")) {
            OldData.Found<Boolean> old = OldData.payToggles(saves.store(), legacy);
            Map<UUID, Boolean> parsed = new LinkedHashMap<>();
            old.values().forEach((id, accepts) -> parsed.put(UUID.fromString(id), accepts));
            int added = toggles.importOld(parsed);
            List<String> lines = new ArrayList<>();
            parsed.forEach((id, accepts) -> lines.add(id + "  " + (accepts ? "accepts payments" : "refuses payments")));
            i.report("pay toggles", old, lines, added);
            saves.flush();
            i.done("pay_toggles", added);
        }
        if (i.due("item_prices")) {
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
            i.report("item prices", new OldData.Found<>(old.source(), old.values(), problems), lines, added);
            saves.flush();
            i.done("item_prices", added);
        }
    }

    private void history(OldData.Found<List<String>> history) {
        List<String> lines = new ArrayList<>();
        history.values().forEach((id, entries) -> {
            if (entries.isEmpty()) return;
            records.oldHistory(AccountId.player(UUID.fromString(id)), history.source(), entries);
            lines.add(id + "  " + entries.size() + " entries, see accounts/player-" + id + ".log");
        });
        records.importReport("transaction history", history.source(), lines, history.problems());
        LOGGER.info("Economy import: old history of {} players added to their statements, {} records could not be read",
            lines.size(), history.problems().size());
    }

    private void balances(Bank bank, Currency currency, OldData.Found<JsonObject> found) throws IOException {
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
    }

    private void report(String what, OldData.Found<?> found, List<String> lines, int added) {
        records.importReport(what, found.source(), lines, found.problems());
        LOGGER.info("Economy import of {} from {}: {} read, {} new, {} could not be read",
            what, found.source(), found.count(), added, found.problems().size());
    }

    private boolean due(String part) { return store.get(MARKERS, part) == null; }

    private void done(String part, int count) {
        JsonObject marker = new JsonObject();
        marker.addProperty("time", Instant.now().toString());
        marker.addProperty("records", count);
        if (!store.put(MARKERS, part, marker)) LOGGER.error("Could not note that the {} import is done; it will run again at the next start", part);
    }
}
