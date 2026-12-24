package com.zerog.neoessentials.auctionhouse;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;

/**
 * Lots in a folder, for storage types other than MySQL. One server only: a lock file keeps a
 * second one out.
 *
 * <p>{@code journal.jsonl} gets one line per change, as checksum, space, JSON, and is only ever
 * appended to. Loading replays it. When it grows past a few megabytes it is rewritten with just
 * the current lots, and the old one is kept in {@code history/}.
 *
 * <p>Like the bank's ledger: a change is handed to the operating system before the method returns,
 * so a crash of the server can't lose it, and forced onto the disk within about a second. An
 * unfinished last line is the trace of a crash and is dropped; any other damage stops the auction
 * house, because guessing could hand an item out twice.
 */
public final class FileLotStore implements LotStore {
    private static final Logger LOGGER = LoggerFactory.getLogger(FileLotStore.class);
    private static final Gson GSON = new Gson();
    private static final String JOURNAL = "journal.jsonl";
    private static final long DEFAULT_REWRITE_BYTES = 8L * 1024 * 1024;

    private final Path folder;
    private final long rewriteBytes;
    private final FileChannel lockChannel;
    private final ScheduledExecutorService syncer;
    private final Map<Long, Lot> lots = new TreeMap<>();
    private final Set<String> imports = new LinkedHashSet<>();
    private long nextId = 1;
    private volatile RandomAccessFile out;
    private long outLength;
    private volatile boolean unsynced;
    private boolean broken;

    public FileLotStore(Path folder) throws IOException { this(folder, DEFAULT_REWRITE_BYTES); }

    FileLotStore(Path folder, long rewriteBytes) throws IOException {
        this.folder = Files.createDirectories(folder);
        this.rewriteBytes = rewriteBytes;
        this.lockChannel = FileChannel.open(folder.resolve("lots.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock = null;
        try {
            lock = lockChannel.tryLock();
        } catch (OverlappingFileLockException inUseHere) {
            // Same as a lock held by another process.
        }
        if (lock == null) {
            lockChannel.close();
            throw new IOException("The auction lots in " + folder + " are already in use by another server");
        }
        try {
            load();
        } catch (IOException | RuntimeException e) {
            lockChannel.close();
            throw e;
        }
        syncer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "NeoEssentials-Auction-Sync");
            t.setDaemon(true);
            return t;
        });
        syncer.scheduleWithFixedDelay(this::syncQuietly, 1, 1, TimeUnit.SECONDS);
    }

    // Loading

    private void load() throws IOException {
        Files.deleteIfExists(folder.resolve(JOURNAL + ".tmp"));
        Path file = folder.resolve(JOURNAL);
        if (!Files.exists(file)) Files.createFile(file);
        dropUnfinishedLine(file);
        String text = Files.readString(file, StandardCharsets.UTF_8);
        int line = 1;
        for (int start = 0, end; (end = text.indexOf('\n', start)) >= 0; start = end + 1, line++) {
            try {
                apply(decode(text.substring(start, end)));
            } catch (RuntimeException e) {
                throw new IOException("The auction journal " + file + " is damaged at line " + line + " (" + e.getMessage()
                    + "). The auction house stays off so no item is handed out twice. Restore the file from a backup.", e);
            }
        }
        RandomAccessFile f = new RandomAccessFile(file.toFile(), "rw");
        outLength = f.length();
        f.seek(outLength);
        out = f;
    }

    private void apply(JsonObject entry) {
        if (entry.has("lot")) {
            keep(Lot.fromJson(entry.getAsJsonObject("lot")));
        } else if (entry.has("import")) {
            for (JsonElement e : entry.getAsJsonArray("lots")) keep(Lot.fromJson(e.getAsJsonObject()));
            imports.add(entry.get("import").getAsString());
        } else if (entry.has("nextId")) {
            nextId = Math.max(nextId, entry.get("nextId").getAsLong());
            for (JsonElement e : entry.getAsJsonArray("imports")) imports.add(e.getAsString());
        } else {
            throw new IllegalArgumentException("unknown entry");
        }
    }

    private void keep(Lot lot) {
        nextId = Math.max(nextId, lot.id() + 1);
        if (lot.state() == Lot.State.DONE) lots.remove(lot.id());
        else lots.put(lot.id(), lot);
    }

    private void dropUnfinishedLine(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        int end = bytes.length;
        while (end > 0 && bytes[end - 1] != '\n') end--;
        if (end == bytes.length) return;
        Path kept = folder.resolve("unfinished-" + System.currentTimeMillis() + ".txt");
        Files.write(kept, Arrays.copyOfRange(bytes, end, bytes.length));
        LOGGER.warn("The last auction journal entry was cut off by a crash, so that change never happened. Kept a copy in {}", kept.getFileName());
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "rw")) {
            f.setLength(end);
            f.getFD().sync();
        }
    }

    // Reading and changing

    @Override public synchronized List<Lot> loadAll() { return new ArrayList<>(lots.values()); }

    @Override public synchronized Lot add(Lot lot) throws IOException {
        Lot stored = lot.withId(nextId).withVersion(1);
        write(entry("lot", stored.toJson()));
        keep(stored);
        rewriteIfDue();
        return stored;
    }

    @Override public synchronized Optional<Lot> change(Lot current, Lot next) throws IOException {
        Lot stored = lots.get(current.id());
        if (stored == null || stored.version() != current.version() || next.id() != current.id()) return Optional.empty();
        Lot changed = next.withVersion(current.version() + 1);
        write(entry("lot", changed.toJson()));
        keep(changed);
        rewriteIfDue();
        return Optional.of(changed);
    }

    @Override public synchronized boolean importOnce(String marker, List<Lot> imported) throws IOException {
        if (imports.contains(marker)) return false;
        for (Lot lot : imported) {
            if (lot.id() < 1 || lots.containsKey(lot.id())) throw new IOException("Imported lot #" + lot.id() + " clashes with a lot that exists");
        }
        JsonObject entry = new JsonObject();
        entry.addProperty("import", marker);
        JsonArray array = new JsonArray();
        for (Lot lot : imported) array.add(lot.withVersion(1).toJson());
        entry.add("lots", array);
        // One line, so a crash leaves all of it or none of it.
        write(entry);
        for (Lot lot : imported) keep(lot.withVersion(1));
        imports.add(marker);
        rewriteIfDue();
        return true;
    }

    @Override public boolean shared() { return false; }

    private static JsonObject entry(String key, JsonObject value) {
        JsonObject o = new JsonObject();
        o.add(key, value);
        return o;
    }

    private void write(JsonObject entry) throws IOException {
        if (broken) throw new IOException("The auction journal stopped after an earlier write error. Restart the server.");
        byte[] line = (encode(entry) + "\n").getBytes(StandardCharsets.UTF_8);
        try {
            out.write(line);
        } catch (IOException e) {
            try {
                out.setLength(outLength);
                out.seek(outLength);
            } catch (IOException again) {
                broken = true;
                e.addSuppressed(again);
            }
            throw e;
        }
        outLength += line.length;
        unsynced = true;
    }

    /**
     * Writes the current lots to a new journal. The new file is complete on disk before it
     * replaces the old one, and the old one is copied to {@code history/} first, so a crash at
     * any point leaves a whole journal. A failure here is harmless: the old journal stays.
     */
    private void rewriteIfDue() {
        if (outLength < rewriteBytes) return;
        Path temp = folder.resolve(JOURNAL + ".tmp");
        try {
            sync();
            JsonObject header = new JsonObject();
            header.addProperty("nextId", nextId);
            JsonArray markers = new JsonArray();
            imports.forEach(markers::add);
            header.add("imports", markers);
            StringBuilder text = new StringBuilder(encode(header)).append('\n');
            for (Lot lot : lots.values()) text.append(encode(entry("lot", lot.toJson()))).append('\n');
            try (RandomAccessFile f = new RandomAccessFile(temp.toFile(), "rw")) {
                f.setLength(0);
                f.write(text.toString().getBytes(StandardCharsets.UTF_8));
                f.getFD().sync();
            }
            Path history = Files.createDirectories(folder.resolve("history"));
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
            Files.copy(folder.resolve(JOURNAL), history.resolve("journal-" + stamp + "-" + nextId + ".jsonl"), StandardCopyOption.REPLACE_EXISTING);
            out.close();
            out = null;
            Files.move(temp, folder.resolve(JOURNAL), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOGGER.warn("Could not rewrite the auction journal, will try again later. Nothing is lost.", e);
        } finally {
            try {
                if (out == null) {
                    RandomAccessFile f = new RandomAccessFile(folder.resolve(JOURNAL).toFile(), "rw");
                    outLength = f.length();
                    f.seek(outLength);
                    out = f;
                }
            } catch (IOException e) {
                broken = true;
                LOGGER.error("Could not open the auction journal again; no more changes until a restart", e);
            }
        }
    }

    private void sync() throws IOException {
        RandomAccessFile f = out;
        if (f == null || !unsynced) return;
        unsynced = false;
        try {
            f.getFD().sync();
        } catch (IOException e) {
            unsynced = true;
            throw e;
        }
    }

    /** Runs without the lock, so a slow disk never holds up a click. */
    private void syncQuietly() {
        RandomAccessFile before = out;
        try {
            sync();
        } catch (IOException e) {
            if (before == out) LOGGER.error("Could not force the auction journal onto the disk", e);
        }
    }

    @Override public void close() throws IOException {
        syncer.shutdown();
        synchronized (this) {
            try {
                sync();
            } finally {
                broken = true;
                if (out != null) out.close();
                out = null;
                lockChannel.close();
            }
        }
    }

    // Format

    private static String encode(JsonObject json) {
        String text = GSON.toJson(json);
        return checksum(text) + " " + text;
    }

    private static JsonObject decode(String line) {
        int space = line.indexOf(' ');
        if (space < 0 || !line.substring(0, space).equals(checksum(line.substring(space + 1)))) {
            throw new IllegalArgumentException("the checksum does not match");
        }
        return JsonParser.parseString(line.substring(space + 1)).getAsJsonObject();
    }

    private static String checksum(String text) {
        CRC32 crc = new CRC32();
        crc.update(text.getBytes(StandardCharsets.UTF_8));
        return String.format("%08x", crc.getValue());
    }
}
