package com.zerog.neoessentials.crates;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.crates.OldCrateData.Found;
import com.zerog.neoessentials.crates.OldCrateData.OldOpening;
import com.zerog.neoessentials.crates.OldCrateData.Placement;
import com.zerog.neoessentials.storage.DataStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Brings the old crates' data into the journal, once per part: keys, blocks (with their
 * holograms), history. Reads through the DataStore, so JSON, YAML and MySQL installs all work,
 * and only reads: the old records stay as they are, as the backup.
 *
 * <p>Keys and blocks are each one journal line, so a crash can't import half of them. A part
 * counts as done once its {@code import} line is in the journal. Every server has its own journal,
 * so on servers that share a MySQL DataStore each one imports the blocks and the history, which
 * the old code read from the shared store on every server. The keys are the exception: they are
 * goods, so only the first server imports them, and a marker in {@code crate_imports} tells the
 * others. Otherwise each server would hand the same keys out again.
 *
 * <p>Each part writes a report to {@code imports/}, listing what was brought over and every
 * record that could not be read.
 */
public final class CrateImport {
    private static final Logger LOGGER = LoggerFactory.getLogger(CrateImport.class);
    static final String MARKERS = "crate_imports";
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT);

    private final DataStore store;
    private final CrateBook book;
    private final Journal journal;
    private final Path reports;
    private final Clock clock;

    private CrateImport(DataStore store, CrateBook book, Journal journal, Path reports, Clock clock) {
        this.store = store;
        this.book = book;
        this.journal = journal;
        this.reports = reports;
        this.clock = clock;
    }

    /** @throws IOException if the journal can't be written; crates must then stay off */
    public static void run(DataStore store, CrateBook book, Journal journal, Path reports, Clock clock) throws IOException {
        CrateImport i = new CrateImport(store, book, journal, reports, clock);
        String source = "the DataStore (" + store.getClass().getSimpleName() + ")";
        if (i.due("keys", true)) {
            Found<Map<UUID, Map<String, Integer>>> keys = OldCrateData.keys(store.getAll(OldCrateData.KEYS));
            JsonObject data = new JsonObject();
            keys.values().forEach((player, crates) -> {
                JsonObject mine = new JsonObject();
                crates.forEach(mine::addProperty);
                data.add(player.toString(), mine);
            });
            i.done("keys", source + ", " + OldCrateData.KEYS, keys, data, true);
        }
        if (i.due("blocks", false)) {
            Found<Map<String, Placement>> blocks = OldCrateData.blocks(store.getAll(OldCrateData.BLOCKS), store.getAll(OldCrateData.HOLOGRAMS));
            JsonObject data = new JsonObject();
            blocks.values().forEach((pos, p) -> {
                JsonObject o = new JsonObject();
                o.addProperty("crate", p.crate());
                o.addProperty("hologram", p.hologram());
                data.add(pos, o);
            });
            i.done("blocks", source + ", " + OldCrateData.BLOCKS + " and " + OldCrateData.HOLOGRAMS, blocks, data, false);
        }
        if (i.due("history", false)) {
            Found<List<OldOpening>> history = OldCrateData.history(store.getAll(OldCrateData.HISTORY));
            for (OldOpening o : history.values()) {
                if (book.state().hasOldHistory(o.key())) continue;
                Map<String, String> f = new LinkedHashMap<>();
                f.put("old", o.key());
                f.put("player", o.player().toString());
                f.put("crate", o.crate());
                f.put("reward", o.reward());
                f.put("at", o.time().toString());
                journal.write("history.old", f);
            }
            i.done("history", source + ", " + OldCrateData.HISTORY, history, null, false);
        }
    }

    /** Not done here and, for a {@code shared} part, not done by another server sharing the DataStore. */
    private boolean due(String part, boolean shared) throws IOException {
        if (book.state().imported(part)) return false;
        if (!shared) return true;
        JsonObject marker = store.get(MARKERS, part);
        if (marker == null) return true;
        Map<String, String> f = new LinkedHashMap<>();
        f.put("part", part);
        f.put("note", "already imported by a server sharing this DataStore, at " + (marker.has("time") ? marker.get("time").getAsString() : "an unknown time"));
        journal.write("import", f);
        LOGGER.info("Crate import of {}: already done by a server sharing the DataStore, skipped", part);
        return false;
    }

    private void done(String part, String source, Found<?> found, JsonObject data, boolean shared) throws IOException {
        Path report = report(part, source, found);
        Map<String, String> f = new LinkedHashMap<>();
        f.put("part", part);
        f.put("source", source);
        f.put("records", String.valueOf(found.lines().size()));
        f.put("problems", String.valueOf(found.problems().size()));
        f.put("report", report == null ? "could not be written" : reports.getParent().relativize(report).toString().replace('\\', '/'));
        if (data != null) f.put("data", data.toString());
        journal.write("import", f);
        if (shared) {
            JsonObject marker = new JsonObject();
            marker.addProperty("time", clock.instant().toString());
            marker.addProperty("records", found.lines().size());
            if (!store.put(MARKERS, part, marker)) LOGGER.error("Could not save the shared crate import marker for {}", part);
        }
        LOGGER.info("Crate import of {}: {} brought over, {} could not be read{}", part, found.lines().size(), found.problems().size(),
            found.problems().isEmpty() ? "" : " (listed in " + report + ")");
    }

    private Path report(String part, String source, Found<?> found) {
        try {
            Files.createDirectories(reports);
            String base = FILE_TIME.format(clock.instant().atZone(clock.getZone())) + "-" + part;
            Path file = reports.resolve(base + ".txt");
            for (int n = 2; Files.exists(file); n++) file = reports.resolve(base + "-" + n + ".txt");
            List<String> lines = new ArrayList<>();
            lines.add("# Import of crate " + part + " from " + source + ", " + clock.instant() + ".");
            lines.add("# The old data was only read. It is still where it was and stays the backup.");
            lines.add("");
            lines.add("Brought over: " + found.lines().size());
            for (String s : found.lines()) lines.add("  " + oneLine(s));
            lines.add("");
            lines.add("Could not be read, NOT brought over: " + found.problems().size());
            for (String s : found.problems()) lines.add("  " + oneLine(s));
            Files.write(file, lines, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            return file;
        } catch (IOException e) {
            LOGGER.error("Could not write the crate import report for {}: {} brought over, problems {}", part, found.lines().size(), found.problems(), e);
            return null;
        }
    }

    /** Old records can hold any text; line breaks and invisible characters become {@code ?}. */
    private static String oneLine(String text) {
        StringBuilder sb = new StringBuilder();
        text.codePoints().forEach(cp -> {
            int type = Character.getType(cp);
            boolean bad = Character.isISOControl(cp) || type == Character.FORMAT || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR || type == Character.SURROGATE;
            sb.appendCodePoint(bad ? '?' : cp);
        });
        return sb.toString();
    }
}
