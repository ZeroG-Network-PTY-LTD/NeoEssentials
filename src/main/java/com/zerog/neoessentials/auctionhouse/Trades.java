package com.zerog.neoessentials.auctionhouse;

import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.Transaction;

import java.io.IOException;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Buying, the part with money in it. A purchase goes: reserve the lot for the buyer (a claim
 * saved in the store), make one payment with the price and the tax, then record the sale.
 *
 * <p>The claim carries a random token that goes into the payment note. If the server stops
 * between the payment and recording the sale, or the bank can't confirm the payment, the lot
 * stays reserved and nobody else can buy it. {@link #paidTokens} later reads the bank's ledger:
 * a token there means the buyer paid and gets the item, no token means the lot goes back on sale.
 * Either way the item and the money move once.
 */
public final class Trades {
    public static final String BUY = "auction.buy";
    /** At the start of the note, so an item name can't pose as a token. */
    private static final Pattern TOKEN = Pattern.compile("^\\[claim ([0-9a-f-]{36})]");

    private Trades() {}

    public enum Outcome {
        /** Not for sale, own listing, gone: nothing happened. */
        REFUSED,
        /** The lot is in another currency than the bank's main one. Nothing happened. */
        WRONG_CURRENCY,
        /** The claim could not be saved. If {@code maybe}, the lot stays reserved until settled from the ledger. */
        CLAIM_FAILED,
        /** The bank refused the payment. The lot is back on sale (or, if the release could not be saved, settles later). */
        NOT_PAID,
        /** The bank could not confirm the payment. The lot stays reserved and settles from the ledger. */
        UNCONFIRMED,
        /** Paid and recorded as handed out: the caller gives the item now. */
        PAID_DELIVER,
        /** Paid, and the item waits in the buyer's collection box. */
        PAID_TO_BOX,
        /** Paid, but recording the sale failed; it settles from the ledger into the buyer's box. */
        PAID_UNSETTLED
    }

    /**
     * @param lot     the lot as it is now (or as it was, when nothing could be saved)
     * @param payment the bank's answer, or null if it never came to paying
     * @param why     for {@link Outcome#REFUSED}, why
     */
    public record Purchase(Outcome outcome, Lot lot, PaymentResult payment, long tax, Market.Why why) {}

    /**
     * Buys a lot. On the server thread, in one go.
     *
     * @param pay   makes the payment, through the economy so its events fire
     * @param fits  whether the buyer has room for the lot's item right now; asked only after paying
     */
    public static Purchase buy(Market market, long id, UUID buyer, String buyerName, Currency currency, AuctionSettings settings,
                               Function<Payment, PaymentResult> pay, Predicate<Lot> fits) {
        Lot seen = market.lot(id).orElse(null);
        if (seen != null && !seen.currency().equals(currency.id())) return new Purchase(Outcome.WRONG_CURRENCY, seen, null, 0, null);
        Market.Change claim = market.claim(id, buyer, buyerName, UUID.randomUUID().toString());
        if (claim instanceof Market.Change.Refused r) return new Purchase(Outcome.REFUSED, seen, null, 0, r.why());
        if (!(claim instanceof Market.Change.Done done)) return new Purchase(Outcome.CLAIM_FAILED, seen, null, 0, null);
        Lot claimed = done.after();
        long tax = settings.salesTax(claimed.price());
        PaymentResult result = pay.apply(payment(claimed, currency, tax));
        if (result instanceof PaymentResult.Unconfirmed) return new Purchase(Outcome.UNCONFIRMED, claimed, result, tax, null);
        if (!(result instanceof PaymentResult.Completed)) {
            Market.Change back = market.release(claimed);
            Lot now = back instanceof Market.Change.Done d ? d.after() : claimed;
            return new Purchase(Outcome.NOT_PAID, now, result, tax, null);
        }
        boolean deliver = fits.test(claimed);
        Market.Change sale = market.sold(claimed, deliver);
        if (!(sale instanceof Market.Change.Done d)) return new Purchase(Outcome.PAID_UNSETTLED, claimed, result, tax, null);
        return new Purchase(deliver ? Outcome.PAID_DELIVER : Outcome.PAID_TO_BOX, d.after(), result, tax, null);
    }

    /** The one payment of a purchase: the price less tax to the seller, the tax to the tax account. */
    static Payment payment(Lot claimed, Currency currency, long tax) {
        UUID buyer = claimed.claim().buyer();
        Payment payment = Payment.of(BUY, buyer.toString())
            .note("[claim " + claimed.claim().token() + "] Auction #" + claimed.id() + ": " + claimed.count() + "x " + claimed.itemName());
        if (claimed.price() - tax > 0) payment.move(AccountId.player(buyer), AccountId.player(claimed.seller()), currency, claimed.price() - tax);
        if (tax > 0) payment.move(AccountId.player(buyer), AccountId.TAX, currency, tax);
        return payment;
    }

    /** The claim token in a purchase's payment note, or null. */
    static String token(Transaction tx) {
        if (!tx.reason().equals(BUY)) return null;
        Matcher m = TOKEN.matcher(tx.note());
        return m.find() ? m.group(1) : null;
    }

    /** Reads the ledger, newest first. */
    public interface Ledger { void newestFirst(Predicate<Transaction> visitor) throws IOException; }

    /**
     * The claim tokens of every purchase paid since {@code from}. Reads storage: keep it off the
     * server thread. Only conclusive for claims old enough that no payment for them can still be
     * on its way; see {@code AuctionHouse}.
     */
    public static Set<String> paidTokens(Ledger ledger, Instant from) throws IOException {
        Set<String> tokens = new HashSet<>();
        ledger.newestFirst(tx -> {
            if (tx.time().isBefore(from)) return false;
            String token = token(tx);
            if (token != null) tokens.add(token);
            return true;
        });
        return tokens;
    }

    /** Settles old claims from the ledger's answer. Returns what changed. */
    public static List<Market.Change> settle(Market market, List<Lot> claimed, Set<String> paid) {
        return claimed.stream().map(lot -> market.settle(lot, paid.contains(lot.claim().token()))).toList();
    }
}
