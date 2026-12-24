package com.zerog.neoessentials.webdashboard.endpoints;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.PaymentResult;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;

/**
 * The request side of the dashboard's {@code POST /api/economy/{player}}, without the game: reading
 * the body, who acted, and what to answer. Amounts are exact: one with more decimals than the
 * currency has is refused, never rounded.
 */
final class EconomyAdjustment {
    private EconomyAdjustment() {}

    enum Action { GIVE, TAKE, SET }

    /** A request that can be carried out. */
    record Request(Action action, long units) {}

    /** What to send back: an HTTP status and a message for the {@code error} field. */
    record Problem(int status, String message) {}

    /** Either a request or why it can't be one. */
    record Parsed(Request request, Problem problem) {
        static Parsed ok(Request request) { return new Parsed(request, null); }
        static Parsed bad(String message) { return new Parsed(null, new Problem(400, message)); }
    }

    /**
     * Reads {@code {"action": "give|take|set", "amount": "12.50"}}. The amount may be a JSON
     * number or a string; its exact digits count, so {@code 0.005} is three decimals.
     */
    static Parsed parse(JsonObject body, Currency currency) {
        if (body == null || !body.has("action") || !body.has("amount")) {
            return Parsed.bad("Body must contain 'action' (give|take|set) and 'amount'");
        }
        Action action;
        JsonElement actionJson = body.get("action");
        try {
            action = actionJson.isJsonPrimitive() ? Action.valueOf(actionJson.getAsString().trim().toUpperCase(Locale.ROOT)) : null;
        } catch (IllegalArgumentException e) {
            action = null;
        }
        if (action == null) return Parsed.bad("'action' must be 'give', 'take', or 'set'");

        Optional<BigDecimal> amount = amount(body.get("amount"));
        if (amount.isEmpty()) return Parsed.bad("'amount' must be a number, such as 12.50");
        BigDecimal value = amount.get();
        if (value.signum() < 0) return Parsed.bad("'amount' must not be negative");
        if (value.signum() == 0 && action != Action.SET) return Parsed.bad("'amount' must be more than 0");
        if (Math.max(0, value.stripTrailingZeros().scale()) > currency.decimals()) {
            return Parsed.bad("'amount' has more than " + currency.decimals() + " decimals");
        }
        long units;
        try {
            units = currency.toUnits(value);
        } catch (ArithmeticException tooLarge) {
            return Parsed.bad("'amount' is too large");
        }
        return Parsed.ok(new Request(action, units));
    }

    /** The exact amount, or empty for anything that is not a plain number. */
    private static Optional<BigDecimal> amount(JsonElement json) {
        if (json == null || !json.isJsonPrimitive()) return Optional.empty();
        JsonPrimitive p = json.getAsJsonPrimitive();
        if (p.isBoolean()) return Optional.empty();
        try {
            // A JSON number keeps the digits as written, so this is not a double.
            BigDecimal value = new BigDecimal(p.getAsString().trim());
            // Refuse silly exponents like 1e999999999 before anything scales them.
            if (value.precision() - value.scale() > 30 || value.scale() > 30) return Optional.empty();
            return Optional.of(value);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** A balance as the dashboard shows it: the currency's own decimals, no symbol. */
    static String format(long units, Currency currency) {
        return currency.toAmount(units).toPlainString();
    }

    /** Why the bank did not make the change, or empty when it did. */
    static Optional<Problem> problem(PaymentResult result) {
        if (result instanceof PaymentResult.Completed) return Optional.empty();
        if (result instanceof PaymentResult.Unconfirmed u) {
            long seq = u.transaction().seq();
            return Optional.of(new Problem(503, "The database did not confirm transaction #" + seq
                + ". It may or may not have happened; check it with /bank tx " + seq + "."));
        }
        PaymentResult.Rejected r = (PaymentResult.Rejected) result;
        String message = switch (r.why()) {
            case INSUFFICIENT_FUNDS -> "Refused: the player does not have enough money";
            case ABOVE_MAXIMUM -> "Refused: the balance would go above the maximum";
            case CANCELLED -> "Refused: another mod stopped it, or the server did not take it in time";
            case STORAGE_FAILED -> "Refused: the bank could not save it";
            case NO_ACCOUNT -> "Refused: the player has no account";
            default -> "Refused: " + r.why().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        };
        return Optional.of(new Problem(r.why() == PaymentResult.Reason.STORAGE_FAILED ? 503 : 400, message));
    }
}
