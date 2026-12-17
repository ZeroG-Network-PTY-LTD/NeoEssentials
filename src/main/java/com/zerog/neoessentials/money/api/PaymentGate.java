package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent;
import com.zerog.neoessentials.api.event.EconomyDepositEvent;
import com.zerog.neoessentials.api.event.EconomyEvent;
import com.zerog.neoessentials.api.event.EconomyWithdrawEvent;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.BankListener;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import net.neoforged.bus.api.IEventBus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The way every payment reaches the bank, so other mods get their say first. In order:
 * <ol>
 * <li>Shape checks (currency, amounts): a payment the bank would refuse anyway goes straight to it,
 * without events.</li>
 * <li>{@link PaymentAttemptEvent}, on the server thread only.</li>
 * <li>The old {@link EconomyDepositEvent} and {@link EconomyWithdrawEvent} per player, on the
 * calling thread, as before.</li>
 * <li>Open missing accounts, if asked.</li>
 * <li>The bank.</li>
 * <li>On the server thread: {@link AfterEvents#drain}, so listeners hear of the transaction before
 * the caller moves goods.</li>
 * </ol>
 * A cancel at 2 or 3 changes nothing and is written to the refused records with the message.
 */
public final class PaymentGate {
    private static final Logger LOGGER = LoggerFactory.getLogger(PaymentGate.class);

    /** @param message why a mod cancelled it, for the payer; empty otherwise */
    public record Outcome(PaymentResult result, String message) {}

    private final Bank bank;
    private final IEventBus bus;
    private final BooleanSupplier onServerThread;
    private final BiPredicate<UUID, String> ensureAccount;
    private final Consumer<BankListener.Refusal> refusedLog;
    private final AfterEvents after;
    private final Clock clock;
    /** Only touched on the server thread. */
    private boolean asking;

    /**
     * @param ensureAccount opens a player's account if missing; true if they have one afterwards
     * @param refusedLog    where a cancelled payment is recorded
     */
    public PaymentGate(Bank bank, IEventBus bus, BooleanSupplier onServerThread, BiPredicate<UUID, String> ensureAccount,
                       Consumer<BankListener.Refusal> refusedLog, AfterEvents after, Clock clock) {
        this.bank = bank;
        this.bus = bus;
        this.onServerThread = onServerThread;
        this.ensureAccount = ensureAccount;
        this.refusedLog = refusedLog;
        this.after = after;
        this.clock = clock;
    }

    /**
     * @param openMissing open the account of each player in the payment who has none, after the
     *                    events allowed it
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
        if (openMissing) {
            for (UUID player : players(payment)) {
                if (!ensureAccount.test(player, payment.by())) LOGGER.warn("Could not open the account of {} for a payment", player);
            }
        }
        PaymentResult result = bank.pay(payment);
        if (serverThread) after.drain();
        return new Outcome(result, "");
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
        } catch (RuntimeException e) {
            LOGGER.error("A PaymentAttemptEvent listener failed; the payment is refused and nothing changed", e);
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
                if (bus.post(event).isCanceled()) {
                    return refuse(payment, e.getKey(), "Another mod stopped this payment.");
                }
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

    private static Set<UUID> players(Payment payment) {
        Set<UUID> players = new LinkedHashSet<>();
        for (Payment.Move m : payment.moves()) {
            m.from().playerUuid().ifPresent(players::add);
            m.to().playerUuid().ifPresent(players::add);
        }
        return players;
    }
}
