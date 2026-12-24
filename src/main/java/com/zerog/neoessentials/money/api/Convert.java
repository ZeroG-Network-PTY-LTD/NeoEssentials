package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.AccountRef;
import com.zerog.neoessentials.api.economy.PaymentReason;
import com.zerog.neoessentials.api.economy.PaymentRequest;
import com.zerog.neoessentials.api.economy.Refusal;
import com.zerog.neoessentials.api.economy.TransactionRecord;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.Transaction;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Between the bank's types and the public API's. Nothing here touches the game. */
public final class Convert {
    private Convert() {}

    public static AccountRef account(AccountId id) {
        if (id.playerUuid().isPresent()) return new AccountRef.Player(id.playerUuid().get());
        if (id.equals(AccountId.SERVER)) return new AccountRef.Server();
        if (id.equals(AccountId.TAX)) return new AccountRef.Tax();
        return new AccountRef.Other(id.toString());
    }

    public static AccountId account(AccountRef ref) {
        if (ref instanceof AccountRef.Player p) return AccountId.player(p.uuid());
        if (ref instanceof AccountRef.Server) return AccountId.SERVER;
        if (ref instanceof AccountRef.Tax) return AccountId.TAX;
        return AccountId.parse(((AccountRef.Other) ref).id());
    }

    /** NeoEssentials' own reasons are stored without a namespace; the API always shows one. */
    public static String reason(String stored) {
        return stored.indexOf(':') > 0 ? stored : PaymentReason.NEOESSENTIALS + ":" + stored;
    }

    /** How a mod's reason is stored in the ledger. */
    public static String reason(PaymentReason reason) {
        return reason.namespace() + ":" + reason.path();
    }

    /** An amount in units as a decimal; an unknown currency shows the bare units. */
    public static BigDecimal amount(long units, String currency, Map<String, Currency> currencies) {
        Currency c = currencies.get(currency);
        return c != null ? c.toAmount(units) : BigDecimal.valueOf(units);
    }

    public static TransactionRecord transaction(Transaction tx, Map<String, Currency> currencies) {
        List<TransactionRecord.BalanceChange> changes = new ArrayList<>();
        for (Transaction.Posting p : tx.postings()) {
            changes.add(new TransactionRecord.BalanceChange(account(p.holding().account()), p.holding().currency(),
                amount(p.change(), p.holding().currency(), currencies)));
        }
        return new TransactionRecord(tx.seq(), tx.time(), reason(tx.reason()), tx.by(), tx.note(), tx.reverses(), changes);
    }

    /** A bank payment's moves as the API shows them, with the currency always filled in. */
    public static List<PaymentRequest.Move> moves(Payment payment, Map<String, Currency> currencies) {
        return moves(payment.moves(), currencies);
    }

    /** Bank moves as the API shows them, with the currency always filled in. */
    public static List<PaymentRequest.Move> moves(List<Payment.Move> bankMoves, Map<String, Currency> currencies) {
        List<PaymentRequest.Move> moves = new ArrayList<>();
        for (Payment.Move m : bankMoves) {
            moves.add(new PaymentRequest.Move(account(m.from()), account(m.to()), m.currency(), amount(m.units(), m.currency(), currencies)));
        }
        return moves;
    }

    public static Refusal refusal(PaymentResult.Reason why) {
        return switch (why) {
            case INVALID_PAYMENT -> Refusal.INVALID_AMOUNT;
            case UNKNOWN_CURRENCY -> Refusal.UNKNOWN_CURRENCY;
            case NO_ACCOUNT -> Refusal.NO_ACCOUNT;
            case INSUFFICIENT_FUNDS -> Refusal.INSUFFICIENT_FUNDS;
            case ABOVE_MAXIMUM -> Refusal.ABOVE_MAXIMUM;
            case CANCELLED -> Refusal.CANCELLED;
            case STORAGE_FAILED -> Refusal.STORAGE_FAILED;
            case ACCOUNT_EXISTS, NO_SUCH_TRANSACTION, ALREADY_REVERSED -> Refusal.OTHER;
        };
    }

    /**
     * The bank's answer as the API shows it.
     *
     * @param message why it was cancelled, from the gate; empty for the bank's own refusals
     */
    public static com.zerog.neoessentials.api.economy.PaymentResult result(PaymentResult result, String message) {
        if (result instanceof PaymentResult.Completed c) return new com.zerog.neoessentials.api.economy.PaymentResult.Completed(c.transaction().seq());
        if (result instanceof PaymentResult.Unconfirmed u) return new com.zerog.neoessentials.api.economy.PaymentResult.Unconfirmed(u.transaction().seq());
        PaymentResult.Rejected r = (PaymentResult.Rejected) result;
        String text = message.isEmpty() ? r.why().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ') : message;
        return refused(refusal(r.why()), r.account() == null ? Optional.empty() : Optional.of(account(r.account())), text);
    }

    public static com.zerog.neoessentials.api.economy.PaymentResult.Refused refused(Refusal refusal, Optional<AccountRef> account, String message) {
        return new com.zerog.neoessentials.api.economy.PaymentResult.Refused(refusal, account, message);
    }
}
