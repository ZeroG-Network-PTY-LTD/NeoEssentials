package com.zerog.neoessentials.shop;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.util.Place;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The shops' own records: the store format, CSV, confirmations and the text logs. */
class ShopDataTest {
    static final UUID ALICE = UUID.fromString("66930b52-7e99-350e-a698-19d8238f7911");
    static final Place SIGN = new Place("minecraft:overworld", -1, 154, 7);

    static SignShop playerShop() {
        return new SignShop(SIGN, ALICE, "Alice", 16, new BigDecimal("25"), new BigDecimal("10"), "minecraft:diamond", null,
            new Place("minecraft:overworld", -1, 153, 7), null, new SignShop.Hologram(true, 1, 1, 1),
            new Sales(50, new BigDecimal("1250.50"), 1792284922404L), 3);
    }

    static SignShop adminShop(String item, int x) {
        return new SignShop(new Place("minecraft:overworld", x, 64, 0), null, SignShop.ADMIN_NAME, 1, new BigDecimal("10"), new BigDecimal("5"),
            item, "{\"minecraft:damage\":3}", null, null, SignShop.Hologram.OFF, Sales.NONE, 0);
    }

    // Store format

    @Test void signShopsSurviveTheStore() {
        SignShop shop = playerShop();
        assertEquals(shop, ShopJson.readSign(ShopJson.write(shop)));
        SignShop admin = adminShop("minecraft:netherite_sword", 3);
        assertEquals(admin, ShopJson.readSign(ShopJson.write(admin)));
        SignShop command = new SignShop(SIGN, null, SignShop.ADMIN_NAME, 1, new BigDecimal("500"), null, null, null, null,
            new SignShop.CommandSale(List.of("say {player}", "give {player} diamond"), true, "shop.vip", "VIP"), SignShop.Hologram.OFF,
            Sales.NONE, 0);
        assertEquals(command, ShopJson.readSign(ShopJson.write(command)));
        assertEquals(shop.withItem(null, null), ShopJson.readSign(ShopJson.write(shop.withItem(null, null))));
    }

    @Test void linkedNeighboursSurviveTheStore() {
        Place hopper = new Place("minecraft:overworld", -1, 152, 7);
        Place pipe = new Place("minecraft:overworld", 0, 153, 7);
        SignShop shop = playerShop().withNeighbours(List.of(new SignShop.Neighbour(hopper, "minecraft:hopper", true),
            new SignShop.Neighbour(pipe, "pipez:item_pipe", false)));
        assertEquals(shop, ShopJson.readSign(ShopJson.write(shop)));
        assertTrue(shop.neighbourAt(hopper).orElseThrow().linked());
        assertTrue(ShopJson.readSign(ShopJson.write(shop)).withPrices(null, BigDecimal.ONE).neighbourAt(pipe).isPresent(),
            "changes to a shop keep its neighbours");
        assertFalse(ShopJson.write(playerShop()).has("neighbours"), "shops without any write nothing new");
    }

    @Test void recordsFromBeforeLinksLoadWithNone() {
        JsonObject old = ShopJson.write(playerShop());
        old.remove("neighbours");
        assertEquals(List.of(), ShopJson.readSign(old).neighbours());
        assertEquals(playerShop(), ShopJson.readSign(old));
    }

    @Test void anUnreadableNeighbourCostsOnlyThatLink() {
        JsonObject record = ShopJson.write(playerShop().withNeighbours(List.of(
            new SignShop.Neighbour(new Place("minecraft:overworld", -1, 152, 7), "minecraft:hopper", true))));
        JsonObject broken = new JsonObject();
        broken.addProperty("pos", "nonsense");
        record.getAsJsonArray("neighbours").add(broken);
        SignShop read = ShopJson.readSign(record);
        assertEquals(1, read.neighbours().size());
        assertEquals("minecraft:hopper", read.neighbours().get(0).block());
    }

    @Test void npcShopsSurviveTheStore() {
        NpcShop shop = new NpcShop(UUID.randomUUID(), UUID.randomUUID(), "Smith", ALICE, new NpcShop.Spot("minecraft:overworld", 1.5, 64, -2.25),
            "minecraft:villager", true, List.of(
                NpcShop.Listing.item("minecraft:iron_ingot", null, new BigDecimal("5"), new BigDecimal("2.5"), 8),
                NpcShop.Listing.item("minecraft:apple", "{\"minecraft:rarity\":\"epic\"}", null, new BigDecimal("1"), 1).withName("&aApple"),
                NpcShop.Listing.command("minecraft:paper", new BigDecimal("50"), "fly {player}").withPermission("shop.fly").withRunAsPlayer(true)),
            true, new Sales(3, new BigDecimal("12.34"), 99));
        assertEquals(shop, ShopJson.readNpc(ShopJson.write(shop)));
        NpcShop bare = new NpcShop(UUID.randomUUID(), null, "Bare", null, new NpcShop.Spot("minecraft:the_end", 0, 0, 0), null, false,
            List.of(), true, Sales.NONE);
        assertEquals(bare, ShopJson.readNpc(ShopJson.write(bare)));
    }

    @Test void unreadableRecordsAreRefusedNotGuessed() {
        JsonObject broken = ShopJson.write(playerShop());
        broken.remove("sign");
        assertThrows(IllegalArgumentException.class, () -> ShopJson.readSign(broken));
    }

    @Test void hologramOffsetsStayWithinSixteenBlocks() {
        assertEquals(new SignShop.Hologram(true, 16, -16, 0), new SignShop.Hologram(true, 40, -99, Double.NaN));
    }

    @Test void placesReadTheirKeys() {
        assertEquals(SIGN, Place.parse("minecraft:overworld@-1,154,7").orElseThrow());
        assertEquals(new Place("neoessentials:csvimport/minecraft:dirt", 0, 0, 0),
            Place.parse("neoessentials:csvimport/minecraft:dirt@0,0,0").orElseThrow());
        assertTrue(Place.parse("nonsense").isEmpty());
        assertTrue(Place.parse("minecraft:overworld@1,2").isEmpty());
    }

    // CSV

    @Test void csvRoundTrip() {
        String csv = ShopCsv.export(List.of(playerShop(), adminShop("minecraft:dirt", 1)));
        assertTrue(csv.startsWith(ShopCsv.HEADER + "\n"));
        assertTrue(csv.contains("minecraft:diamond,25,10,16,SIGN_PLAYER,Alice,-1,154,7,50"));
        ShopCsv.Rows rows = ShopCsv.parse(csv);
        assertEquals(2, rows.rows().size());
        assertTrue(rows.skipped().isEmpty());
        assertEquals(new ShopCsv.Row("minecraft:dirt", new BigDecimal("10"), new BigDecimal("5"), 1, "SIGN_ADMIN", "Admin Shop"), rows.rows().get(1));
    }

    @Test void csvExportWritesEveryShopKind() {
        SignShop command = new SignShop(new Place("minecraft:overworld", 5, 64, 5), null, SignShop.ADMIN_NAME, 1, new BigDecimal("500"),
            null, null, null, null, new SignShop.CommandSale(List.of("say {player}"), false, null, "VIP"), SignShop.Hologram.OFF, Sales.NONE, 0);
        SignShop waiting = playerShop().withItem(null, null);
        String csv = ShopCsv.export(List.of(playerShop(), adminShop("minecraft:dirt", 1), command, waiting));
        assertEquals(5, csv.split("\n").length, "the header and one row per shop, none left out");
        assertTrue(csv.contains(",500,,1,SIGN_ADMIN,Admin Shop,5,64,5,0"), "a command shop has a row with no item");
    }

    @Test void csvMessagesShowTheFolder(@TempDir Path server) {
        assertEquals("config/neoessentials/shop_prices.csv",
            ShopCsv.shown(Path.of("config", "neoessentials", "shop_prices.csv"), Path.of("")));
        assertEquals("config/neoessentials/shop_prices.csv",
            ShopCsv.shown(server.resolve("config").resolve("neoessentials").resolve("shop_prices.csv"), server));
        Path outside = server.resolveSibling("elsewhere").resolve("prices.csv");
        assertEquals(outside.toAbsolutePath().normalize().toString().replace('\\', '/'), ShopCsv.shown(outside, server),
            "a file outside the server folder shows its full path");
    }

    @Test void csvReadsQuotesAndReportsBadRows() {
        ShopCsv.Rows rows = ShopCsv.parse("item_id,buy_price,sell_price,quantity\n"
            + "minecraft:stone,,2,1,SIGN_ADMIN,\"Shop, the best\"\n"
            + "minecraft:dirt,abc,1,1\n"
            + "minecraft:sand,1,1\n"
            + "minecraft:gravel,-1,1,1\n");
        assertEquals(1, rows.rows().size());
        assertNull(rows.rows().get(0).buy(), "a blank price leaves that side alone");
        assertEquals("Shop, the best", rows.rows().get(0).ownerName());
        assertEquals(3, rows.skipped().size());
    }

    @Test void csvImportSetsPricesByItem() {
        SignShop admin = adminShop("minecraft:dirt", 1);
        SignShop secondAdmin = adminShop("minecraft:dirt", 2);
        SignShop player = playerShop();
        List<ShopCsv.Row> rows = List.of(
            new ShopCsv.Row("minecraft:dirt", new BigDecimal("1"), null, 1, "", ""),
            new ShopCsv.Row("minecraft:diamond", null, new BigDecimal("12"), 16, "SIGN_PLAYER", "Alice"),
            new ShopCsv.Row("minecraft:emerald", new BigDecimal("3"), null, 4, "SIGN_ADMIN", ""),
            new ShopCsv.Row("minecraft:gold_ingot", new BigDecimal("3"), null, 4, "SIGN_PLAYER", ""));

        ShopCsv.Applied plain = ShopCsv.apply(rows, List.of(admin, secondAdmin, player), false);
        assertEquals(2, plain.updated());
        assertEquals(0, plain.created());
        assertEquals(2, plain.skipped());
        assertEquals("Updated=2 Created=0 Skipped=2", plain.details());
        assertEquals(List.of(admin.withPrices(new BigDecimal("1"), admin.sell()), player.withPrices(player.buy(), new BigDecimal("12"))),
            plain.changed(), "only the first admin shop for an item changes");

        ShopCsv.Applied create = ShopCsv.apply(rows, List.of(admin, player), true);
        assertEquals(1, create.created());
        assertEquals("Updated=2 Created=1 Skipped=1 (new: minecraft:emerald)", create.details());
        SignShop made = create.changed().get(2);
        assertTrue(made.admin());
        assertEquals("neoessentials:csvimport/minecraft:emerald@0,0,0", made.key());
        assertEquals(4, made.quantity());
    }

    // Confirmations

    @Test void aCostlyBuyNeedsTheSameClickTwiceWithinFiveSeconds() {
        Confirmations c = new Confirmations();
        assertFalse(c.confirmed(ALICE, "shop:16", 1000));
        assertFalse(c.confirmed(ALICE, "other:1", 2000), "another shop does not confirm the first");
        assertTrue(c.confirmed(ALICE, "other:1", 3000));
        assertFalse(c.confirmed(ALICE, "other:1", 3001), "used up");
        assertFalse(c.confirmed(ALICE, "shop:16", 10_000));
        assertFalse(c.confirmed(ALICE, "shop:16", 10_000 + Confirmations.WINDOW_MS + 1), "too late asks again");
        assertTrue(c.confirmed(ALICE, "shop:16", 10_000 + Confirmations.WINDOW_MS + 2));
    }

    @Test void aConfirmationHoldsOnlyForTheSameTerms() {
        Confirmations c = new Confirmations();
        String first = Confirmations.key("shop:10:minecraft:diamond:null", new java.math.BigDecimal("100"));
        assertFalse(c.confirmed(ALICE, first, 1000));
        String dearer = Confirmations.key("shop:10:minecraft:diamond:null", new java.math.BigDecimal("100000"));
        assertFalse(c.confirmed(ALICE, dearer, 2000), "a price changed between the clicks asks again");
        String dirt = Confirmations.key("shop:10:minecraft:dirt:null", new java.math.BigDecimal("100000"));
        assertFalse(c.confirmed(ALICE, dirt, 3000), "an item changed between the clicks asks again");
        assertTrue(c.confirmed(ALICE, dirt, 4000));
        assertEquals(Confirmations.key("a", new java.math.BigDecimal("100")), Confirmations.key("a", new java.math.BigDecimal("100.00")));
    }

    // Text records

    @Test void recordsAreOneLineEachInDailyFiles(@TempDir Path dir) throws IOException {
        Clock clock = Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneOffset.UTC);
        ShopRecords records = new ShopRecords(dir, clock);
        records.trade("Alice bought 16x minecraft:diamond for $25.00 from Bob");
        records.trade("a sneaky\nfake line");
        records.change("made a shop");
        records.close();
        List<String> trades = Files.readAllLines(dir.resolve("trades/2026-12-17.log"));
        assertEquals(2, trades.size());
        assertEquals("2026-12-17 12:00:00 +00:00  Alice bought 16x minecraft:diamond for $25.00 from Bob", trades.get(0));
        assertTrue(trades.get(1).endsWith("a sneaky fake line"));
        assertTrue(Files.readString(dir.resolve("changes/2026-12.log")).contains("made a shop"));
    }
}
