package com.zerog.neoessentials.shop.dashboard;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.zerog.neoessentials.shop.NpcShop;
import com.zerog.neoessentials.shop.ShopCsv;
import com.zerog.neoessentials.shop.ShopDashboard;
import com.zerog.neoessentials.shop.Shops;
import com.zerog.neoessentials.shop.SignShop;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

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
 * Reads use the shops' immutable records from this thread; changes run on the server thread.
 * Anything but GET needs an admin login.
 */
public class ShopEndpoint implements HttpHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger(ShopEndpoint.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        if (!"GET".equalsIgnoreCase(method) && !Boolean.TRUE.equals(exchange.getAttribute("auth-admin"))) {
            respond(exchange, 403, "{\"success\":false,\"error\":\"Admin access required\"}");
            return;
        }
        Shops shops = Shops.get();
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
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            respond(exchange, 503, "{\"error\":\"Server not ready\"}");
            return;
        }
        String by = "the dashboard (" + exchange.getRemoteAddress() + ")";
        ShopCsv.Applied result;
        try {
            result = CompletableFuture.supplyAsync(() -> ShopDashboard.importCsv(csv, by), server).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOGGER.error("Shop CSV import from the dashboard failed or timed out", e);
            respond(exchange, 500, "{\"error\":\"CSV import failed or timed out\"}");
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("updated", result.updated());
        body.addProperty("created", result.created());
        body.addProperty("skipped", result.skipped());
        body.addProperty("details", result.details());
        respond(exchange, 200, GSON.toJson(body));
    }

    private void setPrice(HttpExchange exchange, Shops shops) throws IOException {
        JsonObject request = GSON.fromJson(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), JsonObject.class);
        String key = request != null && request.has("signKey") ? request.get("signKey").getAsString() : null;
        if (key == null) {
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
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            respond(exchange, 503, "{\"error\":\"Server not ready\"}");
            return;
        }
        String by = "the dashboard (" + exchange.getRemoteAddress() + ")";
        server.execute(() -> ShopDashboard.setPrices(key, buy, sell, by));
        JsonObject body = new JsonObject();
        body.addProperty("success", true);
        body.addProperty("signKey", key);
        respond(exchange, 200, GSON.toJson(body));
    }

    /** A price from the request, or null when absent (that side stays as it is). */
    private static BigDecimal amount(JsonObject request, String field) {
        if (!request.has(field) || request.get(field).isJsonNull()) return null;
        BigDecimal value = new BigDecimal(request.get(field).getAsString());
        if (value.signum() < 0) throw new IllegalArgumentException("negative");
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
