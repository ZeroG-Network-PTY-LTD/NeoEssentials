package com.zerog.neoessentials.shop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Plain text records of the shops, for people to open without tools. In the folder:
 * <ul>
 *   <li>{@code trades/<day>.log}: every trade with item, amount, price, shop, both sides and the bank transaction
 *   <li>{@code changes/<month>.log}: shops made, removed and changed, and anything an admin should look at
 *   <li>{@code imports/}: one report per import of old shop data, with every record that could not be brought over
 * </ul>
 * Lines are written in order on one background thread, so a slow disk never holds up the game.
 * The bank's own records hold the money side of every trade as well.
 */
final class ShopRecords implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(ShopRecords.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xxx", Locale.ROOT);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT);
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT);

    private final Path folder;
    private final Clock clock;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NeoEssentials-Shop-Records");
        t.setDaemon(true);
        return t;
    });

    ShopRecords(Path folder, Clock clock) {
        this.folder = folder;
        this.clock = clock;
    }

    void trade(String line) {
        Instant now = clock.instant();
        append(folder.resolve("trades").resolve(DAY.format(now.atZone(clock.getZone())) + ".log"), stamp(now, line));
    }

    void change(String line) {
        Instant now = clock.instant();
        append(folder.resolve("changes").resolve(MONTH.format(now.atZone(clock.getZone())) + ".log"), stamp(now, line));
    }

    /**
     * @param broughtOver one line per record carried over
     * @param notes       records carried over with a change
     * @param problems    records that could not be carried over, with the record itself
     */
    void importReport(String what, String source, List<String> broughtOver, List<String> notes, List<String> problems) {
        Instant now = clock.instant();
        StringBuilder text = new StringBuilder();
        text.append("Import of ").append(what).append(" from ").append(source).append('\n')
            .append("Time: ").append(TIME.format(now.atZone(clock.getZone()))).append('\n')
            .append("The old records were only read; they are still there as a backup.\n\n")
            .append("Brought over (").append(broughtOver.size()).append("):\n");
        broughtOver.forEach(l -> text.append("  ").append(oneLine(l)).append('\n'));
        text.append("\nBrought over with a change (").append(notes.size()).append("):\n");
        notes.forEach(l -> text.append("  ").append(oneLine(l)).append('\n'));
        text.append("\nCould not be brought over (").append(problems.size()).append("):\n");
        problems.forEach(l -> text.append("  ").append(oneLine(l)).append('\n'));
        Path file = folder.resolve("imports").resolve(FILE_TIME.format(now.atZone(clock.getZone())) + "-" + what.replace(' ', '_') + ".txt");
        writer.execute(() -> write(file, text.toString()));
        change("Imported " + what + " from " + source + ": " + broughtOver.size() + " brought over, " + notes.size()
            + " with a change, " + problems.size() + " could not be read. See imports/" + file.getFileName());
    }

    private void append(Path file, String line) {
        writer.execute(() -> write(file, line + System.lineSeparator()));
    }

    private static void write(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOGGER.error("Could not write the shop record {}: {}", file, text.strip(), e);
        }
    }

    private String stamp(Instant time, String line) {
        return TIME.format(time.atZone(clock.getZone())) + "  " + oneLine(line);
    }

    /** Text from players can't break a line or fake one. */
    static String oneLine(String text) {
        return text.replace('\r', ' ').replace('\n', ' ');
    }

    /** Waits for the lines queued so far. */
    void flush() {
        try {
            writer.submit(() -> {}).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOGGER.warn("Shop records did not finish writing in time", e);
        }
    }

    @Override public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(30, TimeUnit.SECONDS)) LOGGER.error("Some shop records were not written before shutdown");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
