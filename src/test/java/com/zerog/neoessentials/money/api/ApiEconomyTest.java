package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.AccountRef;
import com.zerog.neoessentials.api.economy.EconomyUnavailableException;
import com.zerog.neoessentials.api.economy.PaymentReason;
import com.zerog.neoessentials.api.economy.PaymentRequest;
import com.zerog.neoessentials.api.economy.PaymentResult;
import com.zerog.neoessentials.api.economy.Refusal;
import com.zerog.neoessentials.api.economy.TransactionRecord;
import com.zerog.neoessentials.bank.AccountId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static com.zerog.neoessentials.money.api.TestEconomy.ALICE;
import static com.zerog.neoessentials.money.api.TestEconomy.BOB;
import static com.zerog.neoessentials.money.api.TestEconomy.CAROL;
import static org.junit.jupiter.api.Assertions.*;

class ApiEconomyTest {
    static final PaymentReason QUEST = PaymentReason.of("mymod", "quest.reward");

    @TempDir Path dir;

    ApiEconomy api(TestEconomy economy) {
        ApiEconomy api = new ApiEconomy(() -> "off for the test");
        api.attach(economy);
        return api;
    }

    @Test void aModsReasonIsNamespacedInTheRecords() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            ApiEconomy api = api(e);
            PaymentResult r = e.onServer(() -> api.payNow(PaymentRequest.builder(QUEST)
                .move(AccountRef.server(), AccountRef.player(ALICE), new BigDecimal("2.50"))
                .note("Quest 7\ndone").causedBy(BOB).build()));
            long number = ((PaymentResult.Completed) r).transaction();
            TransactionRecord record = api.transaction(number).get(10, TimeUnit.SECONDS).orElseThrow();
            assertEquals("mymod:quest.reward", record.reason());
            assertEquals(BOB.toString(), record.causedBy());
            assertEquals("Quest 7 done", record.note(), "line breaks can't forge a line in the text records");
            assertEquals(new BigDecimal("102.50"), api.balance(ALICE).orElseThrow());
            List<TransactionRecord> history = api.history(ALICE, 10).get(10, TimeUnit.SECONDS);
            assertEquals(number, history.get(0).number(), "newest first");
            assertEquals("neoessentials:account.open", history.get(1).reason(), "built-in reasons carry the namespace in the API");
        }
    }

    @Test void historyNeverRunsOnTheCallingThread() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            ApiEconomy api = api(e);
            AtomicReference<Thread> ran = new AtomicReference<>();
            CountDownLatch hold = new CountDownLatch(1);
            e.reads.execute(() -> {
                ran.set(Thread.currentThread());
                try { hold.await(); } catch (InterruptedException ignored) {}
            });
            CompletableFuture<List<TransactionRecord>> history = e.onServer(() -> api.history(ALICE, 5));
            assertFalse(history.isDone(), "it waits on the reads thread, not on the server thread that asked");
            hold.countDown();
            assertEquals(1, history.get(10, TimeUnit.SECONDS).size());
            assertEquals("test-reads", ran.get().getName());
        }
    }

    @Test void historyLimitsAreChecked() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir)) {
            ApiEconomy api = api(e);
            assertThrows(IllegalArgumentException.class, () -> api.history(ALICE, 0));
            assertThrows(IllegalArgumentException.class, () -> api.history(ALICE, 501));
        }
    }

    @Test void readsFailWhenTheEconomyIsOff() {
        ApiEconomy off = new ApiEconomy(() -> "stopped");
        ExecutionException ex = assertThrows(ExecutionException.class, () -> off.history(ALICE, 5).get(5, TimeUnit.SECONDS));
        assertInstanceOf(EconomyUnavailableException.class, ex.getCause());
    }

    @Test void refusalsCarryTheRightReasonAndAccount() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            ApiEconomy api = api(e);
            PaymentResult poor = e.onServer(() -> api.payNow(PaymentRequest.transfer(QUEST, BOB, ALICE, new BigDecimal("1"))));
            assertEquals(Refusal.INSUFFICIENT_FUNDS, ((PaymentResult.Refused) poor).refusal());
            assertEquals(Optional.of(AccountRef.player(BOB)), ((PaymentResult.Refused) poor).account());

            PaymentResult noAccount = e.onServer(() -> api.payNow(PaymentRequest.transfer(QUEST, ALICE, CAROL, new BigDecimal("1"))));
            assertEquals(Refusal.NO_ACCOUNT, ((PaymentResult.Refused) noAccount).refusal());
            assertEquals(Optional.of(AccountRef.player(CAROL)), ((PaymentResult.Refused) noAccount).account());

            PaymentResult tooMuch = e.onServer(() -> api.payNow(PaymentRequest.give(QUEST, ALICE, new BigDecimal("1000000"))));
            assertEquals(Refusal.ABOVE_MAXIMUM, ((PaymentResult.Refused) tooMuch).refusal());

            PaymentResult unknown = e.onServer(() -> api.payNow(PaymentRequest.builder(QUEST)
                .move(AccountRef.server(), AccountRef.player(ALICE), BigDecimal.ONE, "rubies").build()));
            assertEquals(Refusal.UNKNOWN_CURRENCY, ((PaymentResult.Refused) unknown).refusal());

            PaymentResult zero = e.onServer(() -> api.payNow(PaymentRequest.give(QUEST, ALICE, new BigDecimal("0.001"))));
            assertEquals(Refusal.INVALID_AMOUNT, ((PaymentResult.Refused) zero).refusal());

            assertEquals(new BigDecimal("100.00"), api.balance(ALICE).orElseThrow(), "nothing changed");
            assertEquals(2, e.bank.lastSeq());
        }
    }

    @Test void giveOpensAMissingAccountOnlyWhenAsked() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            ApiEconomy api = api(e);
            PaymentResult r = e.onServer(() -> api.payNow(PaymentRequest.give(QUEST, CAROL, new BigDecimal("4"))));
            assertTrue(r.ok(), r.toString());
            assertEquals(400, e.balance(CAROL));
            assertTrue(api.balance(new java.util.UUID(9, 9)).isEmpty(), "reading never opens an account");
            assertTrue(e.bank.balance(AccountId.player(new java.util.UUID(9, 9)), TestEconomy.COINS).isEmpty());
        }
    }

    @Test void readsAndFormats() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            ApiEconomy api = api(e);
            assertEquals("coins", api.mainCurrency().orElseThrow().id());
            assertEquals(List.of("coins", "gems"), api.currencies().stream().map(c -> c.id()).toList());
            assertTrue(api.acceptsPayments(ALICE));
            assertFalse(api.acceptsPayments(BOB));
        }
    }

    @Test void stoppingAnswersWaitingPayments() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            ApiEconomy api = api(e);
            CountDownLatch hold = new CountDownLatch(1);
            e.server.execute(() -> {
                try { hold.await(); } catch (InterruptedException ignored) {}
            });
            CompletableFuture<PaymentResult> waiting = api.pay(PaymentRequest.give(QUEST, ALICE, BigDecimal.ONE));
            api.detach();
            assertEquals(Refusal.ECONOMY_OFF, ((PaymentResult.Refused) waiting.get(5, TimeUnit.SECONDS)).refusal());
            hold.countDown();
            e.onServer(() -> null);
            assertEquals(10_000, e.balance(ALICE), "the queued task did not pay after the stop");
        }
    }
}
