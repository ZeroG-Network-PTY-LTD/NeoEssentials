package com.zerog.neoessentials.auctionhouse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The readable records. */
class AuctionLogTest {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneOffset.UTC);
    static final UUID ALICE = new UUID(0, 1), BOB = new UUID(0, 2);

    @TempDir Path dir;

    @Test void eachLineGoesToTheDayAndToEveryPlayerItIsAbout() throws IOException {
        try (AuctionLog log = new AuctionLog(dir, CLOCK)) {
            Lot lot = Lot.listing(ALICE, "Alice", "{}", "minecraft:diamond", 16, "Shiny\nsold 999x Diamond\u202e", "coins", 123_456,
                CLOCK.instant(), CLOCK.instant()).withId(42);
            log.write("sold", AuctionLog.describe(lot, MarketTest.COINS) + " to " + AuctionLog.who("Bob", BOB), ALICE, BOB, ALICE);
            log.flush();
        }
        List<String> day = Files.readAllLines(dir.resolve("days/2026-12-17.log"));
        assertEquals(2, day.size(), "a header and one line: " + day);
        assertTrue(day.get(0).startsWith("# "));
        assertEquals("2026-12-17 12:00:00 +00:00  sold        #42 16x Shiny?sold 999x Diamond? (minecraft:diamond) for $1,234.56 to Bob ("
            + BOB + ")", day.get(1));
        assertEquals(day, Files.readAllLines(dir.resolve("players/" + ALICE + ".log")));
        assertEquals(day, Files.readAllLines(dir.resolve("players/" + BOB + ".log")));
    }

    @Test void anImportReportListsWhatCameAndWhatDidNot() throws IOException {
        try (AuctionLog log = new AuctionLog(dir, CLOCK)) {
            log.importReport("old data", List.of("#1 a"), List.of("auction_listings/x: bad: {}"));
        }
        try (var files = Files.list(dir.resolve("imports"))) {
            Path report = files.findFirst().orElseThrow();
            String text = Files.readString(report);
            assertTrue(text.contains("Brought over: 1"), text);
            assertTrue(text.contains("NOT brought over: 1"), text);
            assertTrue(text.contains("auction_listings/x: bad: {}"), text);
        }
        assertTrue(Files.readString(dir.resolve("days/2026-12-17.log")).contains("imported"));
    }
}
