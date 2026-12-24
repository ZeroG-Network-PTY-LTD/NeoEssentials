package com.zerog.neoessentials.auctionhouse;

import com.zerog.neoessentials.bank.Currency;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Plain text records of the auction house, for people to open without tools. In the folder:
 *
 * <ul>
 *   <li>{@code days/<day>.log}: every listing, sale, cancellation, expiry, collection and problem
 *   <li>{@code players/<uuid>.log}: the same lines, for each player they are about
 *   <li>{@code imports/}: one report per import of old data, problems included
 * </ul>
 *
 * <p>Written on a background thread about four times a second, so a slow disk never holds up a
 * click. The lots themselves are in the store; these files are the readable account of them, and
 * what was still queued when the server crashed is not in them. Nothing here is ever deleted.
 */
public final class AuctionLog implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionLog.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xxx", Locale.ROOT);
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT);

    private final Path folder;
    private final Clock clock;
    private final Queue<Entry> queue = new ConcurrentLinkedQueue<>();
    private final ScheduledExecutorService writer;

    private record Entry(Instant time, String event, String text, List<UUID> players) {}

    public AuctionLog(Path folder, Clock clock) {
        this.folder = folder;
        this.clock = clock;
        this.writer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "NeoEssentials-Auction-Records");
            t.setDaemon(true);
            return t;
        });
        writer.scheduleWithFixedDelay(this::drain, 250, 250, TimeUnit.MILLISECONDS);
    }

    /**
     * Adds a line to today's log and to the log of each player it is about.
     *
     * @param event one word: listed, sold, cancelled, expired, collected, returned, problem
     */
    public void write(String event, String text, UUID... players) {
        List<UUID> about = new ArrayList<>();
        for (UUID p : players) if (p != null && !about.contains(p)) about.add(p);
        queue.add(new Entry(clock.instant(), event, text, about));
    }

    /** {@code #42 16x Diamond (minecraft:diamond) for $1,000.00}, for log lines. */
    public static String describe(Lot lot, Currency currency) {
        String price = currency != null && currency.id().equals(lot.currency()) ? currency.format(lot.price()) : lot.price() + " " + lot.currency() + " units";
        return "#" + lot.id() + " " + lot.count() + "x " + lot.itemName() + " (" + lot.itemId() + ") for " + price;
    }

    /** A player for log lines: {@code Alice (uuid)}. */
    public static String who(String name, UUID uuid) {
        return name + " (" + uuid + ")";
    }

    /** Writes a report of an import from the old data right away, and a line in today's log. */
    public void importReport(String source, List<String> broughtOver, List<String> problems) {
        Instant now = clock.instant();
        try {
            Path dir = Files.createDirectories(folder.resolve("imports"));
            Path file = dir.resolve(FILE_TIME.format(now.atZone(clock.getZone())) + "-auction.txt");
            for (int i = 2; Files.exists(file); i++) file = dir.resolve(FILE_TIME.format(now.atZone(clock.getZone())) + "-auction-" + i + ".txt");
            List<String> lines = new ArrayList<>();
            lines.add("# Import of the old auction house from " + source + ", " + TIME.format(now.atZone(clock.getZone())) + ".");
            lines.add("# The old data was only read. It is still where it was and stays the backup.");
            lines.add("");
            lines.add("Brought over: " + broughtOver.size());
            for (String s : broughtOver) lines.add("  " + clean(s, 2000));
            lines.add("");
            lines.add("Could not be read, NOT brought over: " + problems.size());
            for (String s : problems) lines.add("  " + clean(s, 20000));
            Files.write(file, lines, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            write("imported", broughtOver.size() + " lots brought over from " + source + ", " + problems.size()
                + " records could not be read. See imports/" + file.getFileName());
        } catch (IOException e) {
            LOGGER.error("Could not write the auction import report: {} brought over, problems {}", broughtOver.size(), problems, e);
        }
    }

    private void drain() {
        Map<Path, List<String>> lines = new LinkedHashMap<>();
        for (Entry e; (e = queue.poll()) != null; ) {
            String line = TIME.format(e.time().atZone(clock.getZone())) + "  " + pad(clean(e.event(), 20), 10) + "  " + clean(e.text(), 4000);
            lines.computeIfAbsent(folder.resolve("days").resolve(e.time().atZone(clock.getZone()).toLocalDate() + ".log"), f -> new ArrayList<>()).add(line);
            for (UUID p : e.players()) lines.computeIfAbsent(folder.resolve("players").resolve(p + ".log"), f -> new ArrayList<>()).add(line);
        }
        lines.forEach((file, text) -> {
            try {
                Files.createDirectories(file.getParent());
                boolean fresh = !Files.exists(file);
                try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                    if (fresh) {
                        w.write("# Auction house records. Times are in " + clock.getZone() + ". Prices are what the buyer pays.");
                        w.newLine();
                    }
                    for (String line : text) {
                        w.write(line);
                        w.newLine();
                    }
                }
            } catch (IOException e) {
                // The lots are safe in the store; only the readable copy misses these lines.
                LOGGER.error("Could not write the auction records to {}, these lines are only in the server log: {}", file, text, e);
            }
        });
    }

    /** Waits until everything queued so far is written. */
    public void flush() {
        try {
            writer.submit(this::drain).get(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            LOGGER.warn("The auction records did not finish writing in time", e);
        }
    }

    @Override public void close() {
        flush();
        writer.shutdown();
    }

    /** One line, no control or direction characters, so a player's item name can't fake a line. */
    static String clean(String text, int max) {
        StringBuilder sb = new StringBuilder();
        text.codePoints().limit(max + 1L).forEach(cp -> {
            int type = Character.getType(cp);
            boolean bad = Character.isISOControl(cp) || type == Character.FORMAT || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR || type == Character.SURROGATE || type == Character.UNASSIGNED;
            sb.appendCodePoint(bad ? '?' : cp);
        });
        if (sb.codePointCount(0, sb.length()) > max) return sb.substring(0, sb.offsetByCodePoints(0, max)) + "...";
        return sb.toString();
    }

    private static String pad(String text, int width) {
        return text.length() >= width ? text : text + " ".repeat(width - text.length());
    }
}
