package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.TransactionRecord;
import com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent;
import com.zerog.neoessentials.api.economy.event.TransactionCommittedEvent;
import com.zerog.neoessentials.api.event.EconomyDepositEvent;
import com.zerog.neoessentials.api.event.EconomyWithdrawEvent;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static com.zerog.neoessentials.money.api.TestEconomy.ALICE;
import static com.zerog.neoessentials.money.api.TestEconomy.BOB;
import static com.zerog.neoessentials.money.api.TestEconomy.CAROL;
import static com.zerog.neoessentials.money.api.TestEconomy.COINS;
import static com.zerog.neoessentials.money.api.TestEconomy.pay;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Refunds (a kit that could not be given, a shop trade whose goods were gone, a listing that
 * could not be saved) can't be stopped by other mods, but other mods still hear of them.
 */
@SuppressWarnings("deprecation")
class RefundTest {
    @TempDir Path dir;

    static PaymentResult.Completed charge(TestEconomy e, long units) throws Exception {
        Payment kit = Payment.of("kit.buy", ALICE.toString()).move(AccountId.player(ALICE), AccountId.SERVER, COINS, units).note("Kit starter");
        return (PaymentResult.Completed) e.onServer(() -> e.gate.pay(kit, false).result());
    }

    @Test void aRefundIsNotStoppedByCancellingOrThrowingListenersAndIsStillTold() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            PaymentResult.Completed paid = charge(e, 2_500);
            assertEquals(7_500, e.balance(ALICE));
            e.onServer(() -> { e.after.drain(); return null; });

            AtomicInteger asked = new AtomicInteger();
            e.bus.addListener(PaymentAttemptEvent.class, event -> {
                asked.incrementAndGet();
                event.cancel("no refunds here");
            });
            e.bus.addListener(EconomyDepositEvent.class, event -> {
                asked.incrementAndGet();
                event.setCanceled(true);
            });
            e.bus.addListener(EconomyWithdrawEvent.class, event -> { throw new IllegalStateException("a broken mod"); });
            List<TransactionRecord> told = new CopyOnWriteArrayList<>();
            e.bus.addListener(TransactionCommittedEvent.class, event -> told.add(event.transaction()));

            PaymentResult back = e.onServer(() -> e.gate.refund(paid.transaction(), "kit.refund", "server", "Kit starter could not be given"));
            assertInstanceOf(PaymentResult.Completed.class, back, back.toString());
            assertEquals(10_000, e.balance(ALICE), "the charge is undone");
            assertEquals(0, asked.get(), "no before-event was posted");
            assertTrue(e.refused.isEmpty());
            assertEquals(1, told.size(), "the after-event was posted");
            assertEquals(paid.transaction().seq(), told.get(0).reverses());
            assertEquals("kit.refund", ((PaymentResult.Completed) back).transaction().reason());

            // A normal payment is still stopped by the same listeners.
            var vetoed = e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 100), false));
            assertEquals(Reason.CANCELLED, ((Rejected) vetoed.result()).why());
        }
    }

    @Test void aRefundIsPaidOnceAndThenUndoCantRepeatIt() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            PaymentResult.Completed paid = charge(e, 1_000);
            assertTrue(e.onServer(() -> e.gate.refund(paid.transaction(), "kit.refund", "server", "")).ok());
            assertEquals(new Rejected(Reason.ALREADY_REVERSED, null),
                e.onServer(() -> e.gate.refund(paid.transaction(), "kit.refund", "server", "")));
            assertEquals(new Rejected(Reason.ALREADY_REVERSED, null), e.bank.reverse(paid.transaction().seq(), "admin"),
                "/bank undo sees the refund");
            assertEquals(10_000, e.balance(ALICE));
        }
    }

    @Test void aRefundOfSpentMoneyIsRefusedAndRecorded() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            PaymentResult.Completed sale = (PaymentResult.Completed) e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 2_000), false).result());
            assertTrue(e.onServer(() -> e.gate.pay(pay(BOB, ALICE, 1_500), false)).result().ok());
            e.refused.clear();
            PaymentResult back = e.onServer(() -> e.gate.refund(sale.transaction(), "shop.refund", ALICE.toString(), "goods missing"));
            assertEquals(new Rejected(Reason.INSUFFICIENT_FUNDS, AccountId.player(BOB)), back);
            assertEquals(500, e.balance(BOB), "nothing changed");
            assertEquals(1, e.refused.size(), "written to the refused records");
            assertEquals(List.of(new Payment.Move(AccountId.player(BOB), AccountId.player(ALICE), "coins", 2_000)), e.refused.get(0).moves());
        }
    }

    @Test void aGrantThatIsRefusedOpensNoAccount() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            e.startingUnits.put(COINS, 100L);
            Payment tooMuch = Payment.of("crate.reward", "crates").move(AccountId.SERVER, AccountId.player(CAROL), COINS, 999_950);
            var out = e.onServer(() -> e.gate.pay(tooMuch, true));
            assertEquals(Reason.ABOVE_MAXIMUM, ((Rejected) out.result()).why());
            assertTrue(e.bank.balance(AccountId.player(CAROL), COINS).isEmpty(), "no account was left behind");

            Payment fine = Payment.of("crate.reward", "crates").move(AccountId.SERVER, AccountId.player(CAROL), COINS, 1_250);
            assertTrue(e.onServer(() -> e.gate.pay(fine, true)).result().ok());
            assertEquals(1_350, e.balance(CAROL), "opened with the starting balance, then paid");
        }
    }
}
