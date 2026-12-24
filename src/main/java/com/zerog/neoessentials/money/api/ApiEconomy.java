package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.AccountRef;
import com.zerog.neoessentials.api.economy.CurrencyInfo;
import com.zerog.neoessentials.api.economy.EconomyApi;
import com.zerog.neoessentials.api.economy.EconomyUnavailableException;
import com.zerog.neoessentials.api.economy.PaymentRequest;
import com.zerog.neoessentials.api.economy.PaymentResult;
import com.zerog.neoessentials.api.economy.Refusal;
import com.zerog.neoessentials.api.economy.TransactionRecord;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.Transaction;
import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

/**
 * {@link EconomyApi} on top of the running economy. One object for the whole game: the economy is
 * attached while it runs and detached when it stops, and every call reads which one is attached.
 */
public final class ApiEconomy implements EconomyApi {
    public static final ApiEconomy INSTANCE = new ApiEconomy(() -> com.zerog.neoessentials.money.Economy.offReason());

    private final Supplier<String> offReason;
    private volatile EconomyAccess access;
    /** Futures still waiting, completed when the economy stops so no caller waits forever. */
    private final Set<CompletableFuture<PaymentResult>> pendingPays = ConcurrentHashMap.newKeySet();
    private final Set<CompletableFuture<?>> pendingReads = ConcurrentHashMap.newKeySet();

    public ApiEconomy(Supplier<String> offReason) {
        this.offReason = offReason;
    }

    public void attach(EconomyAccess economy) { access = economy; }

    /** The economy stopped: waiting payments are refused, waiting reads fail. */
    public void detach() {
        access = null;
        String why = unavailableReason();
        for (CompletableFuture<PaymentResult> f : List.copyOf(pendingPays)) {
            f.complete(Convert.refused(Refusal.ECONOMY_OFF, Optional.empty(), why));
        }
        for (CompletableFuture<?> f : List.copyOf(pendingReads)) f.completeExceptionally(new EconomyUnavailableException(why));
        pendingPays.clear();
        pendingReads.clear();
    }

    // Reading

    @Override public boolean isAvailable() { return access != null; }

    @Override public String unavailableReason() {
        if (access != null) return "";
        String why = offReason.get();
        return why == null || why.isEmpty() ? "The economy is off." : why;
    }

    @Override public Optional<CurrencyInfo> mainCurrency() {
        EconomyAccess a = access;
        return a == null ? Optional.empty() : a.currencyInfos().stream().filter(CurrencyInfo::main).findFirst();
    }

    @Override public List<CurrencyInfo> currencies() {
        EconomyAccess a = access;
        return a == null ? List.of() : a.currencyInfos();
    }

    @Override public Optional<BigDecimal> balance(UUID player) {
        EconomyAccess a = access;
        if (a == null) return Optional.empty();
        return amount(a.bank().balance(AccountId.player(player), a.mainCurrency()), a.mainCurrency());
    }

    @Override public Optional<BigDecimal> balance(AccountRef account, String currencyId) {
        EconomyAccess a = access;
        Currency currency = a == null ? null : currencies(a.bank()).get(currencyId);
        if (currency == null) return Optional.empty();
        AccountId id;
        try {
            id = Convert.account(account);
        } catch (IllegalArgumentException notAnAccount) {
            return Optional.empty();
        }
        return amount(a.bank().balance(id, currency), currency);
    }

    @Override public boolean acceptsPayments(UUID player) {
        EconomyAccess a = access;
        return a != null && a.acceptsPayments(player);
    }

    @Override public String format(BigDecimal amount) {
        Optional<CurrencyInfo> main = mainCurrency();
        return main.isPresent() ? main.get().format(amount) : amount.toPlainString();
    }

    // Paying

    @Override public PaymentResult payNow(PaymentRequest request) {
        EconomyAccess a = access;
        if (a != null && !a.onServerThread()) throw new IllegalStateException("payNow must be called on the server thread; use pay() elsewhere");
        return payHere(a, request);
    }

    @Override public CompletableFuture<PaymentResult> pay(PaymentRequest request) {
        EconomyAccess a = access;
        if (a == null) return CompletableFuture.completedFuture(off());
        if (a.onServerThread()) return CompletableFuture.completedFuture(payHere(a, request));
        CompletableFuture<PaymentResult> future = new CompletableFuture<>();
        pendingPays.add(future);
        future.whenComplete((r, e) -> pendingPays.remove(future));
        try {
            a.serverExecutor().execute(() -> {
                EconomyAccess now = access;
                // A stopped server runs tasks on the calling thread; then the economy is gone anyway.
                if (now == null || !now.onServerThread()) {
                    future.complete(off());
                    return;
                }
                try {
                    future.complete(payHere(now, request));
                } catch (RuntimeException e) {
                    future.completeExceptionally(e);
                }
            });
        } catch (RejectedExecutionException e) {
            future.complete(off());
        }
        if (access == null) future.complete(off());
        return future;
    }

    /** On the server thread, or with no economy. */
    private PaymentResult payHere(EconomyAccess a, PaymentRequest request) {
        if (a == null) return off();
        Map<String, Currency> currencies = currencies(a.bank());
        Payment payment = Payment.of(Convert.reason(request.reason()),
            request.causedBy().map(UUID::toString).orElse(request.reason().namespace())).note(request.note());
        for (PaymentRequest.Move m : request.moves()) {
            Currency currency = m.currency() == null ? a.mainCurrency() : currencies.get(m.currency());
            if (currency == null) return Convert.refused(Refusal.UNKNOWN_CURRENCY, Optional.empty(), "No currency " + m.currency());
            long units;
            try {
                units = currency.toUnits(m.amount());
            } catch (ArithmeticException e) {
                return Convert.refused(Refusal.INVALID_AMOUNT, Optional.empty(),
                    m.amount().toPlainString() + " has more than " + currency.decimals() + " decimals or is too large");
            }
            payment.move(Convert.account(m.from()), Convert.account(m.to()), currency, units);
        }
        PaymentGate.Outcome outcome = a.gate().pay(payment, request.openMissingAccounts());
        return Convert.result(outcome.result(), outcome.message());
    }

    private PaymentResult off() {
        return Convert.refused(Refusal.ECONOMY_OFF, Optional.empty(), unavailableReason());
    }

    @Override public Optional<BigDecimal> sellPrice(ItemStack stack, UUID seller) {
        EconomyAccess a = access;
        if (a == null) return Optional.empty();
        if (!a.onServerThread()) throw new IllegalStateException("sellPrice must be called on the server thread");
        return a.sellUnits(stack, seller).map(a::amount);
    }

    // Ledger reads

    @Override public CompletableFuture<List<TransactionRecord>> history(UUID player, int limit) {
        if (limit < 1 || limit > 500) throw new IllegalArgumentException("limit must be 1 to 500: " + limit);
        return read(a -> () -> {
            Map<String, Currency> currencies = currencies(a.bank());
            List<TransactionRecord> records = new ArrayList<>();
            for (Transaction tx : a.bank().history(AccountId.player(player), limit)) records.add(Convert.transaction(tx, currencies));
            return records;
        });
    }

    @Override public CompletableFuture<Optional<TransactionRecord>> transaction(long number) {
        return read(a -> () -> {
            if (number < 1) return Optional.empty();
            Transaction[] found = {null};
            a.bank().transactionsAfter(number - 1, tx -> {
                if (tx.seq() == number) found[0] = tx;
                return false;
            });
            return Optional.ofNullable(found[0]).map(tx -> Convert.transaction(tx, currencies(a.bank())));
        });
    }

    private <T> CompletableFuture<T> read(java.util.function.Function<EconomyAccess, Callable<T>> work) {
        EconomyAccess a = access;
        if (a == null) return CompletableFuture.failedFuture(new EconomyUnavailableException(unavailableReason()));
        CompletableFuture<T> future = new CompletableFuture<>();
        pendingReads.add(future);
        future.whenComplete((r, e) -> pendingReads.remove(future));
        Callable<T> io = work.apply(a);
        try {
            a.reads().execute(() -> {
                try {
                    future.complete(io.call());
                } catch (Exception e) {
                    // An IOException stays the cause, as the javadoc of EconomyApi says.
                    future.completeExceptionally(e);
                }
            });
        } catch (RejectedExecutionException e) {
            future.completeExceptionally(new EconomyUnavailableException(unavailableReason()));
        }
        return future;
    }

    private static Map<String, Currency> currencies(Bank bank) {
        Map<String, Currency> all = new LinkedHashMap<>();
        for (Currency c : bank.currencies()) all.put(c.id(), c);
        return all;
    }

    private static Optional<BigDecimal> amount(OptionalLong units, Currency currency) {
        return units.isPresent() ? Optional.of(currency.toAmount(units.getAsLong())) : Optional.empty();
    }
}
