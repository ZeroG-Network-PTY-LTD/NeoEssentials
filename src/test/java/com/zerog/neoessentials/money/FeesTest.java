package com.zerog.neoessentials.money;

import com.zerog.neoessentials.bank.Currency;
import org.junit.jupiter.api.Test;

import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.*;

/** Command prices from config, such as the {@code /kit} cost, are charged exactly. */
class FeesTest {
    static final Currency COINS = new Currency("coins", "$", 2);
    static final Currency WHOLE = new Currency("gems", "G", 0);

    @Test void decimalPricesAreChargedExactlyNotCutToWholeNumbers() {
        assertEquals(OptionalLong.of(299), Fees.units(2.99, COINS), "2.99 used to charge 2");
        assertEquals(OptionalLong.of(50), Fees.units(0.5, COINS), "0.5 used to be free");
        assertEquals(OptionalLong.of(1), Fees.units(0.005, COINS), "rounded half up");
        assertEquals(OptionalLong.of(3), Fees.units(2.5, WHOLE));
    }

    @Test void nothingOrLessIsFree() {
        assertEquals(OptionalLong.of(0), Fees.units(0, COINS));
        assertEquals(OptionalLong.of(0), Fees.units(-4, COINS));
        assertEquals(OptionalLong.of(0), Fees.units(0.001, COINS), "rounds to nothing");
    }

    @Test void unusablePricesAreRefusedNotCharged() {
        assertTrue(Fees.units(Double.NaN, COINS).isEmpty());
        assertTrue(Fees.units(Double.POSITIVE_INFINITY, COINS).isEmpty());
        assertTrue(Fees.units(Double.NEGATIVE_INFINITY, COINS).isEmpty());
        assertTrue(Fees.units(1e300, COINS).isEmpty(), "too large for the bank");
    }
}
