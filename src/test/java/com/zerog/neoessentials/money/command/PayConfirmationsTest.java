package com.zerog.neoessentials.money.command;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** {@code /pay}'s questions: {@code /payconfirmtoggle} and bank.json's {@code pay.confirm} (#140). */
class PayConfirmationsTest {
    static final UUID ALICE = new UUID(0, 1);
    static final UUID BOB = new UUID(0, 2);
    static final UUID CAROL = new UUID(0, 3);
    static final Duration WINDOW = Duration.ofSeconds(30);

    /** A clock the test moves. */
    static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-12-24T12:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    final TestClock clock = new TestClock();
    final PayConfirmations confirmations = new PayConfirmations(clock);

    boolean pay(boolean ask, UUID from, UUID to, long units) {
        return confirmations.mayPay(ask, from, to, "name", units, WINDOW);
    }

    @Test void withoutConfirmationEveryPayGoesThrough() {
        assertTrue(pay(false, ALICE, BOB, 500));
        assertTrue(pay(false, ALICE, BOB, 500));
    }

    @Test void withConfirmationTheFirstPayAsksAndTheRepeatPays() {
        assertFalse(pay(true, ALICE, BOB, 500), "asks first");
        assertTrue(pay(true, ALICE, BOB, 500), "the same /pay again pays");
        assertFalse(pay(true, ALICE, BOB, 500), "a third /pay is a new payment and asks again");
    }

    @Test void aDifferentPayAsksAgain() {
        assertFalse(pay(true, ALICE, BOB, 500));
        assertFalse(pay(true, ALICE, BOB, 600), "another amount");
        assertFalse(pay(true, ALICE, CAROL, 600), "another player");
        assertTrue(pay(true, ALICE, CAROL, 600));
    }

    @Test void theQuestionRunsOut() {
        assertFalse(pay(true, ALICE, BOB, 500));
        clock.now = clock.now.plus(WINDOW).plusSeconds(1);
        assertFalse(pay(true, ALICE, BOB, 500), "too late: asks again");
        assertTrue(pay(true, ALICE, BOB, 500));
    }

    @Test void theWindowComesFromTheSettings() {
        assertFalse(confirmations.mayPay(true, ALICE, BOB, "bob", 500, Duration.ofSeconds(5)));
        clock.now = clock.now.plusSeconds(6);
        assertTrue(confirmations.take(ALICE).isEmpty(), "a 5 second question is gone after 6");
    }

    @Test void eachSenderHasTheirOwnQuestion() {
        assertFalse(pay(true, ALICE, CAROL, 500));
        assertFalse(pay(true, BOB, CAROL, 500));
        assertTrue(pay(true, ALICE, CAROL, 500));
        assertTrue(pay(true, BOB, CAROL, 500));
    }

    @Test void turningConfirmationOffForgetsTheQuestion() {
        assertFalse(pay(true, ALICE, BOB, 500));
        assertTrue(pay(false, ALICE, BOB, 500));
        assertFalse(pay(true, ALICE, BOB, 500), "turned on again: asks again");
    }

    @Test void confirmTakesTheQuestionOnce() {
        assertFalse(confirmations.mayPay(true, ALICE, BOB, "Bob", 500, WINDOW));
        var asked = confirmations.take(ALICE).orElseThrow();
        assertEquals(BOB, asked.to());
        assertEquals("Bob", asked.name());
        assertEquals(500, asked.units());
        assertTrue(confirmations.take(ALICE).isEmpty(), "clicking Confirm twice pays once");
    }

    @Test void confirmAfterTheWindowFindsNothing() {
        assertFalse(pay(true, ALICE, BOB, 500));
        clock.now = clock.now.plus(WINDOW);
        assertTrue(confirmations.take(ALICE).isEmpty());
    }

    @Test void cancelDropsTheQuestion() {
        assertFalse(pay(true, ALICE, BOB, 500));
        assertTrue(confirmations.cancel(ALICE));
        assertFalse(confirmations.cancel(ALICE), "nothing left to cancel");
        assertFalse(pay(true, ALICE, BOB, 500), "after a cancel the same /pay asks again");
    }
}
