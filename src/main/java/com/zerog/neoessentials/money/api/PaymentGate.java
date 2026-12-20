package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent;
import com.zerog.neoessentials.api.event.EconomyDepositEvent;
import com.zerog.neoessentials.api.event.EconomyEvent;
import com.zerog.neoessentials.api.event.EconomyWithdrawEvent;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.BankListener;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Holding;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import com.zerog.neoessentials.bank.Transaction;
import net.neoforged.bus.api.IEventBus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.ToLongFunction;

/**
 * The way every payment reaches the bank, so other mods get their say first. In order:
 * <ol>
 * <li>Shape checks (currency, amounts): a payment the bank would refuse anyway goes straight to it,
 * without events.</li>
 * <li>{@link PaymentAttemptEvent}, on the server thread only.</li>
 * <li>The old {@link EconomyDepositEvent} and {@link EconomyWithdrawEvent} per player, on the
 * calling thread, as before.</li>
 * <li>The bank, which opens missing holdings (see {@link #openings}) only if the payment then
 * goes through.</li>
 * <li>On the server thread: {@link AfterEvents#drain}, so listeners hear of the transaction before
 * the caller moves goods.</li>
 * </ol>
 * A cancel at 2 or 3 changes nothing and is written to the refused records with the message. A
 * listener that throws counts as a cancel, and nothing a listener throws at 5 reaches the caller:
 * the money has moved, so the caller must go on and hand over.
 *
 * <p>{@link #refund} is the exception to steps 2 and 3. It pays back a payment whose goods could
 * not be handed over, so a mod could only leave the player charged for nothing by stopping it.
 * It goes straight to the bank, and step 5 still tells listeners of it.
 */
public final class PaymentGate {
    private static final Logger LOGGER = LoggerFactory.getLogger(PaymentGate.class);

    /** @param message why a mod cancelled it, for the payer; empty otherwise */
    public record Outcome(PaymentResult result, String message) {}

    private final Bank bank;
    private final IEventBus bus;
    private final BooleanSupplier onServerThread;
    private final Currency main;
    private final ToLongFunction<Currency> startingUnits;
    private final Consumer<BankListener.Refusal> refusedLog;
    private final AfterEvents after;
    private final Clock clock;
    /** Only touched on the server thread. */
    private boolean asking;

    /**
     * @param main          the currency whose holding makes a player's account
     * @param startingUnits what a new holding of a currency starts with
     * @param refusedLog    where a cancelled payment is recorded
     */
    public PaymentGate(Bank bank, IEventBus bus, BooleanSupplier onServerThread, Currency main, ToLongFunction<Currency> startingUnits,
                       Consumer<BankListener.Refusal> refusedLog, AfterEvents after, Clock clock) {
        this.bank = bank;
        this.bus = bus;
        this.onServerThread = onServerThread;
        this.main = main;
        this.startingUnits = startingUnits;
        this.refusedLog = refusedLog;
        this.after = after;
        this.clock = clock;
    }

    /**
     * @param openMissing open the account of each player in the payment who has none, if the
     *                    events allow it and the bank then makes the payment
     * @throws IllegalStateException inside a {@link PaymentAttemptEvent} listener
     */
    public Outcome pay(Payment payment, boolean openMissing) {
        boolean serverThread = onServerThread.getAsBoolean();
        if (serverThread && asking) throw new IllegalStateException("No payments inside a PaymentAttemptEvent listener");
        Map<String, Currency> currencies = currencies();
        if (badShape(payment, currencies)) return new Outcome(bank.pay(payment), "");

        if (serverThread) {
            String veto = ask(payment, currencies);
            if (veto != null) return refuse(payment, null, veto);
        }
        Outcome legacy = legacyEvents(payment, currencies);
        if (legacy != null) return legacy;
        PaymentResult result = bank.pay(payment, openings(payment, openMissing, currencies));
        if (serverThread) tellListeners();
        return new Outcome(result, "");
    }

    /**
     * Pays back a transaction made since the start, such as a charge for goods that could not be
     * handed over (see {@link Bank#refund}). No before-event: other mods can't stop a refund, and
     * one that throws can't either. Listeners hear of it afterwards, like of any transaction.
     *
     * @throws IllegalStateException inside a {@link PaymentAttemptEvent} listener
     */
    public PaymentResult refund(Transaction original, String reason, String by, String note) {
        boolean serverThread = onServerThread.getAsBoolean();
        if (serverThread && asking) throw new IllegalStateException("No payments inside a PaymentAttemptEvent listener");
        PaymentResult result = bank.refund(original, reason, by, note);
        if (serverThread) tellListeners();
        return result;
    }

    /**
     * What the bank opens if the payment goes through, each with its currency's starting balance:
     * a player with an account (a holding in the main currency) gets the holdings in the
     * payment's other currencies they lack; a player without one gets the main holding and those
     * only with {@code openMissing}, else the bank refuses with no account.
     */
    private Map<Holding, Long> openings(Payment payment, boolean openMissing, Map<String, Currency> currencies) {
        Map<Holding, Long> open = new LinkedHashMap<>();
        for (Payment.Move m : payment.moves()) {
            for (AccountId account : List.of(m.from(), m.to())) {
                if (account.playerUuid().isEmpty()) continue;
                boolean hasAccount = bank.balance(account, main).isPresent();
                if (!hasAccount && !openMissing) continue;
                open.putIfAbsent(new Holding(account, main.id()), startingUnits.applyAsLong(main));
                Currency currency = currencies.get(m.currency());
                open.putIfAbsent(new Holding(account, currency.id()), startingUnits.applyAsLong(currency));
            }
        }
        return open;
    }

    /** The money has moved: a listener's failure must not keep the caller from handing over. */
    private void tellListeners() {
        try {
            after.drain();
        } catch (Throwable t) {
            ApiEvents.rethrowIfFatal(t);
            LOGGER.error("Telling listeners of a payment failed; the payment stands", t);
        }
    }

    private Map<String, Currency> currencies() {
        Map<String, Currency> all = new LinkedHashMap<>();
        for (Currency c : bank.currencies()) all.put(c.id(), c);
        return all;
    }

    private static boolean badShape(Payment payment, Map<String, Currency> currencies) {
        if (payment.moves().isEmpty()) return true;
        for (Payment.Move m : payment.moves()) {
            if (!currencies.containsKey(m.currency()) || m.units() <= 0 || m.from().equals(m.to())) return true;
        }
        return false;
    }

    /** @return the cancel message, or null to go on */
    private String ask(Payment payment, Map<String, Currency> currencies) {
        PaymentAttemptEvent event = new PaymentAttemptEvent(Convert.reason(payment.reason()), payment.by(), payment.note(),
            Convert.moves(payment, currencies));
        asking = true;
        try {
            if (!bus.post(event).isCanceled()) return null;
            return event.cancelMessage().isEmpty() ? "Another mod stopped this payment." : event.cancelMessage();
        } catch (Throwable t) {
            ApiEvents.rethrowIfFatal(t);
            LOGGER.error("A PaymentAttemptEvent listener failed; the payment is refused and nothing changed", t);
            return "A check of another mod failed, so the payment was refused.";
        } finally {
            asking = false;
        }
    }

    @SuppressWarnings("deprecation")
    private Outcome legacyEvents(Payment payment, Map<String, Currency> currencies) {
        Map<AccountId, Map<String, Long>> change = new LinkedHashMap<>();
        for (Payment.Move m : payment.moves()) {
            change.computeIfAbsent(m.from(), a -> new HashMap<>()).merge(m.currency(), -m.units(), Long::sum);
            change.computeIfAbsent(m.to(), a -> new HashMap<>()).merge(m.currency(), m.units(), Long::sum);
        }
        for (Map.Entry<AccountId, Map<String, Long>> e : change.entrySet()) {
            UUID player = e.getKey().playerUuid().orElse(null);
            if (player == null) continue;
            for (Map.Entry<String, Long> c : e.getValue().entrySet()) {
                if (c.getValue() == 0) continue;
                BigDecimal amount = currencies.get(c.getKey()).toAmount(Math.abs(c.getValue()));
                EconomyEvent event = c.getValue() > 0 ? new EconomyDepositEvent(player, amount) : new EconomyWithdrawEvent(player, amount);
                boolean cancelled;
                try {
                    cancelled = bus.post(event).isCanceled();
                } catch (Throwable t) {
                    // As with PaymentAttemptEvent: nothing has changed yet, so refusing is safe.
                    ApiEvents.rethrowIfFatal(t);
                    LOGGER.error("A {} listener failed; the payment is refused and nothing changed", event.getClass().getSimpleName(), t);
                    return refuse(payment, e.getKey(), "A check of another mod failed, so the payment was refused.");
                }
                if (cancelled) return refuse(payment, e.getKey(), "Another mod stopped this payment.");
            }
        }
        return null;
    }

    private Outcome refuse(Payment payment, AccountId account, String message) {
        Rejected vetoed = new Rejected(Reason.CANCELLED, account);
        String note = payment.note().isEmpty() ? "cancelled: " + message : payment.note() + "; cancelled: " + message;
        refusedLog.accept(new BankListener.Refusal(clock.instant(), payment.reason(), payment.by(), note, payment.moves(), vetoed));
        return new Outcome(vetoed, message);
    }
}
