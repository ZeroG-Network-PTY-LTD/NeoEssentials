package com.zerog.neoessentials.webdashboard.endpoints;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;
import com.zerog.neoessentials.util.InputValidator;
import com.zerog.neoessentials.util.PlayerLookup;
import com.zerog.neoessentials.webdashboard.util.DashboardActor;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

/**
 * Admin economy actions, keyed by player username.
 * Read-only leaderboard/stats live at {@code /api/stats/economy}.
 *
 * <pre>
 * GET  /api/economy/{username}   current balance (read-only: never creates an account)
 * POST /api/economy/{username}   adjust balance {action: give|take|set, amount}
 * </pre>
 * Amounts are exact: more decimals than the currency has is refused with 400, never rounded.
 * Balances are shown with the currency's decimals. The bank records the logged-in dashboard user
 * as who acted ({@link DashboardActor}). See {@link EconomyAdjustment}.
 */
public class EconomyEndpoint implements HttpHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger(EconomyEndpoint.class);
    private final MinecraftServer server;

    public EconomyEndpoint(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Authorization, Content-Type");
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            return;
        }

        String method = exchange.getRequestMethod().toUpperCase();
        String path = exchange.getRequestURI().getPath().replaceFirst("^/api/economy/?", "");

        NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "EconomyEndpoint request: {} target='{}'", method, path);

        try {
            if (path.isEmpty()) {
                sendJson(exchange, 400, error("Path must be /api/economy/{username}"));
                return;
            }

            UUID uuid = resolveUuid(path);
            if (uuid == null) {
                NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Economy request for unknown player '{}'", path);
                sendJson(exchange, 404, error("Player '" + path + "' not found"));
                return;
            }

            switch (method) {
                case "GET" -> handleGet(exchange, path, uuid);
                case "POST" -> handlePost(exchange, path, uuid);
                default -> sendJson(exchange, 405, error("Method not allowed"));
            }
        } catch (Exception e) {
            LOGGER.error("Error handling economy endpoint request to {}", exchange.getRequestURI(), e);
            sendJson(exchange, 500, error("Internal server error: " + e.getMessage()));
        }
    }

    private void handleGet(HttpExchange exchange, String username, UUID uuid) throws IOException {
        // Any player's real balance by username is admin data, same as handlePost. Without
        // this, any dashboard session (even a self-registered VIEWER) could read it.
        if (!isAdmin(exchange)) {
            sendJson(exchange, 403, error("Admin permission required"));
            return;
        }

        // Reading never opens an account, so mistyped names leave nothing behind.
        Economy economy = Economy.get();
        if (economy == null) {
            sendJson(exchange, 503, error(Economy.offReason()));
            return;
        }
        var units = economy.balance(uuid);
        boolean hasAccount = units.isPresent();
        JsonObject obj = new JsonObject();
        obj.addProperty("success", true);
        obj.addProperty("username", username);
        obj.addProperty("uuid", uuid.toString());
        obj.addProperty("balance", EconomyAdjustment.format(units.orElse(0), economy.currency()));
        obj.addProperty("hasAccount", hasAccount);
        sendJson(exchange, 200, obj);
    }

    private void handlePost(HttpExchange exchange, String username, UUID uuid) throws IOException {
        if (!isAdmin(exchange)) {
            sendJson(exchange, 403, error("Admin permission required"));
            return;
        }
        JsonObject body = readBody(exchange);
        Economy economy = Economy.get();
        if (economy == null) {
            sendJson(exchange, 503, error(Economy.offReason()));
            return;
        }
        EconomyAdjustment.Parsed parsed = EconomyAdjustment.parse(body, economy.currency());
        if (parsed.problem() != null) {
            NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Economy adjustment for '{}' refused: {}", username, parsed.problem().message());
            sendJson(exchange, parsed.problem().status(), error(parsed.problem().message()));
            return;
        }
        long units = parsed.request().units();
        String by = DashboardActor.of(exchange.getAttribute("auth-username"));
        // A player who is not online was found by exactly this name (see resolveUuid), so the
        // records show it, also for a player who has not joined yet. Online players' names are
        // remembered when they join.
        if (!username.equals(uuid.toString()) && PlayerLookup.online(server, username).isEmpty()) {
            economy.rememberName(uuid, username);
        }
        // Payments run on the server thread (the gate moves them there, and setBalance counts the
        // difference there). A player without an account gets one as part of the payment, so a
        // refused change opens nothing.
        Optional<PaymentResult> result = switch (parsed.request().action()) {
            case GIVE -> Optional.of(economy.grant(uuid, units, "admin.give", by, "From the dashboard"));
            case TAKE -> Optional.of(economy.pay(Payment.of("admin.take", by)
                .move(AccountId.player(uuid), AccountId.SERVER, economy.currency(), units).note("From the dashboard"), true));
            case SET -> economy.setBalance(uuid, units, "admin.set", by, "Set to " + economy.format(units) + " from the dashboard", true);
        };
        Optional<EconomyAdjustment.Problem> problem = result.flatMap(EconomyAdjustment::problem);
        if (problem.isPresent()) {
            NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Economy adjustment for '{}' not made: {}", username, problem.get().message());
            sendJson(exchange, problem.get().status(), error(problem.get().message()));
            return;
        }

        NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Economy adjustment applied for player '{}' by {}: {} {}", username, by,
            parsed.request().action(), economy.format(units));
        JsonObject obj = new JsonObject();
        obj.addProperty("success", true);
        obj.addProperty("username", username);
        obj.addProperty("newBalance", EconomyAdjustment.format(economy.balance(uuid).orElse(0), economy.currency()));
        result.ifPresent(r -> obj.addProperty("transaction", ((PaymentResult.Completed) r).transaction().seq()));
        sendJson(exchange, 200, obj);
    }

    /**
     * Resolve a path segment that may be a raw UUID or a username to a UUID, with the same rules
     * as {@code /eco} ({@link PlayerLookup}). On an offline-mode server a name nobody has used
     * yet gets the UUID that player will have when they join with exactly that name.
     */
    private UUID resolveUuid(String usernameOrUuid) {
        try {
            return UUID.fromString(usernameOrUuid);
        } catch (IllegalArgumentException ignored) {
            // Not a UUID — fall through to username resolution
        }
        if (!InputValidator.validatePlayerName(usernameOrUuid).isValid()) return null;
        return PlayerLookup.uuid(server, usernameOrUuid).orElse(null);
    }

    private boolean isAdmin(HttpExchange exchange) {
        return Boolean.TRUE.equals(exchange.getAttribute("auth-admin"));
    }

    private JsonObject readBody(HttpExchange exchange) {
        try (InputStream is = exchange.getRequestBody()) {
            byte[] bytes = is.readAllBytes();
            if (bytes.length == 0) return null;
            return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            LOGGER.warn("Failed to parse request body: {}", e.getMessage());
            return null;
        }
    }

    private static JsonObject error(String message) {
        JsonObject o = new JsonObject();
        o.addProperty("success", false);
        o.addProperty("error", message);
        return o;
    }

    private void sendJson(HttpExchange exchange, int status, JsonObject body) throws IOException {
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
