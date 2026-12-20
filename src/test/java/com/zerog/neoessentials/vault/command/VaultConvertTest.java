package com.zerog.neoessentials.vault.command;

import com.zerog.neoessentials.vault.api.VaultEconomy;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** {@code /vault convert}: a balance is never lost without a trace. */
class VaultConvertTest {
    static final UUID STEVE = new UUID(0, 7);

    /** An economy in memory that can be told to refuse deposits. */
    static final class Fake extends VaultEconomy {
        final String name;
        final Map<UUID, Double> balances = new HashMap<>();
        boolean refuseDeposits;

        Fake(String name) { this.name = name; }

        @Override public String getName() { return name; }
        @Override public boolean isEnabled() { return true; }
        @Override public String format(double amount) { return "$" + amount; }
        @Override public String currencyNameSingular() { return "Dollar"; }
        @Override public String currencyNamePlural() { return "Dollars"; }
        @Override public boolean hasAccount(UUID id) { return balances.containsKey(id); }
        @Override public boolean createPlayerAccount(UUID id) { balances.putIfAbsent(id, 0d); return true; }
        @Override public double getBalance(UUID id) { return balances.getOrDefault(id, 0d); }
        @Override public EconomyResponse withdrawPlayer(UUID id, double amount) {
            balances.merge(id, -amount, Double::sum);
            return new EconomyResponse(amount, getBalance(id), EconomyResponse.ResponseType.SUCCESS, "");
        }
        @Override public EconomyResponse depositPlayer(UUID id, double amount) {
            if (refuseDeposits) return new EconomyResponse(amount, getBalance(id), EconomyResponse.ResponseType.FAILURE, name + " is read only");
            balances.merge(id, amount, Double::sum);
            return new EconomyResponse(amount, getBalance(id), EconomyResponse.ResponseType.SUCCESS, "");
        }
    }

    @Test void aBalanceMovesAcross() {
        Fake from = new Fake("Old"), to = new Fake("New");
        from.balances.put(STEVE, 120.5);
        List<String> notices = new ArrayList<>();
        assertEquals(VaultCommand.Moved.MOVED, VaultCommand.move(from, to, STEVE, notices::add));
        assertEquals(0, from.getBalance(STEVE));
        assertEquals(120.5, to.getBalance(STEVE));
        assertTrue(notices.isEmpty());
    }

    @Test void aRefusedDepositIsPutBack() {
        Fake from = new Fake("Old"), to = new Fake("New");
        from.balances.put(STEVE, 120.5);
        to.refuseDeposits = true;
        List<String> notices = new ArrayList<>();
        assertEquals(VaultCommand.Moved.PUT_BACK, VaultCommand.move(from, to, STEVE, notices::add));
        assertEquals(120.5, from.getBalance(STEVE));
        assertTrue(notices.isEmpty());
    }

    @Test void aFailedPutBackIsWrittenDownForTheAdmins() {
        Fake from = new Fake("Old"), to = new Fake("New");
        from.balances.put(STEVE, 120.5);
        to.refuseDeposits = true;
        from.refuseDeposits = true;
        List<String> notices = new ArrayList<>();
        assertEquals(VaultCommand.Moved.LOST, VaultCommand.move(from, to, STEVE, notices::add));
        assertEquals(1, notices.size());
        String notice = notices.get(0);
        assertTrue(notice.contains("120.5") && notice.contains(STEVE.toString()), notice);
        assertTrue(notice.contains("New is read only") && notice.contains("Old is read only"), notice);
    }

    @Test void nothingToMoveChangesNothing() {
        Fake from = new Fake("Old"), to = new Fake("New");
        from.balances.put(STEVE, 0d);
        assertEquals(VaultCommand.Moved.SKIPPED, VaultCommand.move(from, to, STEVE, n -> fail(n)));
        assertFalse(to.hasAccount(STEVE));
    }
}
