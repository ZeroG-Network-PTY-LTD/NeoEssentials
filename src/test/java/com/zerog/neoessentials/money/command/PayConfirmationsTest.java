package com.zerog.neoessentials.money.command;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** {@code /pay} with and without {@code /payconfirmtoggle} (#140). */
class PayConfirmationsTest {
    static final UUID ALICE = new UUID(0, 1);
    static final UUID BOB = new UUID(0, 2);
    static final UUID CAROL = new UUID(0, 3);

    /** A clock the test moves. */
    static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-12-24T12:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    final TestClock clock = new TestClock();
    final PayConfirmations confirmations = new PayConfirmations(clock);

    @Test void withoutConfirmationEveryPayGoesThrough() {
        assertTrue(confirmations.mayPay(false, ALICE, BOB, 500));
        assertTrue(confirmations.mayPay(false, ALICE, BOB, 500));
    }

    @Test void withConfirmationTheFirstPayAsksAndTheRepeatPays() {
        assertFalse(confirmations.mayPay(true, ALICE, BOB, 500), "asks first");
        assertTrue(confirmations.mayPay(true, ALICE, BOB, 500), "the same /pay again pays");
        assertFalse(confirmations.mayPay(true, ALICE, BOB, 500), "a third /pay is a new payment and asks again");
    }

    @Test void aDifferentPayAsksAgain() {
        assertFalse(confirmations.mayPay(true, ALICE, BOB, 500));
        assertFalse(confirmations.mayPay(true, ALICE, BOB, 600), "another amount");
        assertFalse(confirmations.mayPay(true, ALICE, CAROL, 600), "another player");
        assertTrue(confirmations.mayPay(true, ALICE, CAROL, 600));
    }

    @Test void theQuestionRunsOut() {
        assertFalse(confirmations.mayPay(true, ALICE, BOB, 500));
        clock.now = clock.now.plus(PayConfirmations.WINDOW).plus(Duration.ofSeconds(1));
        assertFalse(confirmations.mayPay(true, ALICE, BOB, 500), "too late: asks again");
        assertTrue(confirmations.mayPay(true, ALICE, BOB, 500));
    }

    @Test void eachSenderHasTheirOwnQuestion() {
        assertFalse(confirmations.mayPay(true, ALICE, CAROL, 500));
        assertFalse(confirmations.mayPay(true, BOB, CAROL, 500));
        assertTrue(confirmations.mayPay(true, ALICE, CAROL, 500));
        assertTrue(confirmations.mayPay(true, BOB, CAROL, 500));
    }

    @Test void turningConfirmationOffForgetsTheQuestion() {
        assertFalse(confirmations.mayPay(true, ALICE, BOB, 500));
        assertTrue(confirmations.mayPay(false, ALICE, BOB, 500));
        assertFalse(confirmations.mayPay(true, ALICE, BOB, 500), "turned on again: asks again");
    }
}
