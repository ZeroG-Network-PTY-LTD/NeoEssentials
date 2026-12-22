package com.zerog.neoessentials.auctionhouse;

import com.zerog.neoessentials.api.economy.auction.AuctionEvent;
import com.zerog.neoessentials.api.economy.auction.AuctionEvent.Sold.ItemState;
import com.zerog.neoessentials.api.economy.auction.AuctionLotView;
import com.zerog.neoessentials.api.economy.event.EconomyStateEvent;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.money.Amounts;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.storage.StorageManager;
import com.zerog.neoessentials.util.MessageUtil;
import com.zerog.neoessentials.util.ResourceUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The running auction house: the {@link Market}, its store and records, and everything a player
 * does with it. {@link #get()} is null while it is off, and {@link #offReason()} says why.
 *
 * <p>Every hand-over runs on the server thread in one go: check, save the change in the store,
 * then move the item and save the player's file. Reading the store again for other servers and
 * reading the bank's ledger happen on other threads.
 *
 * <p>Other mods hear of listings, sales, cancellations and expiries through {@link AuctionApiEvents},
 * on the server whose change was saved.
 */
@EventBusSubscriber(modid = "neoessentials")
public final class AuctionHouse {
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionHouse.class);
    static final Path SETTINGS = ResourceUtil.getConfigPath("auction.json");
    static final Path OLD_SETTINGS = Paths.get("config", "auctionhouse.json");
    static final Path FOLDER = ResourceUtil.getDataPath("auction");
    /**
     * A claim is settled from the ledger only once this server has seen it for this long. By then a
     * payment for it has either reached the ledger or never will: the bank gives up waiting for a
     * database after seconds.
     */
    static final Duration SETTLE_AFTER = Duration.ofMinutes(10);

    private static volatile AuctionHouse running;
    private static volatile String offReason = "The auction house has not started yet.";

    final MinecraftServer server;
    final LotStore store;
    final Market market;
    final AuctionLog log;
    private volatile AuctionSettings settings;
    private final ScheduledExecutorService timer;
    private final Map<Long, ItemStack> stacks = new ConcurrentHashMap<>();
    /** The old listings were not imported because the economy was off at the start. */
    private final boolean importPending;
    private int ticks;
    private boolean settling;

    private AuctionHouse(MinecraftServer server, LotStore store, Market market, AuctionLog log, AuctionSettings settings, boolean importPending) {
        this.server = server;
        this.importPending = importPending;
        this.store = store;
        this.market = market;
        this.log = log;
        this.settings = settings;
        this.timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "NeoEssentials-Auction-Timer");
            t.setDaemon(true);
            return t;
        });
        if (store.shared()) timer.scheduleWithFixedDelay(() -> server.execute(this::refresh), 3, 3, TimeUnit.SECONDS);
    }

    public static AuctionHouse get() { return running; }
    public static String offReason() { return offReason; }
    public AuctionSettings settings() { return settings; }
    public Market market() { return market; }

    // Starting and stopping

    /** Opens the store, imports the old data once, and starts. Call after the economy has started. */
    public static synchronized void start(MinecraftServer server) {
        if (running != null) return;
        if (!ConfigManager.isAuctionHouseModuleEnabled()) {
            off("The auction house is turned off in main.json (modules.auctionHouseEnabled is false).");
            return;
        }
        AuctionSettings settings;
        try {
            settings = AuctionSettings.loadOrCreate(SETTINGS, OLD_SETTINGS);
        } catch (IOException | RuntimeException e) {
            off("The auction house is off: " + e.getMessage() + ". Fix config/neoessentials/auction.json and run /ah reload.");
            return;
        }
        String type = ConfigManager.getInstance().getStorageType();
        if ("mysql".equals(type) && !"mysql".equals(StorageManager.getInstance().getActiveType())) {
            off("The auction house is off: storage.type is mysql but the database could not be reached at startup."
                + " It won't run on files while other servers may use the database. Fix storage.mysql and restart.");
            return;
        }
        LotStore store = null;
        AuctionLog log = null;
        try {
            store = openStore(type);
            log = new AuctionLog(FOLDER.resolve("records"), Clock.systemDefaultZone());
            boolean importPending = !importOldData(server, store, log);
            Market market = new Market(store, Clock.systemUTC());
            running = new AuctionHouse(server, store, market, log, settings, importPending);
            offReason = "";
            log.write("started", "Auction house started with " + market.all().size() + " lots, " + ("mysql".equals(type) ? "stored in MySQL" : "stored in files"));
            LOGGER.info("Auction house started: {} lots", market.all().size());
            // Sellers' names, for /baltop and statements, when they have not joined since the start.
            com.zerog.neoessentials.money.Economy economy = com.zerog.neoessentials.money.Economy.get();
            if (economy != null) for (Lot lot : market.all()) economy.nameHint(lot.seller(), lot.sellerName());
        } catch (IOException | RuntimeException e) {
            if (log != null) log.close();
            if (store != null) {
                try {
                    store.close();
                } catch (IOException again) {
                    e.addSuppressed(again);
                }
            }
            LOGGER.error("The auction house could not start", e);
            off("The auction house is off: " + e.getMessage());
        }
    }

    private static LotStore openStore(String type) throws IOException {
        if (!"mysql".equals(type)) return new FileLotStore(FOLDER.resolve("lots"));
        ConfigManager c = ConfigManager.getInstance();
        return MySqlLotStore.connect(c.getMysqlHost(), c.getMysqlPort(), c.getMysqlDatabase(), c.getMysqlUsername(),
            c.getMysqlPassword(), c.isMysqlUseSSL(), "ne_");
    }

    /**
     * Brings in the old auction house's records once. Needs the economy for the currency; without it,
     * waits for a start with it. False if it had to wait.
     */
    private static boolean importOldData(MinecraftServer server, LotStore store, AuctionLog log) throws IOException {
        Economy economy = Economy.get();
        if (economy == null) {
            LOGGER.warn("The economy is off, so the old auction listings are not imported yet. They will be when the economy starts.");
            return false;
        }
        OldListings.Found found = OldListings.read(StorageManager.getInstance().getStore(), economy.currency(),
            (key, count, nbt) -> Goods.fromOld(key, count, nbt, server.registryAccess()), Instant.now());
        if (store.importOnce(OldListings.MARKER, found.lots())) {
            log.importReport("the storage collections " + OldListings.ACTIVE + " and " + OldListings.EXPIRED, found.broughtOver(), found.problems());
            LOGGER.info("Imported {} lots from the old auction house, {} records could not be read (see neoessentials/auction/records/imports)",
                found.lots().size(), found.problems().size());
        }
        return true;
    }

    /**
     * The economy started later, through {@code /neoe reload}. Nobody could list while it was off,
     * so the old listings are imported now, before the first new lot takes an id they may use.
     * Restarting the auction house runs the import and loads the imported lots.
     */
    @SubscribeEvent
    public static void onEconomyStarted(EconomyStateEvent.Started event) {
        AuctionHouse house = running;
        if (house != null && house.importPending) restartForImport(house.server);
    }

    static synchronized void restartForImport(MinecraftServer server) {
        AuctionHouse house = running;
        if (house == null || !house.importPending) return;
        LOGGER.info("The economy has started: restarting the auction house to import the old listings");
        stop();
        start(server);
    }

    private static void off(String why) {
        offReason = why;
        LOGGER.error(why);
    }

    /** Saves and closes. Call before the economy stops. */
    public static synchronized void stop() {
        AuctionHouse house = running;
        running = null;
        offReason = "The server is stopping.";
        if (house == null) return;
        house.timer.shutdownNow();
        house.log.write("stopped", "Auction house stopped");
        house.log.close();
        try {
            house.store.close();
        } catch (IOException e) {
            LOGGER.error("Could not close the auction store cleanly. Nothing is lost: every change was saved when it was made.", e);
        }
    }

    /** For {@code /ah reload}: reads auction.json again, or starts the auction house if it was off. Null if that worked, else why not. */
    public static synchronized String reload(MinecraftServer server) {
        AuctionHouse house = running;
        if (house == null) {
            start(server);
            return running != null ? null : offReason;
        }
        try {
            house.settings = AuctionSettings.loadOrCreate(SETTINGS, OLD_SETTINGS);
            house.log.write("reloaded", "auction.json reloaded");
            return null;
        } catch (IOException | RuntimeException e) {
            return "auction.json was not reloaded, the old settings stay in use: " + e.getMessage();
        }
    }

    // Timers

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        AuctionHouse house = running;
        if (house != null) house.tick();
    }

    private void tick() {
        ticks++;
        if (ticks % 20 == 0) expireDue();
        if (ticks % 1200 == 0) settleOldClaims();
    }

    /** At most a few per second, so a pile of lots ending together never stalls a tick on a slow database. */
    private void expireDue() {
        Currency currency = currency();
        int done = 0;
        for (Lot lot : market.due()) {
            if (done++ >= 20) return;
            if (market.expire(lot) instanceof Market.Change.Done d) {
                log.write("expired", AuctionLog.describe(lot, currency) + ", back to " + AuctionLog.who(lot.sellerName(), lot.seller()), lot.seller());
                AuctionApiEvents.after(new AuctionEvent.Expired(AuctionApiEvents.view(d.after(), stack(d.after()))));
            }
        }
    }

    /** Reads the store again for what other servers changed. */
    private void refresh() {
        if (running != this) return;
        long since = market.generation();
        timer.execute(() -> {
            try {
                List<Lot> fresh = store.loadAll();
                server.execute(() -> {
                    if (running != this) return;
                    market.merge(fresh, since);
                    Set<Long> ids = new HashSet<>();
                    for (Lot lot : fresh) ids.add(lot.id());
                    for (Lot lot : market.all()) ids.add(lot.id());
                    stacks.keySet().retainAll(ids);
                });
            } catch (IOException e) {
                LOGGER.warn("Could not read the auction lots of other servers, will try again: {}", e.getMessage());
            }
        });
    }

    /**
     * Settles claims that are old enough from the bank's ledger: a buyer whose payment is there
     * gets the lot in their box, otherwise it goes back on sale. This is how a purchase cut off by
     * a crash or an unanswered database is finished, on whichever server sees it first.
     */
    void settleOldClaims() {
        Economy economy = Economy.get();
        if (settling || economy == null) return;
        Instant cutoff = market.now().minus(SETTLE_AFTER);
        List<Lot> old = market.claimedBefore(cutoff);
        if (old.isEmpty()) return;
        long afterSeq = Trades.oldestAfterSeq(old);
        settling = true;
        economy.read(() -> Trades.paidClaims(economy::transactionsNewestFirst, afterSeq), paid -> {
            settling = false;
            if (running != this) return;
            for (Lot lot : old) {
                Trades.PaidClaim claim = paid.get(lot.claim().token());
                Market.Change change = market.settle(lot, claim != null);
                if (change instanceof Market.Change.Done d) {
                    boolean wasPaid = d.after().state() == Lot.State.WAITING && "bought".equals(d.after().why());
                    // The one report of a sale that could not be saved when it was paid; Done means this server saved the settling.
                    if (wasPaid) {
                        AuctionApiEvents.sold(d.after(), stack(d.after()), lot.claim().buyer(), lot.claim().buyerName(), claim.tax(),
                            claim.transaction(), ItemState.IN_BOX);
                    }
                    log.write(wasPaid ? "sold" : "returned", AuctionLog.describe(lot, economy.currency()) + (wasPaid
                            ? ": the payment of " + AuctionLog.who(lot.claim().buyerName(), lot.claim().buyer()) + " is in the bank ledger, the item waits in their box"
                            : ": no payment of " + AuctionLog.who(lot.claim().buyerName(), lot.claim().buyer()) + " in the bank ledger, the lot is "
                                + (d.after().state() == Lot.State.ACTIVE ? "back on sale" : "in the seller's box")),
                        lot.seller(), lot.claim().buyer());
                }
            }
        }, e -> settling = false);
    }

    // What players do. All on the server thread.

    /** {@code /ah sell <price>}: lists the whole stack in the main hand. */
    public void sell(ServerPlayer seller, double typedPrice) {
        Economy economy = economyOrTell(seller);
        if (economy == null) return;
        Currency currency = economy.currency();
        ItemStack held = seller.getMainHandItem();
        if (held.isEmpty()) {
            seller.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.sell.need_item"));
            return;
        }
        OptionalLong price = Amounts.positive(typedPrice, currency);
        if (price.isEmpty()) {
            seller.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.sell.invalid_price"));
            return;
        }
        AuctionSettings s = settings;
        var problem = market.checkListing(seller.getUUID(), price.getAsLong(), s.minimumPrice(currency), s.maximumPrice(currency), s.maxItemsPerPlayer());
        if (problem.isPresent()) {
            switch (problem.get()) {
                case TOO_MANY_LISTINGS -> seller.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.sell.max_listings", s.maxItemsPerPlayer()));
                case PRICE_TOO_LOW, PRICE_TOO_HIGH -> seller.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.sell.price_range",
                    currency.format(s.minimumPrice(currency)), currency.format(s.maximumPrice(currency))));
            }
            return;
        }
        String item;
        try {
            item = Goods.encode(held, server.registryAccess());
        } catch (RuntimeException e) {
            LOGGER.warn("Could not save the item {} of {} for the auction house", held, seller.getGameProfile().getName(), e);
            seller.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.sell.unsellable"));
            return;
        }
        Instant now = market.now();
        String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        AuctionLotView proposed = new AuctionLotView(0, seller.getUUID(), seller.getGameProfile().getName(), held, itemId, held.getCount(),
            currency.toAmount(price.getAsLong()), currency.id(), now, now.plusSeconds(s.auctionSecondsDuration()));
        if (!AuctionApiEvents.allowed(seller, new AuctionEvent.Listing(proposed, seller))) return;
        long fee = s.listingFee(price.getAsLong(), currency);
        String by = seller.getUUID().toString();
        String name = held.getHoverName().getString();
        PaymentResult.Completed feePaid = null;
        if (fee > 0) {
            PaymentResult paid = economy.charge(seller.getUUID(), fee, "auction.list", by, "Listing fee for " + held.getCount() + "x " + name);
            if (!(paid instanceof PaymentResult.Completed done)) {
                tellNotPaid(seller, economy, paid, "commands.neoessentials.ah.sell.fee_unaffordable", currency.format(fee));
                return;
            }
            feePaid = done;
        }
        Lot lot;
        try {
            lot = market.list(Lot.listing(seller.getUUID(), seller.getGameProfile().getName(), item,
                itemId, held.getCount(), name, currency.id(), price.getAsLong(), now, now.plusSeconds(s.auctionSecondsDuration())));
        } catch (IOException e) {
            LOGGER.error("Could not save a new auction listing of {}", seller.getGameProfile().getName(), e);
            log.write("problem", "A listing of " + held.getCount() + "x " + name + " by " + AuctionLog.who(seller.getGameProfile().getName(), seller.getUUID())
                + " could not be saved (" + e.getMessage() + "), the item stayed with the player"
                + (e instanceof LotStore.InDoubt ? ". The database did not answer: if the listing shows up anyway, cancel it by hand" : ""), seller.getUUID());
            if (feePaid != null) refundFee(economy, seller, feePaid, fee, name);
            seller.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.sell.failed"));
            return;
        }
        // The lot is saved; now the item leaves the hand, and the player's file is saved with it.
        ItemStack listed = held.copy();
        seller.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        Goods.save(seller);
        AuctionApiEvents.after(new AuctionEvent.Listed(AuctionApiEvents.view(lot, listed)));
        log.write("listed", AuctionLog.describe(lot, currency) + " by " + AuctionLog.who(lot.sellerName(), lot.seller())
            + ", ends " + lot.ends() + (fee > 0 ? ", listing fee " + currency.format(fee) : ""), lot.seller());
        seller.sendSystemMessage(MessageUtil.success("commands.neoessentials.ah.sell.success", name, currency.format(lot.price()), lot.id()));
        if (fee > 0) seller.sendSystemMessage(MessageUtil.info("commands.neoessentials.ah.sell.fee_charged", currency.format(fee)));
    }

    /** Pays the fee back as an undo of its charge, which other mods can't cancel. One the bank refuses is written down as owed. */
    private void refundFee(Economy economy, ServerPlayer seller, PaymentResult.Completed feePaid, long fee, String name) {
        PaymentResult back = economy.refund(feePaid.transaction(), "auction.list_refund", "server", "Listing of " + name + " could not be saved");
        if (!back.ok()) {
            Economy.adminNotice("Auction listing fee of " + economy.format(fee) + " (transaction #" + feePaid.transaction().seq() + ") owed to "
                + seller.getGameProfile().getName() + " (" + seller.getUUID() + "): the listing could not be saved and the refund was refused: " + back);
        }
    }

    /** Buys a lot for the player, from the menu. */
    public void buy(ServerPlayer buyer, long id) {
        Economy economy = economyOrTell(buyer);
        if (economy == null) return;
        Currency currency = economy.currency();
        Lot seen = market.lot(id).orElse(null);
        if (seen == null || !seen.onSaleAt(market.now())) {
            buyer.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.gui.no_longer_available"));
            return;
        }
        ItemStack stack = stack(seen);
        if (stack.isEmpty()) {
            buyer.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.gui.unknown_item", seen.itemId()));
            return;
        }
        if (economy.balance(buyer.getUUID()).orElse(0) < seen.price()) {
            buyer.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.gui.not_enough_money"));
            return;
        }
        if (!AuctionApiEvents.allowed(buyer, new AuctionEvent.Buying(AuctionApiEvents.view(seen, stack), buyer))) return;
        // A seller who has no account yet (such as an imported lot) gets one as part of the payment, not before it.
        Trades.Purchase p = Trades.buy(market, id, buyer.getUUID(), buyer.getGameProfile().getName(), currency, settings,
            economy.lastTransaction(), payment -> economy.pay(payment, true), lot -> Goods.fits(buyer.getInventory(), stack));
        Lot lot = p.lot() != null ? p.lot() : seen;
        String what = AuctionLog.describe(lot, currency);
        String buyerText = AuctionLog.who(buyer.getGameProfile().getName(), buyer.getUUID());
        String sellerText = AuctionLog.who(lot.sellerName(), lot.seller());
        long seq = p.payment() instanceof PaymentResult.Completed c ? c.transaction().seq() : 0;
        String tx = seq > 0 ? ", transaction #" + seq : "";
        String tax = p.tax() > 0 ? ", tax " + currency.format(p.tax()) : "";
        switch (p.outcome()) {
            case REFUSED -> buyer.sendSystemMessage(MessageUtil.error(p.why() == Market.Why.OWN_LISTING
                ? "commands.neoessentials.ah.gui.own_listing" : "commands.neoessentials.ah.gui.no_longer_available"));
            case WRONG_CURRENCY -> buyer.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.gui.wrong_currency"));
            case CLAIM_FAILED -> {
                log.write("problem", what + ": could not reserve it for " + buyerText + ", nothing was paid", lot.seller(), buyer.getUUID());
                buyer.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.gui.purchase_failed"));
            }
            case NOT_PAID -> tellNotPaid(buyer, economy, p.payment(), "commands.neoessentials.ah.gui.not_enough_money");
            case UNCONFIRMED -> {
                long unconfirmed = ((PaymentResult.Unconfirmed) p.payment()).transaction().seq();
                log.write("problem", what + ": the bank could not confirm the payment of " + buyerText + " (transaction #" + unconfirmed
                    + "). The lot stays reserved and is settled from the ledger within " + SETTLE_AFTER.toMinutes() + " minutes", lot.seller(), buyer.getUUID());
                buyer.sendSystemMessage(MessageUtil.warning("commands.neoessentials.ah.gui.purchase_unconfirmed", unconfirmed));
            }
            case PAID_DELIVER -> {
                Goods.give(buyer, stack);
                stacks.remove(lot.id());
                log.write("sold", what + ": " + sellerText + " to " + buyerText + tax + tx + ", handed over", lot.seller(), buyer.getUUID());
                buyer.sendSystemMessage(MessageUtil.component("commands.neoessentials.ah.gui.purchased", stack.getHoverName().getString(), currency.format(lot.price())));
                tellSeller(lot, buyer, currency, p.tax());
                reportSold(lot, stack, buyer, p.tax(), seq, ItemState.HANDED_OVER);
            }
            case PAID_TO_BOX -> {
                log.write("sold", what + ": " + sellerText + " to " + buyerText + tax + tx + ", the buyer's inventory was full so it waits in their box",
                    lot.seller(), buyer.getUUID());
                buyer.sendSystemMessage(MessageUtil.component("commands.neoessentials.ah.gui.purchased", stack.getHoverName().getString(), currency.format(lot.price())));
                buyer.sendSystemMessage(MessageUtil.warning("commands.neoessentials.ah.gui.waiting_in_box"));
                tellSeller(lot, buyer, currency, p.tax());
                reportSold(lot, stack, buyer, p.tax(), seq, ItemState.IN_BOX);
            }
            case PAID_UNSETTLED -> {
                log.write("problem", what + ": " + buyerText + " paid" + tx + " but the sale could not be saved. The item reaches the buyer's box"
                    + " by itself, at the latest when the claim is settled from the ledger " + SETTLE_AFTER.toMinutes() + " minutes from now",
                    lot.seller(), buyer.getUUID());
                buyer.sendSystemMessage(MessageUtil.warning("commands.neoessentials.ah.gui.paid_unsettled"));
                // Not reported yet: settleOldClaims reports it once, on whichever server saves the settling.
            }
            case PAID_HANDOUT_UNKNOWN -> {
                log.write("problem", what + ": " + sellerText + " to " + buyerText + tax + tx + ", recorded in the buyer's box, but the database did not"
                    + " answer when it was taken out, so nothing was handed over. If it is not in the buyer's box (/ah expired) after a restart,"
                    + " the database saved the hand-out: give the item by hand", lot.seller(), buyer.getUUID());
                buyer.sendSystemMessage(MessageUtil.component("commands.neoessentials.ah.gui.purchased", stack.getHoverName().getString(), currency.format(lot.price())));
                buyer.sendSystemMessage(MessageUtil.warning("commands.neoessentials.ah.gui.waiting_in_box"));
                tellSeller(lot, buyer, currency, p.tax());
                reportSold(lot, stack, buyer, p.tax(), seq, ItemState.IN_BOX);
            }
        }
    }

    private void reportSold(Lot lot, ItemStack stack, ServerPlayer buyer, long tax, long seq, ItemState state) {
        AuctionApiEvents.sold(lot, stack, buyer.getUUID(), buyer.getGameProfile().getName(), tax, seq, state);
    }

    private void tellSeller(Lot lot, ServerPlayer buyer, Currency currency, long tax) {
        ServerPlayer seller = server.getPlayerList().getPlayer(lot.seller());
        if (seller != null) {
            seller.sendSystemMessage(MessageUtil.success("commands.neoessentials.ah.sold_notice", lot.count() + "x " + lot.itemName(),
                buyer.getGameProfile().getName(), currency.format(lot.price() - tax)));
        }
    }

    /** The seller takes a listing back. */
    public void cancel(ServerPlayer seller, long id) {
        Lot seen = market.lot(id).orElse(null);
        ItemStack stack = seen == null ? ItemStack.EMPTY : stack(seen);
        boolean deliver = !stack.isEmpty() && Goods.fits(seller.getInventory(), stack);
        // Other mods only get a say about a cancel that can happen: the seller's own lot, for sale.
        if (seen != null && seen.seller().equals(seller.getUUID()) && seen.state() == Lot.State.ACTIVE
            && !AuctionApiEvents.allowed(seller, new AuctionEvent.Cancelling(AuctionApiEvents.view(seen, stack), seller, !deliver))) return;
        Market.Change change = market.cancel(id, seller.getUUID(), deliver);
        if (!(change instanceof Market.Change.Done done)) {
            failed(seller, change, "cancel", seen, "commands.neoessentials.ah.gui.cancel_failed");
            return;
        }
        Lot lot = done.after();
        if (deliver) {
            Goods.give(seller, stack);
            stacks.remove(lot.id());
        }
        log.write("cancelled", AuctionLog.describe(lot, currency()) + " by " + AuctionLog.who(lot.sellerName(), lot.seller())
            + (deliver ? ", handed back" : ", the inventory was full so it waits in their box"), lot.seller());
        AuctionApiEvents.after(new AuctionEvent.Cancelled(AuctionApiEvents.view(lot, stack), !deliver));
        seller.sendSystemMessage(MessageUtil.component("commands.neoessentials.ah.gui.listing_cancelled"));
        if (!deliver) seller.sendSystemMessage(MessageUtil.warning("commands.neoessentials.ah.gui.waiting_in_box"));
    }

    /** Takes a lot out of the player's collection box. */
    public void collect(ServerPlayer player, long id) {
        Lot seen = market.lot(id).orElse(null);
        if (seen == null || seen.state() != Lot.State.WAITING || !seen.holder().equals(player.getUUID())) {
            player.sendSystemMessage(MessageUtil.component("commands.neoessentials.ah.gui.collect_failed"));
            return;
        }
        ItemStack stack = stack(seen);
        if (stack.isEmpty()) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.gui.unknown_item", seen.itemId()));
            return;
        }
        if (!Goods.fits(player.getInventory(), stack)) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.gui.inventory_full"));
            return;
        }
        Market.Change change = market.collect(id, player.getUUID());
        if (!(change instanceof Market.Change.Done done)) {
            failed(player, change, "collect", seen, "commands.neoessentials.ah.gui.collect_failed");
            return;
        }
        Goods.give(player, stack);
        stacks.remove(id);
        log.write("collected", AuctionLog.describe(done.after(), currency()) + " (" + seen.why() + ") by "
            + AuctionLog.who(player.getGameProfile().getName(), player.getUUID()), player.getUUID(), seen.seller());
        player.sendSystemMessage(MessageUtil.component("commands.neoessentials.ah.gui.item_collected"));
    }

    private void failed(ServerPlayer player, Market.Change change, String what, Lot lot, String key) {
        if (change instanceof Market.Change.Failed f) {
            LOGGER.error("Could not save the {} of auction lot {}", what, lot == null ? "?" : lot.id(), f.error());
            log.write("problem", "Could not save the " + what + " of " + (lot == null ? "a lot" : AuctionLog.describe(lot, currency())) + " for "
                + AuctionLog.who(player.getGameProfile().getName(), player.getUUID()) + ": " + f.error().getMessage()
                + (f.maybe() ? ". The database did not answer; nothing was handed over. If the lot is gone after a restart, give the item back by hand" : ""),
                player.getUUID());
        }
        player.sendSystemMessage(MessageUtil.component(key));
    }

    // Helpers for commands and menus

    /** The economy, or null after telling the player why it is off. */
    private static Economy economyOrTell(ServerPlayer player) {
        Economy economy = Economy.get();
        if (economy == null) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.eco.disabled"));
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.economy.off_reason", Economy.offReason()));
        }
        return economy;
    }

    private static void tellNotPaid(ServerPlayer player, Economy economy, PaymentResult result, String insufficientKey, Object... args) {
        if (result instanceof PaymentResult.Unconfirmed u) {
            player.sendSystemMessage(MessageUtil.warning("commands.neoessentials.economy.unconfirmed", u.transaction().seq()));
            return;
        }
        if (!(result instanceof PaymentResult.Rejected r)) return;
        String who = r.account() == null ? "" : economy.name(r.account());
        switch (r.why()) {
            case INSUFFICIENT_FUNDS -> player.sendSystemMessage(MessageUtil.error(insufficientKey, args));
            case ABOVE_MAXIMUM -> player.sendSystemMessage(MessageUtil.error("commands.neoessentials.economy.above_maximum", who));
            case NO_ACCOUNT -> player.sendSystemMessage(MessageUtil.error("commands.neoessentials.economy.no_account", who));
            case CANCELLED -> player.sendSystemMessage(MessageUtil.error("commands.neoessentials.economy.cancelled"));
            case STORAGE_FAILED -> player.sendSystemMessage(MessageUtil.error("commands.neoessentials.economy.storage_failed"));
            default -> player.sendSystemMessage(MessageUtil.error("commands.neoessentials.economy.refused", r.why().name().toLowerCase().replace('_', ' ')));
        }
    }

    private static Currency currency() {
        Economy economy = Economy.get();
        return economy == null ? null : economy.currency();
    }

    /** A copy of the lot's item, or empty if it can't be read any more. */
    public ItemStack stack(Lot lot) {
        ItemStack stack = stacks.computeIfAbsent(lot.id(), id -> Goods.decode(lot.item(), server.registryAccess()).orElse(ItemStack.EMPTY));
        return stack.copy();
    }

    /** What a menu shows for a lot: the item, or a barrier naming an item that can't be read. */
    public ItemStack icon(Lot lot) {
        ItemStack stack = stack(lot);
        if (!stack.isEmpty()) return stack;
        ItemStack unknown = new ItemStack(Items.BARRIER);
        unknown.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal(lot.count() + "x " + lot.itemName()
            + " (" + lot.itemId() + ")").withStyle(ChatFormatting.RED));
        return unknown;
    }

    /** The price as the bank shows money, or in units while the economy is off. */
    public static String price(Lot lot) {
        Currency currency = currency();
        return currency != null && currency.id().equals(lot.currency()) ? currency.format(lot.price()) : lot.price() + " " + lot.currency();
    }

    /** Time until the listing ends, like {@code 6d 23h}. */
    public String timeLeft(Lot lot) {
        long seconds = Math.max(0, Duration.between(market.now(), lot.ends()).getSeconds());
        if (seconds <= 0) return "Expired";
        long days = seconds / 86400, hours = seconds % 86400 / 3600, minutes = seconds % 3600 / 60;
        if (days > 0) return days + "d " + hours + "h";
        if (hours > 0) return hours + "h " + minutes + "m";
        if (minutes > 0) return minutes + "m " + seconds % 60 + "s";
        return seconds + "s";
    }
}
