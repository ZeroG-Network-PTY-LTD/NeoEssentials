package com.zerog.neoessentials.money;

import com.zerog.neoessentials.api.economy.CurrencyInfo;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.BankListener;
import com.zerog.neoessentials.bank.BankSettings;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import com.zerog.neoessentials.bank.Records;
import com.zerog.neoessentials.bank.Transaction;
import com.zerog.neoessentials.money.api.AfterEvents;
import com.zerog.neoessentials.money.api.Convert;
import com.zerog.neoessentials.money.api.EconomyAccess;
import com.zerog.neoessentials.money.api.PaymentGate;
import com.zerog.neoessentials.money.api.ServerHop;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * The running economy: the bank plus what the game needs around it. {@link #get()} is null while
 * the economy is off, and {@link #offReason()} says why. See {@code package-info.java} for how a
 * feature charges a player. It is also what the public economy API ({@code api.economy}) runs on.
 */
public final class Economy implements EconomyAccess {
    private static final Logger LOGGER = LoggerFactory.getLogger(Economy.class);

    private static volatile Economy running;
    private static volatile String offReason = "The economy has not started yet.";

    final MinecraftServer server;
    final Bank bank;
    final Records records;
    final Saves saves;
    final PlayerRules rules;
    final Activity activity;
    private final Currency currency;
    private final PayToggles toggles;
    private final Prices prices;
    private final Map<UUID, List<String>> oldHistory;
    private final Names names;
    private final ExecutorService readers = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NeoEssentials-Economy-Reads");
        t.setDaemon(true);
        return t;
    });
    private volatile BankSettings settings;
    private final AtomicLong changes = new AtomicLong();
    private final AfterEvents after;
    private final PaymentGate gate;

    Economy(MinecraftServer server, Bank bank, Records records, Saves saves, BankSettings settings, PlayerRules rules,
            PayToggles toggles, Prices prices, Activity activity, Names names, Map<UUID, List<String>> oldHistory) {
        this.server = server;
        this.bank = bank;
        this.records = records;
        this.saves = saves;
        this.settings = settings;
        this.rules = rules;
        this.currency = settings.main().toCurrency();
        this.toggles = toggles;
        this.prices = prices;
        this.activity = activity;
        this.oldHistory = oldHistory;
        this.names = names;
        // The leaderboard refresh goes with the after-events: server.execute would run it at once
        // on the server thread, still under the bank's lock.
        this.after = new AfterEvents(NeoForge.EVENT_BUS, tx -> Convert.transaction(tx, currencies()), Economy::leaderboardChanged);
        this.gate = new PaymentGate(bank, NeoForge.EVENT_BUS, server, server::isSameThread, ServerHop.PAYMENT_WAIT, currency,
            this::startingUnits, records::refused, after, Clock.systemDefaultZone());
        bank.addListener(new BankListener() {
            @Override public void committed(Transaction transaction) {
                // Only hand on: the bank is locked while it tells us.
                changes.incrementAndGet();
            }
        });
        bank.addListener(after);
    }

    // Running or not

    /** The running economy, or null while it is off. */
    public static Economy get() { return running; }

    /** Why the economy is off, for players and the log. */
    public static String offReason() { return offReason; }

    static void started(Economy economy) {
        running = economy;
        offReason = "";
    }

    static void stopped(String why) {
        running = null;
        offReason = why;
    }

    // Reading

    public Currency currency() { return currency; }
    /** Goes up with every transaction, also other servers' ones, so caches know when to refresh. */
    public long changes() { return changes.get(); }
    public BankSettings settings() { return settings; }
    public String format(long units) { return currency.format(units); }
    public BigDecimal amount(long units) { return currency.toAmount(units); }
    public PayToggles payToggles() { return toggles; }
    public Prices prices() { return prices; }

    /** The balance in units, or empty if the player has no account. Never creates one. */
    public OptionalLong balance(UUID player) { return bank.balance(AccountId.player(player), currency); }

    public boolean hasAccount(UUID player) { return balance(player).isPresent(); }

    /** Any account's balance in the main currency; empty if it has never held any. */
    public OptionalLong balance(AccountId account) { return bank.balance(account, currency); }

    /** Every player's balance in units, as of one moment. */
    public Map<UUID, Long> playerBalances() {
        Map<UUID, Long> result = new HashMap<>();
        bank.balances(currency).forEach((account, units) -> account.playerUuid().ifPresent(p -> result.put(p, units)));
        return result;
    }

    public long startingBalance() { return currency.toUnitsRounded(settings.main().startingBalance()); }

    /** What a new holding of any currency starts with, from bank.json. */
    long startingUnits(Currency of) {
        for (BankSettings.CurrencySettings c : settings.currencies()) {
            if (c.id().equals(of.id())) return of.toUnitsRounded(c.startingBalance());
        }
        return 0;
    }
    public double taxPercent(UUID player) { return rules.taxPercent(player); }
    public long payLimit(UUID player) { return rules.payLimit(player, currency); }
    public BigDecimal sellMultiplier(UUID player) { return rules.sellMultiplier(player); }

    /** What the old economy kept as free text, before the bank existed. Oldest first. */
    public List<String> oldHistory(UUID player) { return oldHistory.getOrDefault(player, List.of()); }

    /** A player's last known name, or the start of the UUID. */
    public String name(UUID player) {
        String known = lookUp(names, server, player);
        return known != null ? known : player.toString().substring(0, 8);
    }

    /** The stored name, else the server's profile cache (then remembered), else null. */
    private static String lookUp(Names names, MinecraftServer server, UUID player) {
        String known = names.get(player).orElse(null);
        if (known != null) return known;
        try {
            var cache = server.services().nameToIdCache();
            net.minecraft.server.players.NameAndId profile = cache == null ? null : cache.get(player).orElse(null);
            if (profile != null && profile.name() != null) {
                names.remember(player, profile.name());
                return profile.name();
            }
        } catch (RuntimeException e) {
            LOGGER.debug("Could not look up the name of {}", player, e);
        }
        return null;
    }

    public String name(AccountId account) {
        return account.playerUuid().map(this::name).orElse(account.id());
    }

    /** Remembers a player's name for messages and records, from a join or a confirmed name lookup. */
    public void rememberName(UUID player, String name) { names.remember(player, name); }

    /**
     * A name seen in other data, such as a shop sign or an auction lot. Kept only while no name is
     * known for the player, so {@code /baltop} can name owners who have not joined this server.
     */
    public void nameHint(UUID player, String name) { names.hint(player, name); }

    /**
     * For the text records: null when unknown, so they show the UUID. Static, because the records
     * start (and may write) before the economy exists.
     */
    static String knownName(Names names, MinecraftServer server, AccountId account) {
        UUID player = account.playerUuid().orElse(null);
        return player == null ? null : lookUp(names, server, player);
    }

    /** Every currency of the bank by id, in the order of bank.json. */
    public Map<String, Currency> currencies() {
        Map<String, Currency> all = new LinkedHashMap<>();
        for (Currency c : bank.currencies()) all.put(c.id(), c);
        return all;
    }

    ZoneId zone() { return ZoneId.systemDefault(); }

    // Changing. Every change of money goes through pay().

    /**
     * Makes a payment: the one way a feature changes money. Goes through the {@link PaymentGate}:
     * mods may cancel it ({@code PaymentAttemptEvent}), the old cancellable deposit and withdraw
     * events fire for every player whose balance goes up or down, then the bank decides. From
     * another thread the payment runs on the server thread and the caller waits for it, up to
     * {@link ServerHop#PAYMENT_WAIT}; then it is refused with nothing changed.
     */
    public PaymentResult pay(Payment payment) {
        return pay(payment, false);
    }

    /**
     * Like {@link #pay(Payment)}, and with {@code openMissing} a player in the payment who has no
     * account gets one with the starting balance, as part of the payment: a payment that is
     * cancelled or refused opens nothing.
     */
    public PaymentResult pay(Payment payment, boolean openMissing) {
        return gate.pay(payment, openMissing).result();
    }

    /**
     * Pays back a transaction whose goods could not be handed over, such as a kit charge or a
     * listing fee. Other mods can't cancel it (no {@code PaymentAttemptEvent} or old deposit and
     * withdraw events), but they hear of it afterwards. The bank still refuses it if the money
     * was spent since; the caller then writes down what is owed.
     *
     * @param original what the charge's {@link PaymentResult.Completed} holds, from this run of the server
     */
    public PaymentResult refund(Transaction original, String reason, String by, String note) {
        return gate.refund(original, reason, by, note);
    }

    /**
     * Pays a player from the server, such as money from the API or a crate. A player without an
     * account gets one in the same payment, so a refused payment leaves no new account behind.
     */
    public PaymentResult grant(UUID player, long units, String reason, String by, String note) {
        return pay(Payment.of(reason, by).move(AccountId.SERVER, AccountId.player(player), currency, units).note(note), true);
    }

    /** Takes money from a player for something the server provides, such as a kit. */
    public PaymentResult charge(UUID player, long units, String reason, String by, String note) {
        return pay(Payment.of(reason, by).move(AccountId.player(player), AccountId.SERVER, currency, units).note(note));
    }

    /** Pays a player from the server, such as for items sold with {@code /sell}. */
    public PaymentResult payOut(UUID player, long units, String reason, String by, String note) {
        return pay(Payment.of(reason, by).move(AccountId.SERVER, AccountId.player(player), currency, units).note(note));
    }

    /**
     * Moves a player's balance to {@code target} with one payment to or from the server. Empty if
     * the balance already is the target, so there was nothing to do.
     */
    public Optional<PaymentResult> setBalance(UUID player, long target, String reason, String by, String note) {
        return setBalance(player, target, reason, by, note, false);
    }

    /**
     * Like {@link #setBalance(UUID, long, String, String, String)}. With {@code openMissing}, a
     * player without an account gets one in the same payment, counted from the starting balance;
     * if that already is the target, the account is just opened. A refused payment opens nothing.
     */
    public Optional<PaymentResult> setBalance(UUID player, long target, String reason, String by, String note, boolean openMissing) {
        // The difference must be counted on the thread that pays, or a payment in between would be counted wrong.
        // Not taken in time: refused, and written to the refused records like any payment.
        if (!server.isSameThread()) {
            String what = (note == null || note.isEmpty() ? "" : note + "; ") + "set balance to " + format(target);
            return gate.withBalances(reason, by, what, AccountId.player(player),
                () -> setBalance(player, target, reason, by, note, openMissing), out -> Optional.of(out.result()));
        }
        OptionalLong current = balance(player);
        if (current.isEmpty() && !openMissing) return Optional.of(new Rejected(Reason.NO_ACCOUNT, AccountId.player(player)));
        long from = current.isPresent() ? current.getAsLong() : startingUnits(currency);
        long difference;
        try {
            difference = Math.subtractExact(target, from);
        } catch (ArithmeticException tooLarge) {
            return Optional.of(new Rejected(Reason.INVALID_PAYMENT, AccountId.player(player)));
        }
        if (difference == 0) return current.isPresent() ? Optional.empty() : Optional.of(openAccount(player, by));
        AccountId account = AccountId.player(player);
        Payment payment = difference > 0
            ? Payment.of(reason, by).move(AccountId.SERVER, account, currency, difference)
            : Payment.of(reason, by).move(account, AccountId.SERVER, currency, -difference);
        return Optional.of(pay(payment.note(note), openMissing));
    }

    /**
     * Opens a player's account with the starting balance, as a transaction from the server, after
     * {@code AccountOpeningEvent}. Rejected with {@code ACCOUNT_EXISTS} if there already is one,
     * and with {@code CANCELLED} if a mod refused it. From any thread, like {@link #pay(Payment)}.
     */
    public PaymentResult openAccount(UUID player, String by) {
        return gate.open(player, by).result();
    }

    /** Opens the account if there is none yet. True if the player has an account afterwards. */
    public boolean ensureAccount(UUID player, String by) {
        if (hasAccount(player)) return true;
        PaymentResult result = openAccount(player, by);
        return result.ok() || hasAccount(player);
    }

    void use(BankSettings newSettings) {
        settings = newSettings;
        rules.use(newSettings);
        toggles.defaultTo(newSettings.pay().acceptByDefault());
        toggles.confirmDefaultTo(newSettings.pay().confirm().byDefault());
    }

    // Reading the ledger. These read storage: call them through read(), off the server thread.

    /** A player's newest transactions as chat lines, newest first. */
    public List<String> historyLines(UUID player, int limit) throws IOException {
        return historyLines(AccountId.player(player), limit);
    }

    /** The same for any account, including the server's own ({@link AccountId#SERVER}, {@link AccountId#TAX}). */
    public List<String> historyLines(AccountId account, int limit) throws IOException {
        Map<String, Currency> currencies = currencies();
        List<String> lines = new ArrayList<>();
        for (Transaction tx : bank.history(account, limit)) lines.add(Statement.line(tx, account, this::name, currencies, zone()));
        return lines;
    }

    /** Every detail of one transaction, or empty if there is no such number. */
    public List<String> transactionLines(long seq) throws IOException {
        List<String> lines = new ArrayList<>();
        if (seq < 1) return lines;
        bank.transactionsAfter(seq - 1, tx -> {
            if (tx.seq() == seq) lines.addAll(Statement.details(tx, this::name, currencies(), zone()));
            return false;
        });
        return lines;
    }

    /** The newest transaction the bank knows. A payment made after this call gets a higher number. */
    public long lastTransaction() { return bank.lastSeq(); }

    /** All transactions, newest first, until the visitor returns false. For features that settle their own records. */
    public void transactionsNewestFirst(java.util.function.Predicate<Transaction> visitor) throws IOException {
        bank.transactionsNewestFirst(visitor);
    }

    /**
     * Finds a transaction for {@link #undo} and checks it wasn't undone before. Reads the whole
     * ledger, so run it through {@link #read}, off the server thread.
     */
    public Bank.Reversal findUndo(long seq) throws IOException {
        return bank.findReversal(seq);
    }

    /**
     * Undoes a transaction by paying everything back, as a new transaction, after a
     * {@code PaymentAttemptEvent} (reason {@code neoessentials:reversal}). Refused if the money was
     * spent since, or if a mod cancelled it ({@link PaymentGate.Outcome#message()} says why). Reads
     * no storage; call it on the server thread. It moves only money, never items.
     *
     * @param original what {@link #findUndo} found
     */
    public PaymentGate.Outcome undo(Transaction original, String by) {
        return gate.undo(original, by);
    }

    /**
     * Runs storage reads (history, transaction lookups) off the server thread, then hands the
     * result back on it. {@code failed} gets the error, also on the server thread.
     */
    public <T> void read(Callable<T> io, Consumer<T> then, Consumer<Exception> failed) {
        readers.execute(() -> {
            try {
                T result = io.call();
                server.execute(() -> then.accept(result));
            } catch (Exception e) {
                LOGGER.error("Could not read the bank's storage", e);
                server.execute(() -> failed.accept(e));
            }
        });
    }

    void closeReaders() {
        readers.shutdownNow();
    }

    // For the public economy API

    public AfterEvents afterEvents() { return after; }

    @Override public Bank bank() { return bank; }
    @Override public PaymentGate gate() { return gate; }
    @Override public Currency mainCurrency() { return currency; }

    @Override public List<CurrencyInfo> currencyInfos() {
        List<CurrencyInfo> all = new ArrayList<>();
        BankSettings s = settings;
        for (BankSettings.CurrencySettings c : s.currencies()) {
            CurrencyInfo info = new CurrencyInfo(c.id(), c.symbol(), c.name(), c.namePlural(), c.decimals(), c.id().equals(currency.id()));
            if (info.main()) all.add(0, info);
            else all.add(info);
        }
        return all;
    }

    @Override public boolean acceptsPayments(UUID player) { return toggles.accepts(player); }
    @Override public Executor serverExecutor() { return server; }
    @Override public boolean onServerThread() { return server.isSameThread(); }
    @Override public Executor reads() { return readers; }

    /** Empty without a price, or when the sale would be too large for the currency. */
    @Override public Optional<Long> sellUnits(ItemStack stack, UUID seller) {
        Optional<BigDecimal> price = ItemPricing.unitPrice(this, stack, seller);
        if (price.isEmpty()) return Optional.empty();
        try {
            return Optional.of(Amounts.sale(price.get(), seller == null ? BigDecimal.ONE : sellMultiplier(seller), stack.getCount(), currency));
        } catch (ArithmeticException tooLarge) {
            return Optional.empty();
        }
    }

    /** Called on the server thread after every transaction, also other servers' ones. */
    private static void leaderboardChanged() {
        try {
            var board = com.zerog.neoessentials.leaderboard.LeaderboardManager.getInstance().getBoard("money");
            if (board != null) board.invalidate();
        } catch (RuntimeException e) {
            LOGGER.debug("Could not refresh the money leaderboard", e);
        }
    }

    /** Writes a line to the admin notices in the bank records, such as money a feature still owes. */
    public static void adminNotice(String line) {
        Economy e = running;
        if (e != null) e.records.admin(line);
    }

    // For code that only shows money, such as placeholders and the dashboard.

    /** The main currency's symbol, also while the economy is off. */
    public static String symbol() {
        Economy e = running;
        return e != null ? e.currency.symbol() : "$";
    }

    /** A player's balance, or zero without an account or while the economy is off. */
    public static BigDecimal balanceOrZero(UUID player) {
        Economy e = running;
        if (e == null) return BigDecimal.ZERO;
        return e.amount(e.balance(player).orElse(0));
    }
}
