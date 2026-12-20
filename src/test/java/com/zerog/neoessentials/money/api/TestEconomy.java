package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.CurrencyInfo;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.AccountRules;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.BankListener;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.FileLedger;
import com.zerog.neoessentials.bank.Ledger;
import com.zerog.neoessentials.bank.Payment;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.IEventBus;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The economy API's parts on a real bank, without the game: a "server thread" of its own, a
 * thread for storage reads, and an event bus of its own (NeoForge's game bus only runs once the
 * game has loaded).
 */
final class TestEconomy implements EconomyAccess, AutoCloseable {
    static final Currency COINS = new Currency("coins", "$", 2);
    static final Currency GEMS = new Currency("gems", "G", 0);
    static final Map<String, Currency> CURRENCIES = Map.of("coins", COINS, "gems", GEMS);
    static final UUID ALICE = new UUID(0, 1);
    static final UUID BOB = new UUID(0, 2);
    /** Has no account. */
    static final UUID CAROL = new UUID(0, 3);

    final IEventBus bus = BusBuilder.builder().build();
    final Bank bank;
    final AfterEvents after;
    final PaymentGate gate;
    final List<BankListener.Refusal> refused = new CopyOnWriteArrayList<>();
    final AtomicInteger leaderboardRefreshes = new AtomicInteger();
    /** What new holdings start with, by currency; none unless a test says so. */
    final Map<Currency, Long> startingUnits = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile Thread serverThread;
    final ExecutorService server = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "test-server");
        serverThread = t;
        return t;
    });
    final ExecutorService reads = Executors.newSingleThreadExecutor(r -> new Thread(r, "test-reads"));

    static TestEconomy inFolder(Path dir) throws IOException {
        return new TestEconomy(new FileLedger(dir));
    }

    TestEconomy(Ledger ledger) throws IOException {
        this(ledger, Duration.ofSeconds(10));
    }

    /** @param hopWait how long a payment from another thread waits for the test's server thread */
    TestEconomy(Ledger ledger, Duration hopWait) throws IOException {
        bank = new Bank(ledger, AccountRules.between(0, 1_000_000), List.of(COINS, GEMS), Clock.systemUTC());
        after = new AfterEvents(bus, tx -> Convert.transaction(tx, CURRENCIES), leaderboardRefreshes::incrementAndGet);
        bank.addListener(after);
        bank.addListener(new BankListener() {
            @Override public void refused(Refusal refusal) { refused.add(refusal); }
        });
        gate = new PaymentGate(bank, bus, server, this::onServerThread, hopWait, COINS, c -> startingUnits.getOrDefault(c, 0L), refused::add,
            after, Clock.systemUTC());
    }

    /** Opens accounts for Alice ($100.00) and Bob ($0.00): transactions 1 and 2. */
    TestEconomy withAliceAndBob() {
        bank.openAccount(AccountId.player(ALICE), COINS, 10_000, "test");
        bank.openAccount(AccountId.player(BOB), COINS, 0, "test");
        return this;
    }

    /** Runs on the test's server thread and waits for it. */
    <T> T onServer(Callable<T> work) throws Exception {
        try {
            return server.submit(work).get(10, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Exception cause) throw cause;
            throw e;
        }
    }

    long balance(UUID player) {
        return bank.balance(AccountId.player(player), COINS).orElse(-1);
    }

    static Payment pay(UUID from, UUID to, long units) {
        return Payment.of("pay", from.toString()).move(AccountId.player(from), AccountId.player(to), COINS, units);
    }

    Thread serverThread() { return serverThread; }

    @Override public Bank bank() { return bank; }
    @Override public PaymentGate gate() { return gate; }
    @Override public Currency mainCurrency() { return COINS; }

    @Override public List<CurrencyInfo> currencyInfos() {
        return List.of(new CurrencyInfo("coins", "$", "Coin", "Coins", 2, true), new CurrencyInfo("gems", "G", "Gem", "Gems", 0, false));
    }

    @Override public boolean acceptsPayments(UUID player) { return !player.equals(BOB); }
    @Override public Executor serverExecutor() { return server; }
    @Override public boolean onServerThread() { return Thread.currentThread() == serverThread; }
    @Override public Executor reads() { return reads; }
    @Override public Optional<Long> sellUnits(ItemStack stack, UUID seller) { return Optional.empty(); }

    @Override public void close() throws IOException {
        server.shutdownNow();
        reads.shutdownNow();
        bank.close();
    }
}
