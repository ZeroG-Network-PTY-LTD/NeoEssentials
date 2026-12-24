package com.zerog.neoessentials.shop.dashboard;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.zerog.neoessentials.shop.NpcShop;
import com.zerog.neoessentials.shop.ShopCsv;
import com.zerog.neoessentials.shop.ShopDashboard;
import com.zerog.neoessentials.shop.Shops;
import com.zerog.neoessentials.shop.SignShop;
import com.zerog.neoessentials.shop.SignText;
import com.zerog.neoessentials.money.api.ServerHop;
import com.zerog.neoessentials.webdashboard.util.DashboardActor;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * REST endpoint for the web dashboard, mounted at {@code /api/shops/}. Routes and JSON are as before.
 *
 * <pre>
 *   GET  /api/shops/list?page=&size=  sign shops, a page at a time
 *   GET  /api/shops/stats             totals and the five best-selling sign shops
 *   GET  /api/shops/npc               NPC shops
 *   GET  /api/shops/csv/export        sign shop prices as CSV
 *   POST /api/shops/csv/import        CSV text in the body; updates prices of existing shops
 *   PUT  /api/shops/price             {signKey, buyPrice, sellPrice}
 * </pre>
 * Reads use the shops' immutable records from this thread; changes run on the server thread,
 * and the answer says what they did. A change the server thread does not take within 30 seconds
 * is called off (503) and never runs later. Anything but GET needs an admin login. Changes are
 * recorded with the logged-in dashboard user ({@link DashboardActor}).
 */
public class ShopEndpoint implements HttpHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger(ShopEndpoint.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Duration CHANGE_WAIT = Duration.ofSeconds(30);

    /** The changes this endpoint makes. Called on the server thread. */
    interface Changes {
        /** @return empty while the shops are not running */
        Optional<ShopCsv.Applied> importCsv(String csv, String by);

        /** @return the changed shop, or empty if there is no such shop */
        Optional<SignShop> setPrices(String key, BigDecimal buy, BigDecimal sell, String by);
    }

    /** Runs work on the server thread and waits for it. */
    interface ServerThread {
        /** @return the work's answer, or empty if the server thread did not run it (not started, busy, stopping) */
        <T> Optional<T> call(Supplier<T> work);
    }

    private final Supplier<Shops> shops;
    private final ServerThread serverThread;
    private final Changes changes;

    public ShopEndpoint() {
        this(Shops::get, ShopEndpoint::onServerThread, new Changes() {
            @Override public Optional<ShopCsv.Applied> importCsv(String csv, String by) { return ShopDashboard.importCsv(csv, by); }

            @Override public Optional<SignShop> setPrices(String key, BigDecimal buy, BigDecimal sell, String by) {
                return ShopDashboard.setPrices(key, buy, sell, by);
            }
        });
    }

    ShopEndpoint(Supplier<Shops> shops, ServerThread serverThread, Changes changes) {
        this.shops = shops;
        this.serverThread = serverThread;
        this.changes = changes;
    }

    private static <T> Optional<T> onServerThread(Supplier<T> work) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return Optional.empty();
        return ServerHop.call(server, server::isSameThread, CHANGE_WAIT, () -> Optional.of(work.get()), Optional::empty);
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        if (!"GET".equalsIgnoreCase(method) && !Boolean.TRUE.equals(exchange.getAttribute("auth-admin"))) {
            respond(exchange, 403, "{\"success\":false,\"error\":\"Admin access required\"}");
            return;
        }
        Shops shops = this.shops.get();
        if (shops == null) {
            respond(exchange, 503, "{\"error\":\"Shops are not running\"}");
            return;
        }
        try {
            if (path.endsWith("/list")) list(exchange, shops);
            else if (path.endsWith("/stats")) stats(exchange, shops);
            else if (path.endsWith("/npc")) npc(exchange, shops);
            else if (path.contains("/csv/export") && "GET".equalsIgnoreCase(method)) csvExport(exchange, shops);
            else if (path.contains("/csv/import") && "POST".equalsIgnoreCase(method)) csvImport(exchange);
            else if (path.endsWith("/price") && "PUT".equalsIgnoreCase(method)) setPrice(exchange, shops);
            else respond(exchange, 404, "{\"error\":\"Not found\"}");
        } catch (Exception e) {
            LOGGER.error("Shop dashboard request {} {} failed", method, path, e);
            JsonObject error = new JsonObject();
            error.addProperty("error", String.valueOf(e.getMessage()));
            respond(exchange, 500, GSON.toJson(error));
        }
    }

    private void list(HttpExchange exchange, Shops shops) throws IOException {
        int page = 1, size = 50;
        String query = exchange.getRequestURI().getQuery();
        if (query != null) {
            for (String p : query.split("&")) {
                try {
                    if (p.startsWith("page=")) page = Integer.parseInt(p.substring(5));
                    if (p.startsWith("size=")) size = Integer.parseInt(p.substring(5));
                } catch (NumberFormatException ignored) {
                    // a bad number keeps the default, as before
                }
            }
        }
        List<SignShop> all = sorted(shops.signs());
        JsonArray array = new JsonArray();
        int from = Math.max(0, (page - 1) * size);
        for (int i = from; i < all.size() && i < from + Math.max(0, size); i++) array.add(json(all.get(i)));
        JsonObject body = new JsonObject();
        body.addProperty("page", page);
        body.addProperty("size", size);
        body.addProperty("total", all.size());
        body.add("shops", array);
        respond(exchange, 200, GSON.toJson(body));
    }

    private void stats(HttpExchange exchange, Shops shops) throws IOException {
        Collection<SignShop> all = shops.signs();
        long admin = all.stream().filter(SignShop::admin).count();
        JsonObject body = new JsonObject();
        body.addProperty("totalShops", all.size());
        body.addProperty("adminShops", admin);
        body.addProperty("playerShops", all.size() - admin);
        body.addProperty("totalTransactions", all.stream().mapToLong(s -> s.sales().count()).sum());
        body.addProperty("npcShops", shops.npcCount());
        JsonArray top = new JsonArray();
        all.stream().filter(s -> s.sales().count() > 0)
            .sorted(Comparator.comparingLong((SignShop s) -> s.sales().count()).reversed()).limit(5)
            .forEach(s -> {
                JsonObject o = new JsonObject();
                o.addProperty("item", s.item());
                o.addProperty("sales", s.sales().count());
                o.addProperty("owner", s.ownerName());
                top.add(o);
            });
        body.add("topSellers", top);
        respond(exchange, 200, GSON.toJson(body));
    }

    private void npc(HttpExchange exchange, Shops shops) throws IOException {
        JsonArray array = new JsonArray();
        for (NpcShop s : shops.npcs()) {
            JsonObject o = new JsonObject();
            o.addProperty("shopId", s.id().toString());
            o.addProperty("shopName", s.name());
            o.addProperty("ownerUUID", s.owner() != null ? s.owner().toString() : null);
            o.addProperty("dimension", s.spawn().dimension());
            o.addProperty("x", s.spawn().x());
            o.addProperty("y", s.spawn().y());
            o.addProperty("z", s.spawn().z());
            o.addProperty("listings", s.listings().size());
            array.add(o);
        }
        JsonObject body = new JsonObject();
        body.addProperty("total", shops.npcCount());
        body.add("shops", array);
        respond(exchange, 200, GSON.toJson(body));
    }

    private void csvExport(HttpExchange exchange, Shops shops) throws IOException {
        byte[] bytes = ShopCsv.export(sorted(shops.signs())).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "text/csv; charset=UTF-8");
        exchange.getResponseHeaders().add("Content-Disposition", "attachment; filename=\"shop_prices.csv\"");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private void csvImport(HttpExchange exchange) throws IOException {
        String csv = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (csv.isBlank()) {
            respond(exchange, 400, "{\"error\":\"The body must be the CSV text\"}");
            return;
        }
        String by = DashboardActor.of(exchange.getAttribute("auth-username"));
        Optional<Optional<ShopCsv.Applied>> done;
        try {
            done = serverThread.call(() -> changes.importCsv(csv, by));
        } catch (RuntimeException e) {
            LOGGER.error("Shop CSV import from the dashboard failed", e);
            respond(exchange, 500, "{\"error\":\"CSV import failed\"}");
            return;
        }
        if (done.isEmpty()) {
            respond(exchange, 503, "{\"error\":\"The server did not take the import in time; nothing changed\"}");
            return;
        }
        if (done.get().isEmpty()) {
            respond(exchange, 503, "{\"error\":\"Shops are not running\"}");
            return;
        }
        ShopCsv.Applied result = done.get().get();
        JsonObject body = new JsonObject();
        body.addProperty("updated", result.updated());
        body.addProperty("created", result.created());
        body.addProperty("skipped", result.skipped());
        body.addProperty("details", result.details());
        respond(exchange, 200, GSON.toJson(body));
    }

    private void setPrice(HttpExchange exchange, Shops shops) throws IOException {
        JsonObject request;
        try {
            JsonElement parsed = JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            request = parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (JsonParseException e) {
            request = null;
        }
        if (request == null) {
            respond(exchange, 400, "{\"error\":\"The body must be a JSON object\"}");
            return;
        }
        JsonElement keyJson = request.get("signKey");
        String key = keyJson != null && keyJson.isJsonPrimitive() ? keyJson.getAsString() : null;
        if (key == null || key.isBlank()) {
            respond(exchange, 400, "{\"error\":\"signKey required\"}");
            return;
        }
        if (shops.sign(key).isEmpty()) {
            respond(exchange, 404, "{\"error\":\"Shop not found\"}");
            return;
        }
        BigDecimal buy, sell;
        try {
            buy = amount(request, "buyPrice");
            sell = amount(request, "sellPrice");
        } catch (RuntimeException e) {
            respond(exchange, 400, "{\"error\":\"Prices must be numbers of 0 or more\"}");
            return;
        }
        String by = DashboardActor.of(exchange.getAttribute("auth-username"));
        Optional<Optional<SignShop>> done;
        try {
            done = serverThread.call(() -> changes.setPrices(key, buy, sell, by));
        } catch (RuntimeException e) {
            LOGGER.error("Setting shop prices from the dashboard failed", e);
            respond(exchange, 500, "{\"error\":\"Setting the prices failed\"}");
            return;
        }
        if (done.isEmpty()) {
            respond(exchange, 503, "{\"error\":\"The server did not take the change in time; nothing changed\"}");
            return;
        }
        if (done.get().isEmpty()) {
            respond(exchange, 404, "{\"error\":\"Shop not found\"}");
            return;
        }
        SignShop changed = done.get().get();
        JsonObject body = new JsonObject();
        body.addProperty("success", true);
        body.addProperty("signKey", key);
        body.addProperty("buyPrice", changed.buy() != null ? changed.buy().toPlainString() : null);
        body.addProperty("sellPrice", changed.sell() != null ? changed.sell().toPlainString() : null);
        respond(exchange, 200, GSON.toJson(body));
    }

    /** A price from the request, or null when absent (that side stays as it is). */
    private static BigDecimal amount(JsonObject request, String field) {
        if (!request.has(field) || request.get(field).isJsonNull()) return null;
        JsonElement json = request.get(field);
        if (!json.isJsonPrimitive() || json.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("not a number");
        BigDecimal value = new BigDecimal(json.getAsString().trim());
        if (value.signum() < 0) throw new IllegalArgumentException("negative");
        if (!SignText.reasonable(value)) throw new IllegalArgumentException("too large or too precise");
        return value;
    }

    /** A stable order, so pages don't shift between requests. */
    private static List<SignShop> sorted(Collection<SignShop> shops) {
        return shops.stream().sorted(Comparator.comparing(SignShop::key)).toList();
    }

    private static JsonObject json(SignShop s) {
        JsonObject o = new JsonObject();
        o.addProperty("signKey", s.key());
        o.addProperty("ownerName", s.ownerName());
        o.addProperty("ownerUUID", s.owner() != null ? s.owner().toString() : null);
        o.addProperty("itemId", s.item());
        o.addProperty("quantity", s.quantity());
        o.addProperty("buyPrice", s.buy() != null ? s.buy().toPlainString() : null);
        o.addProperty("sellPrice", s.sell() != null ? s.sell().toPlainString() : null);
        o.addProperty("isAdmin", s.admin());
        o.addProperty("shopType", s.admin() ? "SIGN_ADMIN" : "SIGN_PLAYER");
        o.addProperty("totalSales", s.sales().count());
        return o;
    }

    private static void respond(HttpExchange exchange, int code, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
