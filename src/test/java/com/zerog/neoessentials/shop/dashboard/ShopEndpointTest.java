package com.zerog.neoessentials.shop.dashboard;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zerog.neoessentials.shop.ShopCsv;
import com.zerog.neoessentials.shop.Shops;
import com.zerog.neoessentials.shop.SignShop;
import com.zerog.neoessentials.shop.TestShops;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/** The dashboard's shop changes: the price PUT and the CSV import POST. */
class ShopEndpointTest {
    @TempDir Path dir;

    Shops shops;
    SignShop shop;
    /** What the endpoint asked the shops to change, in order. */
    final List<String> asked = new ArrayList<>();
    boolean serverTakesWork = true;

    final ShopEndpoint.Changes changes = new ShopEndpoint.Changes() {
        @Override public Optional<ShopCsv.Applied> importCsv(String csv, String by) {
            asked.add("import by " + by + ": " + csv.lines().count() + " lines");
            return Optional.of(new ShopCsv.Applied(List.of(), 2, 0, 1, "Updated=2 Created=0 Skipped=1"));
        }

        @Override public Optional<SignShop> setPrices(String key, BigDecimal buy, BigDecimal sell, String by) {
            asked.add("prices of " + key + " by " + by + ": " + buy + " / " + sell);
            return shops.sign(key).map(s -> s.withPrices(buy != null ? buy : s.buy(), sell != null ? sell : s.sell()));
        }
    };

    final ShopEndpoint.ServerThread server = new ShopEndpoint.ServerThread() {
        @Override public <T> Optional<T> call(Supplier<T> work) {
            return serverTakesWork ? Optional.of(work.get()) : Optional.empty();
        }
    };

    @BeforeEach void open() {
        shop = TestShops.playerShop();
        shops = TestShops.with(dir, shop);
    }

    @AfterEach void close() { shops.close(); }

    FakeExchange send(FakeExchange exchange) throws Exception {
        new ShopEndpoint(() -> shops, server, changes).handle(exchange);
        return exchange;
    }

    static FakeExchange put(String body) {
        return new FakeExchange("PUT", "/api/shops/price", body).loggedInAs("alice", true);
    }

    static JsonObject json(FakeExchange exchange) {
        return JsonParser.parseString(exchange.answer()).getAsJsonObject();
    }

    // PUT /api/shops/price

    @Test void aPriceChangeIsMadeAndTheNewPricesComeBack() throws Exception {
        FakeExchange done = send(put("{\"signKey\":\"" + shop.key() + "\",\"buyPrice\":\"30\",\"sellPrice\":12.5}"));
        assertEquals(200, done.status(), done.answer());
        JsonObject body = json(done);
        assertTrue(body.get("success").getAsBoolean());
        assertEquals("30", body.get("buyPrice").getAsString());
        assertEquals("12.5", body.get("sellPrice").getAsString());
        assertEquals(List.of("prices of " + shop.key() + " by dashboard:alice: 30 / 12.5"), asked);
    }

    @Test void aMissingSideStaysAsItIs() throws Exception {
        FakeExchange done = send(put("{\"signKey\":\"" + shop.key() + "\",\"buyPrice\":40}"));
        assertEquals(200, done.status(), done.answer());
        assertEquals("40", json(done).get("buyPrice").getAsString());
        assertEquals("10", json(done).get("sellPrice").getAsString(), "the sell price was not sent");
        assertEquals(List.of("prices of " + shop.key() + " by dashboard:alice: 40 / null"), asked);
    }

    @Test void onlyAdminsMayChangePrices() throws Exception {
        FakeExchange viewer = new FakeExchange("PUT", "/api/shops/price", "{\"signKey\":\"" + shop.key() + "\",\"buyPrice\":1}")
            .loggedInAs("bob", false);
        assertEquals(403, send(viewer).status());
        assertEquals(List.of(), asked);
    }

    @Test void badRequestsChangeNothing() throws Exception {
        assertEquals(400, send(put("not json")).status());
        assertEquals(400, send(put("[1,2]")).status(), "not an object");
        assertEquals(400, send(put("{\"buyPrice\":1}")).status(), "no signKey");
        assertEquals(400, send(put("{\"signKey\":{},\"buyPrice\":1}")).status(), "signKey is not text");
        assertEquals(400, send(put("{\"signKey\":\"" + shop.key() + "\",\"buyPrice\":-1}")).status(), "negative");
        assertEquals(400, send(put("{\"signKey\":\"" + shop.key() + "\",\"buyPrice\":\"cheap\"}")).status(), "not a number");
        assertEquals(400, send(put("{\"signKey\":\"" + shop.key() + "\",\"buyPrice\":true}")).status(), "a boolean");
        assertEquals(404, send(put("{\"signKey\":\"nowhere\",\"buyPrice\":1}")).status());
        assertEquals(List.of(), asked);
    }

    /** Before, the answer was "success" before the change ran, and a change the server never ran still said so. */
    @Test void aChangeTheServerDoesNotTakeSaysSo() throws Exception {
        serverTakesWork = false;
        FakeExchange done = send(put("{\"signKey\":\"" + shop.key() + "\",\"buyPrice\":30}"));
        assertEquals(503, done.status());
        assertTrue(json(done).get("error").getAsString().contains("nothing changed"));
    }

    @Test void aShopRemovedBeforeTheChangeRanIsNotFound() throws Exception {
        ShopEndpoint.Changes gone = new ShopEndpoint.Changes() {
            @Override public Optional<ShopCsv.Applied> importCsv(String csv, String by) { return Optional.empty(); }
            @Override public Optional<SignShop> setPrices(String key, BigDecimal buy, BigDecimal sell, String by) { return Optional.empty(); }
        };
        FakeExchange exchange = put("{\"signKey\":\"" + shop.key() + "\",\"buyPrice\":30}");
        new ShopEndpoint(() -> shops, server, gone).handle(exchange);
        assertEquals(404, exchange.status());
    }

    @Test void whileShopsAreOffNothingIsChanged() throws Exception {
        FakeExchange exchange = put("{\"signKey\":\"" + shop.key() + "\",\"buyPrice\":30}");
        new ShopEndpoint(() -> null, server, changes).handle(exchange);
        assertEquals(503, exchange.status());
        assertEquals(List.of(), asked);
    }

    // POST /api/shops/csv/import

    @Test void aCsvImportReportsWhatChanged() throws Exception {
        String csv = "item_id,buy_price,sell_price,quantity,shop_type,owner_name,sign_x,sign_y,sign_z,total_sales\n"
            + "minecraft:diamond,30,12,16,player,Alice,-1,154,7,50\n";
        FakeExchange done = send(new FakeExchange("POST", "/api/shops/csv/import", csv).loggedInAs("apikey:laravel", true));
        assertEquals(200, done.status(), done.answer());
        JsonObject body = json(done);
        assertEquals(2, body.get("updated").getAsInt());
        assertEquals(0, body.get("created").getAsInt());
        assertEquals(1, body.get("skipped").getAsInt());
        assertEquals("Updated=2 Created=0 Skipped=1", body.get("details").getAsString());
        assertEquals(List.of("import by dashboard:apikey:laravel: 2 lines"), asked);
    }

    @Test void aCsvImportNeedsAnAdminAndABody() throws Exception {
        assertEquals(403, send(new FakeExchange("POST", "/api/shops/csv/import", "a,b\n").loggedInAs("bob", false)).status());
        assertEquals(400, send(new FakeExchange("POST", "/api/shops/csv/import", "  ").loggedInAs("alice", true)).status());
        assertEquals(List.of(), asked);
    }

    @Test void aCsvImportTheServerDoesNotTakeSaysSo() throws Exception {
        serverTakesWork = false;
        FakeExchange done = send(new FakeExchange("POST", "/api/shops/csv/import", "a,b\n").loggedInAs("alice", true));
        assertEquals(503, done.status());
    }

    @Test void aCsvImportWhileShopsStoppedSaysSo() throws Exception {
        ShopEndpoint.Changes stopped = new ShopEndpoint.Changes() {
            @Override public Optional<ShopCsv.Applied> importCsv(String csv, String by) { return Optional.empty(); }
            @Override public Optional<SignShop> setPrices(String key, BigDecimal buy, BigDecimal sell, String by) { return Optional.empty(); }
        };
        FakeExchange exchange = new FakeExchange("POST", "/api/shops/csv/import", "a,b\n").loggedInAs("alice", true);
        new ShopEndpoint(() -> shops, server, stopped).handle(exchange);
        assertEquals(503, exchange.status());
    }

    @Test void readsStillWork() throws Exception {
        FakeExchange list = send(new FakeExchange("GET", "/api/shops/list?page=1&size=10", "").loggedInAs("bob", false));
        assertEquals(200, list.status());
        assertEquals(1, json(list).get("total").getAsInt());
        assertEquals(shop.key(), json(list).getAsJsonArray("shops").get(0).getAsJsonObject().get("signKey").getAsString());
    }
}
