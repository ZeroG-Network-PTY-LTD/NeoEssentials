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
import java.nio.file.StandardCopyOption;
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
 * goods, so only one server may import them, or each would hand the same keys out again.
 *
 * <p>That server is the one that creates the marker {@code crate_imports/keys} first, in one step
 * ({@link DataStore#create}), as {@code "state": "claimed"} with a random token. It keeps the
 * token in {@code import-claim-keys.txt} in its own crate folder, written before the claim, so
 * after a crash it knows the claim is its own and finishes the import. Then the marker becomes
 * {@code "done"}. Another server that finds a claimed marker skips the keys for now and checks
 * again at its next start; one that finds it done notes that in its journal.
 *
 * <p>A read that fails (a collection that can't be read, a marker that can't be read) throws, and
 * the crates stay off until the next start, which runs the part again. It never counts as "no
 * old data". Each part writes a report to {@code imports/}, listing what was brought over and
 * every record that could not be read.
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

    /** Who may import a part shared by servers that share the DataStore. */
    private enum Claim { OURS, DONE_ELSEWHERE, BUSY_ELSEWHERE }

    /**
     * @throws IOException if old data or a marker can't be read, or the journal can't be written;
     *                     crates must then stay off, and the next start runs the part again
     */
    public static void run(DataStore store, CrateBook book, Journal journal, Path reports, Clock clock) throws IOException {
        CrateImport i = new CrateImport(store, book, journal, reports, clock);
        String source = "the DataStore (" + store.getClass().getSimpleName() + ")";
        if (book.state().imported("keys")) {
            i.finishClaimIfLeft("keys");
        } else {
            Found<Map<UUID, Map<String, Integer>>> keys = OldCrateData.keys(store.readAll(OldCrateData.KEYS));
            switch (i.claim("keys")) {
                case OURS -> {
                    JsonObject data = new JsonObject();
                    keys.values().forEach((player, crates) -> {
                        JsonObject mine = new JsonObject();
                        crates.forEach(mine::addProperty);
                        data.add(player.toString(), mine);
                    });
                    i.done("keys", source + ", " + OldCrateData.KEYS, keys, data);
                    i.finishClaim("keys", keys.lines().size());
                }
                case DONE_ELSEWHERE -> i.doneElsewhere("keys");
                case BUSY_ELSEWHERE -> LOGGER.warn("Crate import of keys: another server sharing the DataStore claimed it and has not"
                    + " finished. Skipped here, checked again at the next start. If no other server is starting and one stopped"
                    + " halfway, that one finishes at its next start; if it is gone for good, delete the record keys in {} and restart.",
                    MARKERS);
            }
        }
        if (!book.state().imported("blocks")) {
            Found<Map<String, Placement>> blocks = OldCrateData.blocks(store.readAll(OldCrateData.BLOCKS), store.readAll(OldCrateData.HOLOGRAMS));
            JsonObject data = new JsonObject();
            blocks.values().forEach((pos, p) -> {
                JsonObject o = new JsonObject();
                o.addProperty("crate", p.crate());
                o.addProperty("hologram", p.hologram());
                data.add(pos, o);
            });
            i.done("blocks", source + ", " + OldCrateData.BLOCKS + " and " + OldCrateData.HOLOGRAMS, blocks, data);
        }
        if (!book.state().imported("history")) {
            Found<List<OldOpening>> history = OldCrateData.history(store.readAll(OldCrateData.HISTORY));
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
            i.done("history", source + ", " + OldCrateData.HISTORY, history, null);
        }
    }

    /**
     * Claims a shared part for this server, or finds who has it. A marker without a state was
     * written when the import was done, before claims existed.
     */
    private Claim claim(String part) throws IOException {
        String mine = claimToken(part);
        JsonObject marker = store.read(MARKERS, part);
        if (marker == null) {
            String token = mine != null ? mine : UUID.randomUUID().toString();
            // Kept before claiming, so a crash right after the claim still knows it is ours.
            keepClaimToken(part, token);
            JsonObject claim = new JsonObject();
            claim.addProperty("state", "claimed");
            claim.addProperty("token", token);
            claim.addProperty("time", clock.instant().toString());
            if (store.create(MARKERS, part, claim)) return Claim.OURS;
            marker = store.read(MARKERS, part);
            if (marker == null) throw new IOException("the marker " + MARKERS + "/" + part + " was neither created nor found");
            mine = token;
        }
        if (mine != null && mine.equals(text(marker, "token"))) return Claim.OURS;
        return "claimed".equals(text(marker, "state")) ? Claim.BUSY_ELSEWHERE : Claim.DONE_ELSEWHERE;
    }

    /** Marks this server's claim done, so the others stop waiting. A failure is repaired at the next start. */
    private void finishClaim(String part, int records) {
        String token = claimToken(part);
        JsonObject marker = new JsonObject();
        marker.addProperty("state", "done");
        if (token != null) marker.addProperty("token", token);
        marker.addProperty("time", clock.instant().toString());
        marker.addProperty("records", records);
        try {
            if (!store.put(MARKERS, part, marker)) throw new IOException("the store refused it");
            store.flush();
            Files.deleteIfExists(claimFile(part));
        } catch (IOException e) {
            LOGGER.error("Crate import of {}: imported here, but the shared marker {}/{} could not be set to done ({}). Other servers"
                + " skip the {} until it is; this server tries again at its next start.", part, MARKERS, part, e.getMessage(), part);
        }
    }

    /** After a crash or a failed save between the import and {@link #finishClaim}: finish it now. */
    private void finishClaimIfLeft(String part) throws IOException {
        String token = claimToken(part);
        if (token == null) return;
        JsonObject marker = store.read(MARKERS, part);
        if (marker != null && token.equals(text(marker, "token")) && "claimed".equals(text(marker, "state"))) {
            finishClaim(part, marker.has("records") ? marker.get("records").getAsInt() : 0);
        } else {
            Files.deleteIfExists(claimFile(part));
        }
    }

    private void doneElsewhere(String part) throws IOException {
        JsonObject marker = store.read(MARKERS, part);
        Map<String, String> f = new LinkedHashMap<>();
        f.put("part", part);
        f.put("note", "already imported by a server sharing this DataStore, at "
            + (marker != null && marker.has("time") ? marker.get("time").getAsString() : "an unknown time"));
        journal.write("import", f);
        LOGGER.info("Crate import of {}: already done by a server sharing the DataStore, skipped", part);
    }

    private Path claimFile(String part) { return reports.resolveSibling("import-claim-" + part + ".txt"); }

    private String claimToken(String part) {
        try {
            Path file = claimFile(part);
            if (!Files.exists(file)) return null;
            String token = Files.readString(file, StandardCharsets.UTF_8).strip();
            return token.isEmpty() ? null : token;
        } catch (IOException e) {
            LOGGER.warn("Could not read {}", claimFile(part), e);
            return null;
        }
    }

    private void keepClaimToken(String part, String token) throws IOException {
        Path file = claimFile(part);
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, token + "\n", StandardCharsets.UTF_8);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    private void done(String part, String source, Found<?> found, JsonObject data) throws IOException {
        Path report = report(part, source, found);
        Map<String, String> f = new LinkedHashMap<>();
        f.put("part", part);
        f.put("source", source);
        f.put("records", String.valueOf(found.lines().size()));
        f.put("problems", String.valueOf(found.problems().size()));
        f.put("report", report == null ? "could not be written" : reports.getParent().relativize(report).toString().replace('\\', '/'));
        if (data != null) f.put("data", data.toString());
        journal.write("import", f);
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
