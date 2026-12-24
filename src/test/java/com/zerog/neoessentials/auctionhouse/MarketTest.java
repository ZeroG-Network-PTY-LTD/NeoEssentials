package com.zerog.neoessentials.auctionhouse;

import com.zerog.neoessentials.auctionhouse.Market.Change;
import com.zerog.neoessentials.auctionhouse.Market.Why;
import com.zerog.neoessentials.auctionhouse.Trades.Outcome;
import com.zerog.neoessentials.auctionhouse.Trades.Purchase;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.AccountRules;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.FileLedger;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.Transaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Listing, buying, cancelling, expiry and collecting, with a real bank and the file store. */
class MarketTest {
    static final Currency COINS = new Currency("coins", "$", 2);
    static final UUID ALICE = new UUID(0, 1), BOB = new UUID(0, 2), CAROL = new UUID(0, 3);
    static final String DIAMONDS = "{\"id\":\"minecraft:diamond\",\"count\":16}";

    /** A clock the test moves by hand. */
    static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-12-17T12:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
        void pass(Duration d) { now = now.plus(d); }
    }

    @TempDir Path dir;
    final TestClock clock = new TestClock();
    Bank bank;
    FileLotStore store;
    Market market;
    AuctionSettings settings = AuctionSettings.defaults();

    @BeforeEach void open() throws IOException {
        bank = new Bank(new FileLedger(dir.resolve("ledger")), AccountRules.between(0, 1_000_000_000), List.of(COINS), clock);
        assertTrue(bank.openAccount(AccountId.player(ALICE), COINS, 0, "test").ok());
        assertTrue(bank.openAccount(AccountId.player(BOB), COINS, 100_000, "test").ok());
        assertTrue(bank.openAccount(AccountId.player(CAROL), COINS, 1_000, "test").ok());
        reopen();
    }

    void reopen() throws IOException {
        if (store != null) store.close();
        store = new FileLotStore(dir.resolve("lots"));
        market = new Market(store, clock);
    }

    @AfterEach void close() throws IOException {
        store.close();
        bank.close();
    }

    Lot list(UUID seller, long price) throws IOException {
        return market.list(Lot.listing(seller, "seller", DIAMONDS, "minecraft:diamond", 16, "Diamond", "coins", price,
            clock.instant(), clock.instant().plus(Duration.ofDays(7))));
    }

    Purchase buy(long id, UUID buyer, boolean fits) {
        return Trades.buy(market, id, buyer, "buyer", COINS, settings, bank.lastSeq(), bank::pay, lot -> fits);
    }

    long balance(UUID player) { return bank.balance(AccountId.player(player), COINS).orElseThrow(); }

    int transactions(String reason) throws IOException {
        int[] n = {0};
        bank.transactionsNewestFirst(tx -> {
            if (tx.reason().equals(reason)) n[0]++;
            return true;
        });
        return n[0];
    }

    @Test void listingsAreSavedAndGetNewIds() throws IOException {
        Lot first = list(ALICE, 500);
        Lot second = list(ALICE, 700);
        assertEquals(1, first.id());
        assertEquals(2, second.id());
        assertEquals(1, first.version());
        reopen();
        assertEquals(List.of(first, second), market.forSale());
        assertEquals(DIAMONDS.replace(" ", ""), market.lot(1).orElseThrow().item());
    }

    @Test void aPurchaseIsOnePaymentWithTheTaxAndHandsTheItemOverOnce() throws IOException {
        settings = new AuctionSettings(1, 10, 604_800, 50, new BigDecimal("0.01"), new BigDecimal("1000000"), BigDecimal.ZERO, 0, 5);
        Lot lot = list(ALICE, 10_000);
        Purchase p = buy(lot.id(), BOB, true);
        assertEquals(Outcome.PAID_DELIVER, p.outcome());
        assertEquals(500, p.tax());
        Transaction tx = ((PaymentResult.Completed) p.payment()).transaction();
        assertEquals("auction.buy", tx.reason());
        assertEquals(BOB.toString(), tx.by());
        assertEquals(90_000, balance(BOB));
        assertEquals(9_500, balance(ALICE));
        assertEquals(500, bank.balance(AccountId.TAX, COINS).orElseThrow());
        assertEquals(1, transactions("auction.buy"));
        assertTrue(market.lot(lot.id()).isEmpty(), "handed out");
        // A second click, or a second buyer, finds nothing to buy.
        assertEquals(Outcome.REFUSED, buy(lot.id(), BOB, true).outcome());
        assertEquals(Outcome.REFUSED, buy(lot.id(), CAROL, true).outcome());
        assertEquals(90_000, balance(BOB));
        assertEquals(1, transactions("auction.buy"));
        reopen();
        assertTrue(market.all().isEmpty(), "still handed out after a restart");
    }

    @Test void aFullInventoryPutsThePurchaseInTheBuyersBox() throws IOException {
        Lot lot = list(ALICE, 2_000);
        assertEquals(Outcome.PAID_TO_BOX, buy(lot.id(), BOB, false).outcome());
        List<Lot> box = market.waitingFor(BOB);
        assertEquals(1, box.size());
        assertEquals("bought", box.get(0).why());
        assertEquals(BOB, box.get(0).claim().buyer(), "the record keeps the buyer");
        assertTrue(market.forSale().isEmpty());
        assertEquals(new Change.Refused(Why.NOT_YOURS), market.collect(lot.id(), ALICE));
        assertInstanceOf(Change.Done.class, market.collect(lot.id(), BOB));
        assertEquals(new Change.Refused(Why.NOT_FOUND), market.collect(lot.id(), BOB), "collected once");
        reopen();
        assertTrue(market.waitingFor(BOB).isEmpty());
    }

    @Test void aRefusedPaymentPutsTheLotBackOnSale() throws IOException {
        Lot lot = list(ALICE, 5_000);
        Purchase p = buy(lot.id(), CAROL, true);
        assertEquals(Outcome.NOT_PAID, p.outcome());
        assertEquals(PaymentResult.Reason.INSUFFICIENT_FUNDS, ((PaymentResult.Rejected) p.payment()).why());
        assertEquals(Lot.State.ACTIVE, market.lot(lot.id()).orElseThrow().state());
        assertNull(market.lot(lot.id()).orElseThrow().claim());
        assertEquals(1_000, balance(CAROL));
        assertEquals(0, transactions("auction.buy"));
        assertEquals(Outcome.PAID_DELIVER, buy(lot.id(), BOB, true).outcome());
    }

    @Test void nobodyBuysTheirOwnListing() throws IOException {
        Lot lot = list(ALICE, 100);
        Purchase p = buy(lot.id(), ALICE, true);
        assertEquals(Outcome.REFUSED, p.outcome());
        assertEquals(Why.OWN_LISTING, p.why());
        assertEquals(Lot.State.ACTIVE, market.lot(lot.id()).orElseThrow().state());
    }

    @Test void aLotInAnotherCurrencyIsNotSoldForTheMainOne() throws IOException {
        Lot lot = market.list(Lot.listing(ALICE, "a", DIAMONDS, "minecraft:diamond", 16, "Diamond", "gems", 5, clock.instant(),
            clock.instant().plusSeconds(60)));
        assertEquals(Outcome.WRONG_CURRENCY, buy(lot.id(), BOB, true).outcome());
        assertEquals(Lot.State.ACTIVE, market.lot(lot.id()).orElseThrow().state());
    }

    @Test void listingsExpireIntoTheSellersBoxAndCantBeBoughtAfterTheirEnd() throws IOException {
        Lot lot = list(ALICE, 100);
        clock.pass(Duration.ofDays(7));
        assertTrue(market.forSale().isEmpty());
        assertEquals(Outcome.REFUSED, buy(lot.id(), BOB, true).outcome());
        assertEquals(List.of(lot), market.due());
        assertInstanceOf(Change.Done.class, market.expire(lot));
        assertEquals(new Change.Refused(Why.CHANGED), market.expire(lot), "expired once");
        Lot waiting = market.waitingFor(ALICE).get(0);
        assertEquals("expired", waiting.why());
        assertTrue(market.due().isEmpty());
        assertEquals(100_000, balance(BOB));
    }

    @Test void aPaymentRefusedAfterTheEndSendsTheLotToTheSeller() throws IOException {
        Lot lot = list(ALICE, 500_000);
        Change claim = market.claim(lot.id(), BOB, "bob", UUID.randomUUID().toString(), 0);
        Lot claimed = ((Change.Done) claim).after();
        clock.pass(Duration.ofDays(8));
        assertTrue(market.due().isEmpty(), "a lot being bought does not expire under the buyer");
        Change back = market.release(claimed);
        Lot after = ((Change.Done) back).after();
        assertEquals(Lot.State.WAITING, after.state());
        assertEquals(ALICE, after.holder());
        assertNull(after.claim());
    }

    @Test void cancellingHandsBackOnlyToTheSellerAndNotWhileBeingBought() throws IOException {
        Lot lot = list(ALICE, 100);
        assertEquals(new Change.Refused(Why.NOT_YOURS), market.cancel(lot.id(), BOB, true));
        market.claim(lot.id(), BOB, "bob", UUID.randomUUID().toString(), 0);
        assertEquals(new Change.Refused(Why.NOT_FOR_SALE), market.cancel(lot.id(), ALICE, true));
        Lot other = list(ALICE, 100);
        assertInstanceOf(Change.Done.class, market.cancel(other.id(), ALICE, false));
        assertEquals("cancelled", market.waitingFor(ALICE).get(0).why());
        Lot third = list(ALICE, 100);
        assertInstanceOf(Change.Done.class, market.cancel(third.id(), ALICE, true));
        assertTrue(market.lot(third.id()).isEmpty());
        assertEquals(new Change.Refused(Why.NOT_FOUND), market.cancel(third.id(), ALICE, true), "cancelled once");
    }

    @Test void limitsOnPriceAndListings() throws IOException {
        assertEquals(Market.Problem.PRICE_TOO_LOW, market.checkListing(ALICE, 0, 1, 1000, 2).orElseThrow());
        assertEquals(Market.Problem.PRICE_TOO_HIGH, market.checkListing(ALICE, 1001, 1, 1000, 2).orElseThrow());
        list(ALICE, 10);
        Lot second = list(ALICE, 10);
        assertEquals(Market.Problem.TOO_MANY_LISTINGS, market.checkListing(ALICE, 10, 1, 1000, 2).orElseThrow());
        assertTrue(market.checkListing(BOB, 10, 1, 1000, 2).isEmpty());
        market.claim(second.id(), BOB, "bob", UUID.randomUUID().toString(), 0);
        assertEquals(2, market.listedBy(ALICE), "a lot being bought still counts");
        market.cancel(1, ALICE, false);
        assertTrue(market.checkListing(ALICE, 10, 1, 1000, 2).isEmpty(), "a lot in the box does not count");
    }

    // A crash, or a database that stops answering, between paying and recording the sale.

    static final class Crash extends RuntimeException {}

    @Test void aCrashAfterThePaymentIsSettledFromTheLedgerIntoTheBuyersBox() throws IOException {
        Lot lot = list(ALICE, 3_000);
        assertThrows(Crash.class, () -> Trades.buy(market, lot.id(), BOB, "bob", COINS, settings, bank.lastSeq(), p -> {
            bank.pay(p);
            throw new Crash();
        }, l -> true));
        reopen();
        Lot claimed = market.lot(lot.id()).orElseThrow();
        assertEquals(Lot.State.BUYING, claimed.state());
        assertEquals(Outcome.REFUSED, buy(lot.id(), CAROL, true).outcome(), "nobody else can buy it meanwhile");
        assertEquals(new Change.Refused(Why.NOT_FOR_SALE), market.cancel(lot.id(), ALICE, true), "nor can the seller take it back");

        clock.pass(Duration.ofMinutes(11));
        List<Lot> old = market.claimedBefore(clock.instant().minus(Duration.ofMinutes(10)));
        assertEquals(1, old.size());
        Set<String> paid = Trades.paidTokens(bank::transactionsNewestFirst, claimed.claim().afterSeq());
        assertEquals(Set.of(claimed.claim().token()), paid);
        Trades.settle(market, old, paid);
        Lot settled = market.waitingFor(BOB).get(0);
        assertEquals("bought", settled.why());
        assertEquals(97_000, balance(BOB));
        assertEquals(3_000, balance(ALICE));
        assertEquals(1, transactions("auction.buy"));
        // Settling again, as another server might, changes nothing.
        assertEquals(List.of(new Change.Refused(Why.CHANGED)), Trades.settle(market, old, paid));
    }

    @Test void aCrashBeforeThePaymentPutsTheLotBackOnSale() throws IOException {
        Lot lot = list(ALICE, 3_000);
        assertThrows(Crash.class, () -> Trades.buy(market, lot.id(), BOB, "bob", COINS, settings, bank.lastSeq(), p -> { throw new Crash(); }, l -> true));
        reopen();
        Lot claimed = market.lot(lot.id()).orElseThrow();
        clock.pass(Duration.ofMinutes(11));
        Set<String> paid = Trades.paidTokens(bank::transactionsNewestFirst, claimed.claim().afterSeq());
        assertTrue(paid.isEmpty());
        Trades.settle(market, List.of(claimed), paid);
        assertEquals(Lot.State.ACTIVE, market.lot(lot.id()).orElseThrow().state());
        assertEquals(100_000, balance(BOB));
        assertEquals(Outcome.PAID_DELIVER, buy(lot.id(), BOB, true).outcome());
        assertEquals(97_000, balance(BOB));
    }

    @Test void anUnconfirmedPaymentKeepsTheLotReserved() throws IOException {
        Lot lot = list(ALICE, 3_000);
        Transaction pending = new Transaction(99, clock.instant(), "auction.buy", BOB.toString(), "", 0, List.of());
        Purchase p = Trades.buy(market, lot.id(), BOB, "bob", COINS, settings, bank.lastSeq(), x -> new PaymentResult.Unconfirmed(pending), l -> true);
        assertEquals(Outcome.UNCONFIRMED, p.outcome());
        assertEquals(Lot.State.BUYING, market.lot(lot.id()).orElseThrow().state());
        assertEquals(Outcome.REFUSED, buy(lot.id(), CAROL, true).outcome());
    }

    @Test void onlyTheStartOfTheNoteCountsAsAToken() {
        String token = UUID.randomUUID().toString();
        Transaction real = new Transaction(1, Instant.EPOCH, "auction.buy", "x", "[claim " + token + "] Auction #1: 1x Stick", 0, List.of());
        Transaction faked = new Transaction(2, Instant.EPOCH, "auction.buy", "x", "Auction #2: 1x [claim " + token + "]", 0, List.of());
        Transaction otherReason = new Transaction(3, Instant.EPOCH, "pay", "x", "[claim " + token + "]", 0, List.of());
        assertEquals(token, Trades.token(real));
        assertNull(Trades.token(faked));
        assertNull(Trades.token(otherReason));
    }

    @Test void thePaymentNoteNamesTheClaimFirst() throws IOException {
        Lot lot = list(ALICE, 3_000);
        Purchase p = buy(lot.id(), BOB, true);
        Transaction tx = ((PaymentResult.Completed) p.payment()).transaction();
        assertTrue(tx.note().startsWith("[claim "), tx.note());
        assertTrue(tx.note().contains("Auction #" + lot.id() + ": 16x Diamond"), tx.note());
        assertEquals(2, tx.postings().size(), "no tax move without a tax");
    }

    // Two servers sharing one store.

    /**
     * A store held in memory that two markets share, like two servers on one MySQL database. It can
     * lose the answer to one change, as a database that stops answering while committing does.
     */
    static final class SharedStore implements LotStore {
        final java.util.Map<Long, Lot> lots = new java.util.TreeMap<>();
        long nextId = 1;
        /** The next change to this state gets no answer: {@link LotStore.InDoubt}. */
        Lot.State loseAnswerTo;
        /** Whether that change is saved all the same. */
        boolean savedAnyway;
        @Override public synchronized List<Lot> loadAll() { return new ArrayList<>(lots.values().stream().filter(l -> l.state() != Lot.State.DONE).toList()); }
        @Override public synchronized Lot add(Lot lot) { Lot s = lot.withId(nextId++).withVersion(1); lots.put(s.id(), s); return s; }
        @Override public synchronized java.util.Optional<Lot> change(Lot current, Lot next) throws IOException {
            Lot stored = lots.get(current.id());
            if (stored == null || stored.version() != current.version()) return java.util.Optional.empty();
            Lot changed = next.withVersion(current.version() + 1);
            boolean lost = next.state() == loseAnswerTo;
            if (lost) loseAnswerTo = null;
            if (!lost || savedAnyway) lots.put(changed.id(), changed);
            if (lost) throw new LotStore.InDoubt("the database stopped answering", null);
            return java.util.Optional.of(changed);
        }
        @Override public boolean importOnce(String marker, List<Lot> l) { return false; }
        @Override public boolean shared() { return true; }
        @Override public void close() {}
    }

    @Test void twoServersCantBothSellTheSameLot() throws IOException {
        SharedStore shared = new SharedStore();
        Market one = new Market(shared, clock), two = new Market(shared, clock);
        Lot lot = one.list(Lot.listing(ALICE, "a", DIAMONDS, "minecraft:diamond", 16, "Diamond", "coins", 1_000, clock.instant(), clock.instant().plusSeconds(600)));
        two.merge(shared.loadAll(), two.generation());
        assertEquals(1, two.forSale().size());
        Purchase first = Trades.buy(one, lot.id(), BOB, "bob", COINS, settings, bank.lastSeq(), bank::pay, l -> true);
        Purchase second = Trades.buy(two, lot.id(), CAROL, "carol", COINS, settings, bank.lastSeq(), bank::pay, l -> true);
        assertEquals(Outcome.PAID_DELIVER, first.outcome());
        assertEquals(Outcome.REFUSED, second.outcome());
        assertEquals(Why.CHANGED, second.why());
        assertEquals(1_000, balance(CAROL), "the second buyer paid nothing");
        assertEquals(1, transactions("auction.buy"));
        two.merge(shared.loadAll(), two.generation());
        assertTrue(two.all().isEmpty(), "the other server learns it was sold");
    }

    @Test void manyBuyersAtOnceOnManyServersBuyItOnce() throws Exception {
        SharedStore shared = new SharedStore();
        Market seller = new Market(shared, clock);
        Lot lot = seller.list(Lot.listing(ALICE, "a", DIAMONDS, "minecraft:diamond", 16, "Diamond", "coins", 100, clock.instant(), clock.instant().plusSeconds(600)));
        List<UUID> buyers = new ArrayList<>();
        List<Market> servers = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            UUID b = new UUID(1, i);
            assertTrue(bank.openAccount(AccountId.player(b), COINS, 1_000, "test").ok());
            buyers.add(b);
            servers.add(new Market(shared, clock));
        }
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        var start = new java.util.concurrent.CountDownLatch(1);
        List<java.util.concurrent.Future<Purchase>> results = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Market m = servers.get(i);
            UUID b = buyers.get(i);
            results.add(pool.submit(() -> {
                start.await();
                return Trades.buy(m, lot.id(), b, "b", COINS, settings, bank.lastSeq(), bank::pay, l -> true);
            }));
        }
        start.countDown();
        int sold = 0;
        for (var f : results) if (f.get().outcome() == Outcome.PAID_DELIVER) sold++;
        pool.shutdown();
        assertEquals(1, sold);
        assertEquals(1, transactions("auction.buy"));
        long spent = buyers.stream().mapToLong(b -> 1_000 - balance(b)).sum();
        assertEquals(100, spent);
    }

    /** The sale is saved, but its answer is lost. The buyer paid, so the item must not be lost with it. */
    @Test void aSaleSavedWithoutAnAnswerWaitsInTheBuyersBox() throws IOException {
        SharedStore shared = new SharedStore();
        Market one = new Market(shared, clock);
        Lot lot = one.list(Lot.listing(ALICE, "a", DIAMONDS, "minecraft:diamond", 16, "Diamond", "coins", 1_000, clock.instant(), clock.instant().plusSeconds(600)));
        shared.loseAnswerTo = Lot.State.WAITING;
        shared.savedAnyway = true;
        Purchase p = Trades.buy(one, lot.id(), BOB, "bob", COINS, settings, bank.lastSeq(), bank::pay, l -> true);
        assertEquals(Outcome.PAID_UNSETTLED, p.outcome());
        assertEquals(99_000, balance(BOB));
        Lot stored = shared.lots.get(lot.id());
        assertEquals(Lot.State.WAITING, stored.state(), "in the box, where the buyer can still get it");
        assertEquals(BOB, stored.holder());
        one.merge(shared.loadAll(), one.generation());
        assertEquals(1, one.waitingFor(BOB).size());
        assertInstanceOf(Change.Done.class, one.collect(lot.id(), BOB));
        assertEquals(new Change.Refused(Why.NOT_FOUND), one.collect(lot.id(), BOB), "collected once");
    }

    @Test void aHandOutWithoutAnAnswerIsReportedAndNeverGivenTwice() throws IOException {
        for (boolean saved : new boolean[]{true, false}) {
            SharedStore shared = new SharedStore();
            Market one = new Market(shared, clock);
            Lot lot = one.list(Lot.listing(ALICE, "a", DIAMONDS, "minecraft:diamond", 16, "Diamond", "coins", 1_000, clock.instant(), clock.instant().plusSeconds(600)));
            shared.loseAnswerTo = Lot.State.DONE;
            shared.savedAnyway = saved;
            Purchase p = Trades.buy(one, lot.id(), BOB, "bob", COINS, settings, bank.lastSeq(), bank::pay, l -> true);
            assertEquals(Outcome.PAID_HANDOUT_UNKNOWN, p.outcome(), "saved: " + saved);
            one.merge(shared.loadAll(), one.generation());
            if (saved) {
                assertTrue(one.waitingFor(BOB).isEmpty(), "the database handed it out: an admin gives it, as the log says");
            } else {
                assertInstanceOf(Change.Done.class, one.collect(lot.id(), BOB), "still in the box");
            }
            assertTrue(one.waitingFor(BOB).isEmpty());
        }
        assertEquals(100_000 - 2_000, balance(BOB), "paid once per purchase");
    }

    /** Servers sharing a ledger stamp times with their own clocks, so times in the ledger can go backwards. */
    @Test void aPaymentIsFoundEvenAfterANewerTransactionWithAnOlderTime() throws IOException {
        Lot lot = list(ALICE, 3_000);
        assertThrows(Crash.class, () -> Trades.buy(market, lot.id(), BOB, "bob", COINS, settings, bank.lastSeq(), p -> {
            bank.pay(p);
            throw new Crash();
        }, l -> true));
        // Another server, its clock 25 minutes behind, makes a payment after the buyer's.
        clock.pass(Duration.ofMinutes(-25));
        assertTrue(bank.pay(com.zerog.neoessentials.bank.Payment.of("pay", "other").move(AccountId.player(CAROL), AccountId.player(ALICE), COINS, 1)).ok());
        clock.pass(Duration.ofMinutes(25));
        reopen();
        clock.pass(Duration.ofMinutes(11));
        List<Lot> old = market.claimedBefore(clock.instant().minus(Duration.ofMinutes(10)));
        assertEquals(1, old.size());
        Set<String> paid = Trades.paidTokens(bank::transactionsNewestFirst, Trades.oldestAfterSeq(old));
        assertEquals(Set.of(old.get(0).claim().token()), paid);
        Trades.settle(market, old, paid);
        assertEquals(1, market.waitingFor(BOB).size(), "the buyer paid and gets the item");
        assertTrue(market.forSale().isEmpty(), "not back on sale");
    }

    @Test void aClaimIsTimedByThisServersClock() throws IOException {
        SharedStore shared = new SharedStore();
        TestClock behind = new TestClock();
        behind.pass(Duration.ofHours(-1));
        Market slow = new Market(shared, behind), here = new Market(shared, clock);
        Lot lot = slow.list(Lot.listing(ALICE, "a", DIAMONDS, "minecraft:diamond", 16, "Diamond", "coins", 1_000, behind.instant(), behind.instant().plusSeconds(7_200)));
        assertInstanceOf(Change.Done.class, slow.claim(lot.id(), BOB, "bob", UUID.randomUUID().toString(), bank.lastSeq()));
        here.merge(shared.loadAll(), here.generation());
        assertTrue(here.claimedBefore(clock.instant().minus(Duration.ofMinutes(10))).isEmpty(),
            "the claim says it is an hour old, but this server has only just seen it");
        clock.pass(Duration.ofMinutes(11));
        assertEquals(1, here.claimedBefore(clock.instant().minus(Duration.ofMinutes(10))).size());
    }

    @Test void mergeKeepsWhatThisServerChangedAfterTheReadStarted() throws IOException {
        SharedStore shared = new SharedStore();
        Market one = new Market(shared, clock);
        Lot lot = one.list(Lot.listing(ALICE, "a", DIAMONDS, "minecraft:diamond", 16, "Diamond", "coins", 1_000, clock.instant(), clock.instant().plusSeconds(600)));
        long since = one.generation();
        List<Lot> staleRead = shared.loadAll();
        one.claim(lot.id(), BOB, "bob", UUID.randomUUID().toString(), 0);
        one.merge(staleRead, since);
        assertEquals(Lot.State.BUYING, one.lot(lot.id()).orElseThrow().state(), "the older read does not undo the claim");
        one.merge(shared.loadAll(), one.generation());
        assertEquals(Lot.State.BUYING, one.lot(lot.id()).orElseThrow().state());
    }

    // Settings

    @Test void feesAndTax() {
        AuctionSettings s = new AuctionSettings(1, 10, 60, 5, new BigDecimal("0.01"), new BigDecimal("100"), new BigDecimal("1.50"), 2, 2.5);
        assertEquals(150 + 200, s.listingFee(10_000, COINS));
        assertEquals(250, s.salesTax(10_000));
        assertEquals(1, s.salesTax(25), "rounded half up, like the pay tax");
        assertEquals(1, s.minimumPrice(COINS));
        assertEquals(10_000, s.maximumPrice(COINS));
        AuctionSettings all = new AuctionSettings(1, 10, 60, 5, new BigDecimal("0.01"), new BigDecimal("100"), BigDecimal.ZERO, 0, 100);
        assertEquals(77, all.salesTax(77));
    }

    @Test void settingsAreMadeOnceFromTheOldFileWhichIsLeftAlone() throws IOException {
        Path old = dir.resolve("config/auctionhouse.json");
        java.nio.file.Files.createDirectories(old.getParent());
        String oldText = "{\n  \"maxItemsPerPlayer\": 3,\n  \"auctionSecondsDuration\": 3600,\n  \"maxPages\": 7\n}";
        java.nio.file.Files.writeString(old, oldText);
        Path file = dir.resolve("config/neoessentials/auction.json");
        AuctionSettings s = AuctionSettings.loadOrCreate(file, old);
        assertEquals(3, s.maxItemsPerPlayer());
        assertEquals(3600, s.auctionSecondsDuration());
        assertEquals(7, s.maxPages());
        assertEquals(0, s.salesTaxPercent());
        assertEquals(oldText, java.nio.file.Files.readString(old));
        java.nio.file.Files.writeString(old, "{\"maxItemsPerPlayer\": 99}");
        assertEquals(3, AuctionSettings.loadOrCreate(file, old).maxItemsPerPlayer(), "made once, then auction.json is the one read");
        java.nio.file.Files.writeString(file, java.nio.file.Files.readString(file).replace("\"salesTaxPercent\": 0.0", "\"salesTaxPercent\": 150"));
        assertThrows(IOException.class, () -> AuctionSettings.loadOrCreate(file, old));
        java.nio.file.Files.writeString(file, "{ not json");
        assertThrows(IOException.class, () -> AuctionSettings.loadOrCreate(file, old));
    }
}
