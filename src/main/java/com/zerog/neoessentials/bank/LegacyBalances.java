package com.zerog.neoessentials.bank;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Balances read from the old economy's {@code economy_balances} records, ready for
 * {@link Bank#importOpeningBalances}. Only reads: the old data stays where it is, as a backup.
 *
 * @param units    each player's balance
 * @param problems records that couldn't be understood, to be reported rather than silently lost
 */
public record LegacyBalances(Map<AccountId, Long> units, List<String> problems) {

    public static LegacyBalances read(Map<String, JsonObject> records, Currency currency) {
        Map<AccountId, Long> units = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        records.forEach((player, record) -> {
            try {
                units.put(AccountId.player(UUID.fromString(player)), currency.toUnitsRounded(record.get("balance").getAsBigDecimal()));
            } catch (RuntimeException e) {
                problems.add(player + ": " + record);
            }
        });
        return new LegacyBalances(units, problems);
    }
}
