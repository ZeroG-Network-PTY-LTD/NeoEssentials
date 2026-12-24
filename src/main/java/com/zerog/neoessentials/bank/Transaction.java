package com.zerog.neoessentials.bank;

import java.time.Instant;
import java.util.List;

/**
 * A completed, permanent change of balances.
 *
 * @param seq      position in the ledger, starting at 1 with no gaps
 * @param reason   what it was for, as a dotted code such as {@code shop.buy}
 * @param by       who or what caused it: a player, the console, a feature
 * @param note     free text for people, may be empty
 * @param reverses the transaction this one undoes, or 0
 * @param postings the balance changes; they add up to zero in every currency
 */
public record Transaction(long seq, Instant time, String reason, String by, String note, long reverses,
                          List<Posting> postings) {
    public record Posting(Holding holding, long change) {}

    public Transaction { postings = List.copyOf(postings); }

    public boolean touches(AccountId account) {
        return postings.stream().anyMatch(p -> p.holding().account().equals(account));
    }
}
