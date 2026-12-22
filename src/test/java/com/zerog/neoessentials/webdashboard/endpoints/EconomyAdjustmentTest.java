package com.zerog.neoessentials.webdashboard.endpoints;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.Transaction;
import com.zerog.neoessentials.webdashboard.util.DashboardActor;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The dashboard's economy POST: exact amounts, the currency's decimals, and who acted. */
class EconomyAdjustmentTest {
    static final Currency DOLLARS = new Currency("dollars", "$", 2);
    static final Currency WHOLE = new Currency("gems", "G", 0);
    static final Currency FINE = new Currency("gold", "g", 3);

    static EconomyAdjustment.Parsed parse(String json, Currency currency) {
        return EconomyAdjustment.parse(JsonParser.parseString(json).getAsJsonObject(), currency);
    }

    static String problem(String json, Currency currency) {
        EconomyAdjustment.Parsed parsed = parse(json, currency);
        assertNull(parsed.request(), json);
        assertEquals(400, parsed.problem().status());
        return parsed.problem().message();
    }

    @Test void amountsAreReadExactlyAsNumbersOrStrings() {
        assertEquals(new EconomyAdjustment.Request(EconomyAdjustment.Action.GIVE, 1250), parse("{\"action\":\"give\",\"amount\":12.5}", DOLLARS).request());
        assertEquals(new EconomyAdjustment.Request(EconomyAdjustment.Action.TAKE, 1999), parse("{\"action\":\"TAKE\",\"amount\":\"19.99\"}", DOLLARS).request());
        assertEquals(new EconomyAdjustment.Request(EconomyAdjustment.Action.SET, 0), parse("{\"action\":\"set\",\"amount\":0}", DOLLARS).request());
        assertEquals(new EconomyAdjustment.Request(EconomyAdjustment.Action.GIVE, 100_000), parse("{\"action\":\"give\",\"amount\":1e3}", DOLLARS).request());
        assertEquals(new EconomyAdjustment.Request(EconomyAdjustment.Action.GIVE, 5), parse("{\"action\":\"give\",\"amount\":\"5.000\"}", WHOLE).request(),
            "trailing zeros are not extra decimals");
        assertEquals(new EconomyAdjustment.Request(EconomyAdjustment.Action.GIVE, 1005), parse("{\"action\":\"give\",\"amount\":1.005}", FINE).request());
    }

    /** Before, 0.005 was paid as 0.01 and 0.004 became a misleading "insufficient funds". */
    @Test void tooManyDecimalsIsRefusedNotRounded() {
        assertEquals("'amount' has more than 2 decimals", problem("{\"action\":\"give\",\"amount\":0.005}", DOLLARS));
        assertEquals("'amount' has more than 2 decimals", problem("{\"action\":\"take\",\"amount\":\"0.004\"}", DOLLARS));
        assertEquals("'amount' has more than 0 decimals", problem("{\"action\":\"set\",\"amount\":1.5}", WHOLE));
    }

    @Test void badRequestsAreRefusedWithAReason() {
        assertEquals("Body must contain 'action' (give|take|set) and 'amount'", EconomyAdjustment.parse(null, DOLLARS).problem().message());
        assertTrue(problem("{\"amount\":5}", DOLLARS).startsWith("Body must contain"));
        assertEquals("'action' must be 'give', 'take', or 'set'", problem("{\"action\":\"steal\",\"amount\":5}", DOLLARS));
        assertEquals("'action' must be 'give', 'take', or 'set'", problem("{\"action\":{},\"amount\":5}", DOLLARS));
        assertEquals("'amount' must be a number, such as 12.50", problem("{\"action\":\"give\",\"amount\":\"lots\"}", DOLLARS));
        assertEquals("'amount' must be a number, such as 12.50", problem("{\"action\":\"give\",\"amount\":true}", DOLLARS));
        assertEquals("'amount' must be a number, such as 12.50", problem("{\"action\":\"give\",\"amount\":[5]}", DOLLARS));
        assertEquals("'amount' must be a number, such as 12.50", problem("{\"action\":\"give\",\"amount\":\"1e999999999\"}", DOLLARS));
        assertEquals("'amount' must not be negative", problem("{\"action\":\"set\",\"amount\":-1}", DOLLARS));
        assertEquals("'amount' must be more than 0", problem("{\"action\":\"give\",\"amount\":0}", DOLLARS));
        assertEquals("'amount' is too large", problem("{\"action\":\"give\",\"amount\":\"99999999999999999999\"}", DOLLARS));
    }

    @Test void balancesUseTheCurrencysDecimals() {
        assertEquals("12.50", EconomyAdjustment.format(1250, DOLLARS));
        assertEquals("7", EconomyAdjustment.format(7, WHOLE));
        assertEquals("1.005", EconomyAdjustment.format(1005, FINE));
        assertEquals("-3.00", EconomyAdjustment.format(-300, DOLLARS));
    }

    @Test void theBanksAnswerBecomesAStatusAndAMessage() {
        Transaction tx = new Transaction(42, Instant.EPOCH, "admin.give", "dashboard:alice", "", 0, List.of());
        assertTrue(EconomyAdjustment.problem(new PaymentResult.Completed(tx)).isEmpty());
        EconomyAdjustment.Problem unsure = EconomyAdjustment.problem(new PaymentResult.Unconfirmed(tx)).orElseThrow();
        assertEquals(503, unsure.status());
        assertTrue(unsure.message().contains("#42"), unsure.message());
        AccountId bob = AccountId.player(new UUID(0, 2));
        assertEquals(new EconomyAdjustment.Problem(400, "Refused: the player does not have enough money"),
            EconomyAdjustment.problem(new PaymentResult.Rejected(Reason.INSUFFICIENT_FUNDS, bob)).orElseThrow());
        assertEquals(new EconomyAdjustment.Problem(400, "Refused: the balance would go above the maximum"),
            EconomyAdjustment.problem(new PaymentResult.Rejected(Reason.ABOVE_MAXIMUM, bob)).orElseThrow());
        assertEquals(400, EconomyAdjustment.problem(new PaymentResult.Rejected(Reason.CANCELLED, null)).orElseThrow().status());
        assertEquals(503, EconomyAdjustment.problem(new PaymentResult.Rejected(Reason.STORAGE_FAILED, null)).orElseThrow().status());
    }

    @Test void theLoggedInUserIsWhoActed() {
        assertEquals("dashboard:alice", DashboardActor.of("alice"));
        assertEquals("dashboard:apikey:laravel-prod", DashboardActor.of("apikey:laravel-prod"));
        assertEquals("dashboard:bad_name__", DashboardActor.of("bad name\n|"));
        assertEquals("dashboard", DashboardActor.of(null));
        assertEquals("dashboard", DashboardActor.of("  "));
        assertEquals("dashboard:" + "x".repeat(64), DashboardActor.of("x".repeat(100)));
    }

    @Test void aJsonObjectWithoutAmountIsNotAccepted() {
        JsonObject body = new JsonObject();
        body.addProperty("action", "give");
        assertNotNull(EconomyAdjustment.parse(body, DOLLARS).problem());
    }
}
