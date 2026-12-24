package com.zerog.neoessentials.money;

import com.zerog.neoessentials.api.economy.event.EconomyStateEvent;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.BankSettings;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.FileLedger;
import com.zerog.neoessentials.bank.Ledger;
import com.zerog.neoessentials.bank.MySqlLedger;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.Records;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.money.api.ApiEconomy;
import com.zerog.neoessentials.money.api.ApiEvents;
import com.zerog.neoessentials.storage.DataStore;
import com.zerog.neoessentials.storage.StorageManager;
import com.zerog.neoessentials.util.ResourceUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Starts the economy at server start, before anything needs it, and stops it at server stop.
 * If it can't start, the server still runs: {@link Economy#get()} stays null and
 * {@link Economy#offReason()} says why, in commands and the log.
 *
 * <p>Files: settings in {@code config/neoessentials/bank.json} (made once from the old
 * {@code economy.json}), the ledger in {@code neoessentials/bank/ledger/} or in MySQL when
 * {@code storage.type} is {@code mysql}, and the text records in {@code neoessentials/bank/records/}.
 */
@EventBusSubscriber(modid = "neoessentials")
public final class EconomyLifecycle {
    private static final Logger LOGGER = LoggerFactory.getLogger(EconomyLifecycle.class);
    static final Path SETTINGS = ResourceUtil.getConfigPath("bank.json");
    static final Path OLD_SETTINGS = ResourceUtil.getConfigPath("economy.json");
    static final Path FOLDER = ResourceUtil.getDataPath("bank");

    private static ScheduledExecutorService timer;

    private EconomyLifecycle() {}

    public static synchronized void start(MinecraftServer server) {
        start(server, "server start");
    }

    /** @param why for {@link EconomyStateEvent.Started} */
    private static void start(MinecraftServer server, String why) {
        if (Economy.get() != null) return;
        if (!ConfigManager.isEconomyEnabled()) {
            off("The economy is turned off in main.json (modules.economyEnabled is false).");
            return;
        }
        BankSettings settings;
        try {
            settings = BankSettings.loadOrCreate(SETTINGS, OLD_SETTINGS);
        } catch (IOException | RuntimeException e) {
            off("The economy is off: " + e.getMessage() + ". Fix config/neoessentials/bank.json and run /neoe reload.");
            return;
        }
        DataStore store = StorageManager.getInstance().getStore();
        String type = ConfigManager.getInstance().getStorageType();
        if ("mysql".equals(type) && !"mysql".equals(StorageManager.getInstance().getActiveType())) {
            off("The economy is off: storage.type is mysql but the database could not be reached at startup, so the other data"
                + " fell back to JSON. The bank won't run on a different store than its data. Fix storage.mysql and restart.");
            return;
        }
        Saves saves = new Saves(store);
        Bank bank = null;
        Records records = null;
        try {
            List<Currency> currencies = settings.currencies().stream().map(BankSettings.CurrencySettings::toCurrency).toList();
            PlayerRules rules = new PlayerRules(settings);
            bank = new Bank(openLedger(type), rules, currencies, Clock.systemDefaultZone());
            if ("mysql".equals(type) && bank.lastSeq() == 0 && fileLedgerHasTransactions(FOLDER.resolve("ledger"))) {
                throw new IOException("storage.type is mysql, but the MySQL bank is empty while the file ledger in neoessentials/bank/ledger"
                    + " has transactions. Switching storage.type does not move the bank, so starting now would give every player the"
                    + " starting balance again. Set storage.type back to json, or move that ledger folder away if a new, empty bank"
                    + " in MySQL is really wanted");
            }
            // Read before the records start, so their first lines (and the day's balance list,
            // written at start) already show names.
            Names names = new Names(saves);
            records = new Records(FOLDER.resolve("records"), bank, account -> Economy.knownName(names, server, account),
                Clock.systemDefaultZone());
            PayToggles toggles = new PayToggles(saves, settings.pay().acceptByDefault(), settings.pay().confirm().byDefault());
            Prices prices = new Prices(saves);
            Activity activity = new Activity(saves);
            OldData.LegacyFiles legacy = OldData.LegacyFiles.in(ResourceUtil.getDataPath(""), ResourceUtil.getConfigPath(""));
            Map<UUID, List<String>> oldHistory = FirstImport.run(bank, settings.main().toCurrency(), records, saves, toggles,
                prices, activity, legacy);

            Economy economy = new Economy(server, bank, records, saves, settings, rules, toggles, prices, activity, names, oldHistory);
            Economy.started(economy);
            ApiEconomy.INSTANCE.attach(economy);
            records.admin("Economy started, " + ("mysql".equals(type) ? "ledger in MySQL" : "ledger in files"));
            timer = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "NeoEssentials-Economy-Timer");
                t.setDaemon(true);
                return t;
            });
            timer.scheduleWithFixedDelay(() -> checkInactiveAccounts(server), 5, 60, TimeUnit.MINUTES);
            LOGGER.info("Economy started: {} accounts, currency {}", bank.balances(settings.main().toCurrency()).size(), settings.mainCurrency());
        } catch (IOException | RuntimeException e) {
            if (records != null) {
                records.admin("The economy could not start: " + e.getMessage());
                records.close();
            }
            if (bank != null) {
                try {
                    bank.close();
                } catch (IOException again) {
                    e.addSuppressed(again);
                }
            }
            saves.close();
            LOGGER.error("The economy could not start", e);
            off("The economy is off: " + e.getMessage());
            return;
        }
        ApiEvents.after(NeoForge.EVENT_BUS, new EconomyStateEvent.Started(why));
    }

    /** True if the folder holds a file ledger with at least one transaction written. */
    static boolean fileLedgerHasTransactions(Path folder) throws IOException {
        if (!java.nio.file.Files.isDirectory(folder)) return false;
        try (var files = java.nio.file.Files.list(folder)) {
            for (Path f : (Iterable<Path>) files::iterator) {
                if (f.getFileName().toString().matches("ledger-\\d+\\.jsonl") && java.nio.file.Files.size(f) > 0) return true;
            }
        }
        return false;
    }

    private static Ledger openLedger(String storageType) throws IOException {
        if (!"mysql".equals(storageType)) return new FileLedger(FOLDER.resolve("ledger"));
        ConfigManager c = ConfigManager.getInstance();
        return MySqlLedger.connect(c.getMysqlHost(), c.getMysqlPort(), c.getMysqlDatabase(), c.getMysqlUsername(),
            c.getMysqlPassword(), c.isMysqlUseSSL(), "ne_");
    }

    private static void off(String why) {
        Economy.stopped(why);
        LOGGER.error(why);
    }

    /**
     * Writes everything and closes. Call after the features that pay (shops, auctions) have stopped.
     * {@link EconomyStateEvent.Stopping} fires first, while the economy still works; then payments
     * are refused, the last after-events are posted, and the API's waiting futures complete.
     */
    public static synchronized void stop() {
        Economy economy = Economy.get();
        if (economy != null) ApiEvents.after(NeoForge.EVENT_BUS, new EconomyStateEvent.Stopping("server stopping"));
        Economy.stopped("The server is stopping.");
        if (timer != null) timer.shutdownNow();
        timer = null;
        if (economy == null) return;
        economy.afterEvents().drain();
        ApiEconomy.INSTANCE.detach();
        economy.closeReaders();
        economy.records.admin("Economy stopped");
        economy.records.close();
        try {
            economy.bank.close();
        } catch (IOException e) {
            LOGGER.error("Could not close the bank ledger cleanly. Nothing is lost: the ledger is append-only.", e);
        }
        economy.saves.close();
    }

    /** What {@link #reload} did, as a line for the operator. */
    public record Reloaded(boolean ok, String message) {}

    /**
     * For {@code /neoe reload}: reads bank.json again, or starts the economy if it was off.
     * Changing the currencies or the storage type needs a restart.
     */
    public static synchronized Reloaded reload(MinecraftServer server) {
        Economy economy = Economy.get();
        if (economy == null) {
            if (!ConfigManager.isEconomyEnabled()) return new Reloaded(true, "The economy is turned off in main.json (modules.economyEnabled is false)");
            start(server, "reload");
            return Economy.get() != null ? new Reloaded(true, "Economy started") : new Reloaded(false, Economy.offReason());
        }
        BankSettings settings;
        try {
            settings = BankSettings.loadOrCreate(SETTINGS, OLD_SETTINGS);
        } catch (IOException | RuntimeException e) {
            return new Reloaded(false, "bank.json was not reloaded, the old settings stay in use: " + e.getMessage());
        }
        boolean sameCurrencies = settings.mainCurrency().equals(economy.settings().mainCurrency())
            && settings.currencies().stream().map(BankSettings.CurrencySettings::toCurrency).toList()
                .equals(economy.settings().currencies().stream().map(BankSettings.CurrencySettings::toCurrency).toList());
        if (!sameCurrencies) {
            return new Reloaded(false, "bank.json changes a currency (id, symbol or decimals); that needs a restart. Nothing was changed.");
        }
        economy.use(settings);
        economy.records.admin("bank.json reloaded");
        return new Reloaded(true, "Economy settings reloaded");
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        Economy economy = Economy.get();
        if (economy == null || !(event.getEntity() instanceof ServerPlayer player)) return;
        economy.rememberName(player.getUUID(), player.getGameProfile().getName());
        economy.activity.touch(player.getUUID(), System.currentTimeMillis());
        if (!economy.ensureAccount(player.getUUID(), player.getUUID().toString())) {
            // A mod may refuse it (AccountOpeningEvent); the gate logs why. The next join tries again.
            LOGGER.warn("{} has no economy account after joining; see the line above for why", player.getGameProfile().getName());
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        Economy economy = Economy.get();
        if (economy == null || !(event.getEntity() instanceof ServerPlayer player)) return;
        economy.activity.touch(player.getUUID(), System.currentTimeMillis());
    }

    /**
     * Hourly, on the timer thread: reads the last-activity records again, which other servers
     * sharing the DataStore also write, then closes accounts on the server thread.
     */
    private static void checkInactiveAccounts(MinecraftServer server) {
        Economy economy = Economy.get();
        if (economy == null || !economy.settings().inactiveAccounts().remove()) return;
        try {
            economy.activity.reload();
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Could not read the last activity of players, no accounts are closed this hour", e);
            return;
        }
        server.execute(EconomyLifecycle::closeInactiveAccounts);
    }

    /** Pays the money of long-inactive players back to the server. Runs on the server thread. */
    static void closeInactiveAccounts() {
        Economy economy = Economy.get();
        if (economy == null || !economy.settings().inactiveAccounts().remove()) return;
        int days = economy.settings().inactiveAccounts().afterDays();
        Map<AccountId, Long> balances = new HashMap<>();
        economy.playerBalances().forEach((player, units) -> balances.put(AccountId.player(player), units));
        Set<UUID> online = new HashSet<>();
        long now = System.currentTimeMillis();
        for (ServerPlayer p : economy.server.getPlayerList().getPlayers()) {
            online.add(p.getUUID());
            // Other servers only see joins and leaves here, so a long stay counts as activity too.
            economy.activity.touch(p.getUUID(), now);
        }
        Map<UUID, Long> lastActive = economy.activity.snapshot();
        for (AccountId account : InactiveAccounts.due(balances, lastActive, online, Instant.now(), days)) {
            long units = balances.get(account);
            UUID player = account.playerUuid().orElseThrow();
            String note = "Inactive for " + days + " days or more, last active " + Instant.ofEpochMilli(lastActive.get(player));
            Payment payment = units > 0
                ? Payment.of("account.close", "server").move(account, AccountId.SERVER, economy.currency(), units)
                : Payment.of("account.close", "server").move(AccountId.SERVER, account, economy.currency(), -units);
            PaymentResult result = economy.pay(payment.note(note));
            String outcome = result instanceof PaymentResult.Completed done ? "transaction #" + done.transaction().seq() : result.toString();
            LOGGER.info("Closed the inactive account of {} ({} back to the server): {}", economy.name(player), economy.format(units), outcome);
        }
    }
}
