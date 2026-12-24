package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.event.AccountOpeningEvent;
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
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/**
 * The way every change of money reaches the bank, so other mods get their say first. A payment,
 * in order:
 * <ol>
 * <li>Off the server thread: the payment moves to the server thread and the caller waits for it
 * ({@link ServerHop}). If the server thread does not take it in time, it is refused and nothing
 * changes.</li>
 * <li>Shape checks (currency, amounts): a payment the bank would refuse anyway goes straight to it,
 * without events.</li>
 * <li>{@link AccountOpeningEvent} for each player whose account the payment would open.</li>
 * <li>{@link PaymentAttemptEvent}.</li>
 * <li>The old {@link EconomyDepositEvent} and {@link EconomyWithdrawEvent} per player.</li>
 * <li>The bank, which opens missing holdings (see {@link #openings}) only if the payment then
 * goes through.</li>
 * <li>{@link AfterEvents#drain}, so listeners hear of the transaction before the caller moves goods.</li>
 * </ol>
 * A cancel at 3 to 5 changes nothing and is written to the refused records with the message. A
 * listener that throws counts as a cancel, and nothing a listener throws at 7 reaches the caller:
 * the money has moved, so the caller must go on and hand over. Every event runs on the server
 * thread, whichever thread paid.
 *
 * <p>{@link #open} (an account on its own) and {@link #undo} ({@code /bank undo}) follow the same
 * steps with their own event. {@link #refund} is the exception: it pays back a payment whose goods
 * could not be handed over, so a mod could only leave the player charged for nothing by stopping
 * it. It goes straight to the bank, and listeners hear of it afterwards.
 */
public final class PaymentGate {
    private static final Logger LOGGER = LoggerFactory.getLogger(PaymentGate.class);

    /** @param message why a mod cancelled it, for the payer; empty otherwise */
    public record Outcome(PaymentResult result, String message) {}

    private final Bank bank;
    private final IEventBus bus;
    private final Executor server;
    private final BooleanSupplier onServerThread;
    private final Duration hopWait;
    private final Currency main;
    private final ToLongFunction<Currency> startingUnits;
    private final Consumer<BankListener.Refusal> refusedLog;
    private final AfterEvents after;
    private final Clock clock;
    /** Only touched on the server thread. */
    private boolean asking;

    /**
     * @param server        runs tasks on the server thread, for callers on other threads
     * @param hopWait       how long such a caller waits for the server thread
     * @param main          the currency whose holding makes a player's account
     * @param startingUnits what a new holding of a currency starts with
     * @param refusedLog    where a cancelled payment is recorded
     */
    public PaymentGate(Bank bank, IEventBus bus, Executor server, BooleanSupplier onServerThread, Duration hopWait, Currency main,
                       ToLongFunction<Currency> startingUnits, Consumer<BankListener.Refusal> refusedLog, AfterEvents after, Clock clock) {
        this.bank = bank;
        this.bus = bus;
        this.server = server;
        this.onServerThread = onServerThread;
        this.hopWait = hopWait;
        this.main = main;
        this.startingUnits = startingUnits;
        this.refusedLog = refusedLog;
        this.after = after;
        this.clock = clock;
    }

    /**
     * Makes a payment, from any thread (see the class comment).
     *
     * @param openMissing open the account of each player in the payment who has none, if the
     *                    events allow it and the bank then makes the payment
     * @throws IllegalStateException inside a listener of a before-event
     */
    public Outcome pay(Payment payment, boolean openMissing) {
        return onServer(() -> payHere(payment, openMissing),
            () -> refuse(payment.reason(), payment.by(), payment.note(), payment.moves(), null, notTaken()));
    }

    /**
     * Opens a player's account with the starting balance, after {@link AccountOpeningEvent}, from
     * any thread. Rejected with {@code ACCOUNT_EXISTS} if there already is one, and with
     * {@code CANCELLED} (and the message) if a mod refused it or the server thread did not take it.
     */
    public Outcome open(UUID player, String by) {
        AccountId account = AccountId.player(player);
        return onServer(() -> {
            noEventInProgress();
            if (bank.balance(account, main).isPresent()) return new Outcome(new Rejected(Reason.ACCOUNT_EXISTS, account), "");
            String veto = askOpening(player, by, false);
            if (veto != null) {
                LOGGER.info("A mod did not allow an economy account for {}: {}", player, veto);
                return new Outcome(new Rejected(Reason.CANCELLED, account), veto);
            }
            PaymentResult result = bank.openAccount(account, main, startingUnits.applyAsLong(main), by);
            tellListeners();
            return new Outcome(result, "");
        }, () -> {
            LOGGER.warn("The economy account of {} was not opened: {}", player, notTaken());
            return new Outcome(new Rejected(Reason.CANCELLED, account), notTaken());
        });
    }

    /**
     * Undoes a transaction found by {@link Bank#findReversal}, as a new transaction, after a
     * {@link PaymentAttemptEvent} with reason {@code neoessentials:reversal} and
     * {@link PaymentAttemptEvent#reverses()} set. Reads no storage. From any thread.
     */
    public Outcome undo(Transaction original, String by) {
        List<Payment.Move> moves;
        try {
            moves = Bank.moves(new Bank.Reversal(original, null).changes());
        } catch (ArithmeticException overflow) {
            return new Outcome(new Rejected(Reason.INVALID_PAYMENT, null), "");
        }
        String note = "Undo of #" + original.seq();
        return onServer(() -> {
            noEventInProgress();
            if (!moves.isEmpty()) {
                PaymentAttemptEvent event = new PaymentAttemptEvent(Convert.reason("reversal"), by, note,
                    Convert.moves(moves, currencies()), original.seq());
                String veto = ask(event);
                if (veto != null) return refuse("reversal", by, note, moves, null, veto);
            }
            PaymentResult result = bank.reverse(original, by);
            tellListeners();
            return new Outcome(result, "");
        }, () -> refuse("reversal", by, note, moves, null, notTaken()));
    }

    /**
     * Pays back a transaction made since the start, such as a charge for goods that could not be
     * handed over (see {@link Bank#refund}). No before-event: other mods can't stop a refund, and
     * one that throws can't either. It runs on the calling thread, as no event needs the server
     * thread first. Listeners hear of it afterwards, like of any transaction.
     *
     * @throws IllegalStateException inside a listener of a before-event
     */
    public PaymentResult refund(Transaction original, String reason, String by, String note) {
        boolean serverThread = onServerThread.getAsBoolean();
        if (serverThread) noEventInProgress();
        PaymentResult result = bank.refund(original, reason, by, note);
        if (serverThread) tellListeners();
        return result;
    }

    /**
     * Runs work that reads balances and then pays through this gate, such as setting a balance to
     * an amount, on the server thread, from any thread, so what it reads is still right when it
     * pays. If the server thread does not take it in time, nothing runs, the attempt is written to
     * the refused records like a payment's, and {@code notTaken} turns that refusal into the answer.
     *
     * @param account whose money it is about, for the record
     */
    public <T> T withBalances(String reason, String by, String note, AccountId account, Supplier<T> work, Function<Outcome, T> notTaken) {
        return onServer(work, () -> notTaken.apply(refuse(reason, by, note, List.of(), account, notTaken())));
    }

    // Everything below runs on the server thread.

    private <T> T onServer(Supplier<T> work, Supplier<T> notRun) {
        if (onServerThread.getAsBoolean()) return work.get();
        return ServerHop.call(server, onServerThread, hopWait, work, notRun);
    }

    private String notTaken() {
        return "The server did not take it within " + hopWait.toSeconds() + " seconds (busy or stopping), so nothing changed.";
    }

    private void noEventInProgress() {
        if (asking) throw new IllegalStateException("No payments inside a listener of PaymentAttemptEvent or AccountOpeningEvent");
    }

    private Outcome payHere(Payment payment, boolean openMissing) {
        noEventInProgress();
        Map<String, Currency> currencies = currencies();
        if (badShape(payment, currencies)) return new Outcome(bank.pay(payment), "");

        Map<Holding, Long> openings = openings(payment, openMissing, currencies);
        for (Holding opening : openings.keySet()) {
            // A new account is a new holding in the main currency; other holdings of a player with an account are not.
            if (!opening.currency().equals(main.id()) || bank.balance(opening.account(), main).isPresent()) continue;
            String veto = askOpening(opening.account().playerUuid().orElseThrow(), payment.by(), true);
            if (veto != null) return refuse(payment.reason(), payment.by(), payment.note(), payment.moves(), opening.account(), veto);
        }
        String veto = ask(new PaymentAttemptEvent(Convert.reason(payment.reason()), payment.by(), payment.note(),
            Convert.moves(payment, currencies)));
        if (veto != null) return refuse(payment.reason(), payment.by(), payment.note(), payment.moves(), null, veto);
        Outcome legacy = legacyEvents(payment, currencies);
        if (legacy != null) return legacy;
        PaymentResult result = bank.pay(payment, openings);
        tellListeners();
        return new Outcome(result, "");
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
    private String ask(PaymentAttemptEvent event) {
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

    /** @return the cancel message, or null to go on */
    private String askOpening(UUID player, String by, boolean forPayment) {
        AccountOpeningEvent event = new AccountOpeningEvent(player, main.id(), main.toAmount(startingUnits.applyAsLong(main)), by, forPayment);
        asking = true;
        try {
            if (!bus.post(event).isCanceled()) return null;
            return event.cancelMessage().isEmpty() ? "Another mod did not allow this account." : event.cancelMessage();
        } catch (Throwable t) {
            ApiEvents.rethrowIfFatal(t);
            LOGGER.error("An AccountOpeningEvent listener failed; the account is not opened and nothing changed", t);
            return "A check of another mod failed, so the account was not opened.";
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
                String veto = null;
                try {
                    if (bus.post(event).isCanceled()) veto = "Another mod stopped this payment.";
                } catch (Throwable t) {
                    // As with PaymentAttemptEvent: nothing has changed yet, so refusing is safe.
                    ApiEvents.rethrowIfFatal(t);
                    LOGGER.error("A {} listener failed; the payment is refused and nothing changed", event.getClass().getSimpleName(), t);
                    veto = "A check of another mod failed, so the payment was refused.";
                }
                if (veto != null) return refuse(payment.reason(), payment.by(), payment.note(), payment.moves(), e.getKey(), veto);
            }
        }
        return null;
    }

    private Outcome refuse(String reason, String by, String note, List<Payment.Move> moves, AccountId account, String message) {
        Rejected vetoed = new Rejected(Reason.CANCELLED, account);
        String text = note.isEmpty() ? "cancelled: " + message : note + "; cancelled: " + message;
        refusedLog.accept(new BankListener.Refusal(clock.instant(), reason, by, text, moves, vetoed));
        return new Outcome(vetoed, message);
    }
}
