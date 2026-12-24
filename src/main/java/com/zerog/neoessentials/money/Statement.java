package com.zerog.neoessentials.money;

import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Transaction;
import com.zerog.neoessentials.bank.Transaction.Posting;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Short text lines about transactions, for chat. The full detail is in the bank's text records. */
final class Statement {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);

    private Statement() {}

    /** One transaction as one account sees it: time, number, reason, its change, the other side, the note. */
    static String line(Transaction tx, AccountId viewer, Function<AccountId, String> names, Map<String, Currency> currencies, ZoneId zone) {
        List<String> changes = new ArrayList<>();
        long net = 0;
        for (Posting p : tx.postings()) {
            if (!p.holding().account().equals(viewer)) continue;
            net += p.change();
            changes.add((p.change() > 0 ? "+" : "") + money(p.change(), p.holding().currency(), currencies));
        }
        Set<String> others = new LinkedHashSet<>();
        for (Posting p : tx.postings()) {
            AccountId other = p.holding().account();
            if (!other.equals(viewer) && p.change() != 0 && (p.change() > 0) == (net < 0)) others.add(names.apply(other));
        }
        String side = others.isEmpty() ? "" : (net < 0 ? " to " : " from ") + String.join(", ", others);
        return TIME.format(tx.time().atZone(zone)) + "  #" + tx.seq() + "  " + tx.reason() + "  "
            + String.join(", ", changes) + side + note(tx);
    }

    /** Every detail of a transaction, for operators. */
    static List<String> details(Transaction tx, Function<AccountId, String> names, Map<String, Currency> currencies, ZoneId zone) {
        List<String> lines = new ArrayList<>();
        lines.add("#" + tx.seq() + "  " + DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xxx", Locale.ROOT).format(tx.time().atZone(zone))
            + "  " + tx.reason() + "  by " + names.apply(byAccount(tx.by())) + note(tx));
        if (tx.reverses() != 0) lines.add("  undoes #" + tx.reverses());
        for (Posting p : tx.postings()) {
            lines.add("  " + names.apply(p.holding().account()) + " (" + p.holding().account() + ")  "
                + (p.change() > 0 ? "+" : "") + money(p.change(), p.holding().currency(), currencies));
        }
        return lines;
    }

    /** {@code by} is a player UUID, an account, or plain text such as {@code console}. */
    static AccountId byAccount(String by) {
        try {
            return by.contains(":") ? AccountId.parse(by) : AccountId.player(java.util.UUID.fromString(by));
        } catch (RuntimeException plainText) {
            return AccountId.system(by.isEmpty() ? "unknown" : by);
        }
    }

    private static String money(long units, String currency, Map<String, Currency> currencies) {
        Currency c = currencies.get(currency);
        return c != null ? c.format(units) : units + " " + currency;
    }

    private static String note(Transaction tx) {
        return tx.note().isEmpty() ? "" : "  \"" + tx.note() + "\"";
    }
}
