package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.util.Place;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SignTextTest {
    static SignText.Result parse(String... lines) { return SignText.parse(lines); }

    @Test void readsAPlayerShop() {
        SignText.Parsed p = parse("", "16", "B 25:S 10", "diamond").parsed();
        assertFalse(p.admin());
        assertEquals(16, p.quantity());
        assertEquals(new BigDecimal("25"), p.buy());
        assertEquals(new BigDecimal("10"), p.sell());
        assertEquals("diamond", p.item());
        assertFalse(p.command());
    }

    @Test void readsOwnerLines() {
        assertTrue(parse("Admin Shop", "1", "B 1", "dirt").parsed().admin());
        assertTrue(parse("[admin shop]", "1", "B 1", "dirt").parsed().admin());
        assertTrue(parse("§2Admin Shop", "1", "B 1", "dirt").parsed().admin(), "colour codes are ignored");
        assertFalse(parse("[Shop]", "1", "B 1", "dirt").parsed().admin());
        assertFalse(parse("Somebody", "1", "B 1", "dirt").parsed().admin());
    }

    @Test void readsPrices() {
        assertArrayEquals(new BigDecimal[] {new BigDecimal("5"), null}, SignText.prices("B 5"));
        assertArrayEquals(new BigDecimal[] {null, new BigDecimal("2.5")}, SignText.prices("s2.5"));
        assertArrayEquals(new BigDecimal[] {new BigDecimal("1"), new BigDecimal("2")}, SignText.prices("S 2 : B 1"));
        assertArrayEquals(new BigDecimal[] {BigDecimal.ZERO, null}, SignText.prices("B FREE"));
        assertArrayEquals(new BigDecimal[] {BigDecimal.ZERO, null}, SignText.prices("B"));
        assertEquals(0, new BigDecimal("3000").compareTo(SignText.prices("B 3K")[0]));
        assertEquals(0, new BigDecimal("1500000").compareTo(SignText.prices("B 1.5m")[0]));
        assertNull(SignText.prices("B -5"), "negative prices are refused");
        assertNull(SignText.prices("B 5:B 6"));
        assertNull(SignText.prices("X 5"));
        assertNull(SignText.prices("B 1:S 2:B 3"));
        assertNull(SignText.prices("B abc"));
    }

    @Test void hugeOrOddAmountsAreRefusedQuickly() {
        String twoHundredDigits = "9".repeat(200);
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> {
            assertNull(SignText.amount("1E999999999"), "no exponents: this one would take minutes to write out");
            assertNull(SignText.amount("1E-999999999"));
            assertNull(SignText.amount("1E-9999"));
            assertNull(SignText.amount("1E5"));
            assertNull(SignText.amount(twoHundredDigits));
            assertNull(SignText.amount("+5"));
            assertNull(SignText.amount("1.23456"), "at most 4 decimals");
            assertNull(SignText.prices("B 1E999999999"));
        });
        assertEquals(new BigDecimal("999999999999"), SignText.amount("999999999999"));
        assertEquals(new BigDecimal("999999999999000000"), SignText.amount("999999999999M"));
        assertEquals(new BigDecimal("0.5"), SignText.amount(".5"));
        assertEquals(new BigDecimal("1.2345"), SignText.amount("1.2345"));
        assertEquals(new BigDecimal("5"), SignText.amount("5."));
    }

    @Test void reasonableChecksSizeWithoutWritingTheNumberOut() {
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> {
            assertFalse(SignText.reasonable(new BigDecimal("1E999999999")));
            assertFalse(SignText.reasonable(new BigDecimal("1E-999999999")));
            assertFalse(SignText.reasonable(new BigDecimal("9".repeat(200))));
        });
        assertTrue(SignText.reasonable(new BigDecimal("12.50")));
        assertTrue(SignText.reasonable(new BigDecimal("1E+3")));
        assertTrue(SignText.reasonable(BigDecimal.ZERO));
        assertFalse(SignText.reasonable(null));
    }

    @Test void refusesBadQuantities() {
        assertEquals(SignText.Problem.BAD_QUANTITY, parse("", "0", "B 1", "dirt").problem());
        assertEquals(SignText.Problem.BAD_QUANTITY, parse("", "3457", "B 1", "dirt").problem());
        assertEquals(SignText.Problem.BAD_QUANTITY, parse("", "ten", "B 1", "dirt").problem());
        assertTrue(parse("", "3456", "B 1", "dirt").ok());
        assertEquals(SignText.Problem.BAD_PRICE, parse("", "1", "B -1", "dirt").problem());
        assertEquals(SignText.Problem.NO_ITEM, parse("", "1", "B 1", "").problem());
    }

    @Test void aQuestionMarkWaitsForTheItem() {
        SignText.Parsed p = parse("", "1", "B 1", "?").parsed();
        assertNull(p.item());
        assertEquals("oak_log", parse("", "1", "B 1", "Oak Log").parsed().item(), "typed names become ids to look up");
        assertEquals("thermal:copper_ingot", parse("", "1", "B 1", "thermal:copper_ingot").parsed().item());
    }

    @Test void commandSignsAreAdminOnlyAndBuyOnly() {
        SignText.Parsed p = parse("Admin Shop", "[Command]", "B 500", "VIP").parsed();
        assertTrue(p.command());
        assertEquals("VIP", p.commandLabel());
        assertEquals(1, p.quantity());
        assertNull(p.sell());
        assertEquals("Command", parse("Admin Shop", "[command]", "B 5", "").parsed().commandLabel());
        assertEquals(SignText.Problem.COMMAND_NOT_ADMIN, parse("", "[Command]", "B 5", "x").problem());
        assertEquals(SignText.Problem.COMMAND_PRICE, parse("Admin Shop", "[Command]", "S 5", "x").problem());
        assertEquals(SignText.Problem.COMMAND_PRICE, parse("Admin Shop", "[Command]", "B 5:S 1", "x").problem());
    }

    @Test void waitsUntilTheSignLooksFilledIn() {
        assertFalse(SignText.looksFilledIn(new String[] {"", "", "", ""}));
        assertFalse(SignText.looksFilledIn(new String[] {"", "16", "", ""}));
        assertFalse(SignText.looksFilledIn(new String[] {"", "", "B 5", ""}));
        assertTrue(SignText.looksFilledIn(new String[] {"", "16", "b 5", ""}));
    }

    @Test void writesTheSignBack() {
        Place at = new Place("minecraft:overworld", 1, 2, 3);
        SignShop shop = new SignShop(at, UUID.randomUUID(), "Alice", 16, new BigDecimal("25"), new BigDecimal("10.50"), "minecraft:diamond",
            null, null, null, SignShop.Hologram.OFF, Sales.NONE, 0);
        assertArrayEquals(new String[] {"§bAlice", "16", "§aB 25§f:§6S 10.5", "Diamond"}, SignText.format(shop, "Diamond"));
        assertEquals("§6S 10.5", SignText.format(shop.withPrices(null, new BigDecimal("10.5")), "Diamond")[2]);
        assertEquals("§e§l?", SignText.format(shop.withItem(null, null), "")[3]);
        assertEquals("A very long ite…", SignText.format(shop, "A very long item name")[3]);

        SignShop command = new SignShop(at, null, SignShop.ADMIN_NAME, 1, new BigDecimal("500"), null, null, null, null,
            new SignShop.CommandSale(List.of(), false, null, "VIP"), SignShop.Hologram.OFF, Sales.NONE, 0);
        assertArrayEquals(new String[] {"§2Admin Shop", "§d[Command]", "§aB 500", "VIP"}, SignText.format(command, ""));
    }
}
