package com.zerog.neoessentials.bank;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zerog.neoessentials.bank.Transaction.Posting;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.zip.CRC32;

/**
 * A ledger in a folder, readable with any text editor.
 *
 * <ul>
 *   <li>{@code ledger-<first seq>.jsonl}: one transaction per line, as checksum, space, JSON. Only
 *       ever appended to. A new file starts at each checkpoint, and old ones are kept as history.
 *   <li>{@code checkpoint.json}: the balances at some point, so startup only replays what came after.
 *       It is only a shortcut. If it's missing or damaged, the ledger is replayed from the start.
 * </ul>
 *
 * <p>A transaction is handed to the operating system before {@link #append} returns, so a crash of
 * the server can't lose it. It is forced onto the disk within about a second, so a power cut can
 * lose at most the last second of payments, and never half of one.
 *
 * <p>An unfinished last line is the normal trace of a crash and is dropped. Any other damage stops
 * the ledger from loading, because guessing would silently change people's money.
 */
public final class FileLedger implements Ledger {
    private static final Logger LOGGER = LoggerFactory.getLogger(FileLedger.class);
    private static final Gson GSON = new Gson();
    private static final long DEFAULT_SEGMENT_BYTES = 4L * 1024 * 1024;

    private final Path folder;
    private final long segmentBytes;
    private final FileChannel lockChannel;
    private final ScheduledExecutorService syncer;

    // RandomAccessFile, not FileChannel: a channel closes itself when a thread using it is interrupted.
    private volatile RandomAccessFile out;
    private long outLength;
    private volatile boolean unsynced;
    private boolean broken;

    public FileLedger(Path folder) throws IOException { this(folder, DEFAULT_SEGMENT_BYTES); }

    FileLedger(Path folder, long segmentBytes) throws IOException {
        this.folder = Files.createDirectories(folder);
        this.segmentBytes = segmentBytes;
        this.lockChannel = FileChannel.open(folder.resolve("ledger.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock = null;
        try {
            lock = lockChannel.tryLock();
        } catch (OverlappingFileLockException inUseHere) {
            // Handled below, same as a lock held by another process.
        }
        if (lock == null) {
            lockChannel.close();
            throw new IOException("The ledger in " + folder + " is already in use by another server");
        }
        this.syncer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "NeoEssentials-Ledger-Sync");
            t.setDaemon(true);
            return t;
        });
        syncer.scheduleWithFixedDelay(this::syncQuietly, 1, 1, TimeUnit.SECONDS);
    }

    // Loading

    @Override public synchronized State load() throws IOException {
        List<Segment> segments = segments();
        State checkpoint = readCheckpoint();
        Map<Holding, Long> balances = new HashMap<>(checkpoint.balances());
        long seq = checkpoint.seq();
        for (int i = 0; i < segments.size(); i++) {
            boolean last = i == segments.size() - 1;
            // Fully covered by the checkpoint if the next file also starts at or before its end.
            if (!last && segments.get(i + 1).firstSeq() <= checkpoint.seq() + 1) continue;
            Segment segment = segments.get(i);
            if (last) dropUnfinishedLine(segment.file());
            for (Transaction tx : read(segment.file())) {
                if (tx.seq() <= checkpoint.seq()) continue;
                if (tx.seq() != seq + 1) throw damaged(segment.file(), "expected transaction #" + (seq + 1) + " but found #" + tx.seq());
                for (Posting p : tx.postings()) balances.merge(p.holding(), p.change(), Math::addExact);
                seq = tx.seq();
            }
        }
        if (!segments.isEmpty()) open(segments.get(segments.size() - 1).file());
        return new State(seq, balances);
    }

    private State readCheckpoint() throws IOException {
        Path file = folder.resolve("checkpoint.json");
        if (!Files.exists(file)) return new State(0, Map.of());
        try {
            JsonObject root = decode(Files.readString(file).strip());
            Map<Holding, Long> balances = new HashMap<>();
            for (JsonElement e : root.getAsJsonArray("balances")) {
                Posting p = posting(e.getAsJsonArray());
                balances.put(p.holding(), p.change());
            }
            return new State(root.get("seq").getAsLong(), balances);
        } catch (RuntimeException e) {
            LOGGER.warn("The ledger checkpoint is damaged ({}), replaying the whole ledger instead", e.getMessage());
            return new State(0, Map.of());
        }
    }

    private void dropUnfinishedLine(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        int end = bytes.length;
        while (end > 0 && bytes[end - 1] != '\n') end--;
        if (end == bytes.length) return;
        Path kept = folder.resolve("unfinished-" + System.currentTimeMillis() + ".txt");
        Files.write(kept, Arrays.copyOfRange(bytes, end, bytes.length));
        LOGGER.warn("The last ledger entry was cut off by a crash. That payment never completed. Kept a copy in {}", kept.getFileName());
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "rw")) {
            f.setLength(end);
            f.getFD().sync();
        }
    }

    // Writing

    @Override public synchronized void append(Transaction tx) throws IOException {
        if (broken) throw new IOException("The ledger stopped after an earlier write error. Restart the server.");
        if (out == null) open(folder.resolve(String.format("ledger-%012d.jsonl", tx.seq())));
        byte[] line = (encode(toJson(tx)) + "\n").getBytes(StandardCharsets.UTF_8);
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

    @Override public synchronized boolean checkpointDue() { return outLength >= segmentBytes; }

    @Override public synchronized void checkpoint(State state) throws IOException {
        sync();
        JsonObject root = new JsonObject();
        root.addProperty("seq", state.seq());
        JsonArray balances = new JsonArray();
        state.balances().forEach((holding, units) -> balances.add(toJson(new Posting(holding, units))));
        root.add("balances", balances);
        Path temp = folder.resolve("checkpoint.json.tmp");
        try (RandomAccessFile f = new RandomAccessFile(temp.toFile(), "rw")) {
            f.setLength(0);
            f.write(encode(root).getBytes(StandardCharsets.UTF_8));
            f.getFD().sync();
        }
        Files.move(temp, folder.resolve("checkpoint.json"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        closeOut();
    }

    private void open(Path file) throws IOException {
        RandomAccessFile f = new RandomAccessFile(file.toFile(), "rw");
        outLength = f.length();
        f.seek(outLength);
        out = f;
    }

    private void closeOut() throws IOException {
        RandomAccessFile f = out;
        out = null;
        outLength = 0;
        if (f != null) f.close();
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

    /** Runs without the lock, so a slow disk never makes a payment wait. */
    private void syncQuietly() {
        RandomAccessFile before = out;
        try {
            sync();
        } catch (IOException e) {
            // A checkpoint may have synced and closed the file in the meantime, which is fine.
            if (before == out) LOGGER.error("Could not force the ledger onto the disk", e);
        }
    }

    @Override public void close() throws IOException {
        syncer.shutdown();
        synchronized (this) {
            try {
                sync();
            } finally {
                broken = true;
                closeOut();
                lockChannel.close();
            }
        }
    }

    // Reading back

    @Override public void scan(Predicate<Transaction> visitor) throws IOException {
        List<Segment> segments = segments();
        for (int i = segments.size() - 1; i >= 0; i--) {
            List<Transaction> transactions = read(segments.get(i).file());
            for (int j = transactions.size() - 1; j >= 0; j--) {
                if (!visitor.test(transactions.get(j))) return;
            }
        }
    }

    @Override public void readAfter(long seq, Predicate<Transaction> visitor) throws IOException {
        List<Segment> segments = segments();
        for (int i = 0; i < segments.size(); i++) {
            // Skip files that end at or before seq: the next one starts no later than seq + 1.
            if (i + 1 < segments.size() && segments.get(i + 1).firstSeq() <= seq + 1) continue;
            for (Transaction tx : read(segments.get(i).file())) {
                if (tx.seq() > seq && !visitor.test(tx)) return;
            }
        }
    }

    private record Segment(long firstSeq, Path file) {}

    private List<Segment> segments() throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(f -> f.getFileName().toString().matches("ledger-\\d+\\.jsonl"))
                .map(f -> new Segment(Long.parseLong(f.getFileName().toString().replaceAll("\\D", "")), f))
                .sorted((a, b) -> Long.compare(a.firstSeq(), b.firstSeq()))
                .toList();
        }
    }

    /** Every finished line. A payment being written right now is not finished, so it's left out. */
    private static List<Transaction> read(Path file) throws IOException {
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        List<Transaction> result = new ArrayList<>();
        int line = 1;
        for (int start = 0, end; (end = text.indexOf('\n', start)) >= 0; start = end + 1, line++) {
            try {
                result.add(transaction(decode(text.substring(start, end))));
            } catch (RuntimeException e) {
                throw damaged(file, "line " + line + ": " + e.getMessage());
            }
        }
        return result;
    }

    private static IOException damaged(Path file, String what) {
        return new IOException("The ledger file " + file.getFileName() + " is damaged, " + what
            + ". The economy stays off so no balances are lost. Restore the file from a backup.");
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

    private static JsonObject toJson(Transaction tx) {
        JsonObject o = new JsonObject();
        o.addProperty("seq", tx.seq());
        o.addProperty("time", tx.time().toString());
        o.addProperty("reason", tx.reason());
        o.addProperty("by", tx.by());
        if (!tx.note().isEmpty()) o.addProperty("note", tx.note());
        if (tx.reverses() != 0) o.addProperty("reverses", tx.reverses());
        JsonArray changes = new JsonArray();
        for (Posting p : tx.postings()) changes.add(toJson(p));
        o.add("changes", changes);
        return o;
    }

    private static Transaction transaction(JsonObject o) {
        List<Posting> postings = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("changes")) postings.add(posting(e.getAsJsonArray()));
        return new Transaction(o.get("seq").getAsLong(), Instant.parse(o.get("time").getAsString()),
            o.get("reason").getAsString(), o.get("by").getAsString(),
            o.has("note") ? o.get("note").getAsString() : "", o.has("reverses") ? o.get("reverses").getAsLong() : 0, postings);
    }

    private static JsonArray toJson(Posting p) {
        JsonArray a = new JsonArray();
        a.add(p.holding().account().toString());
        a.add(p.holding().currency());
        a.add(p.change());
        return a;
    }

    private static Posting posting(JsonArray a) {
        return new Posting(new Holding(AccountId.parse(a.get(0).getAsString()), a.get(1).getAsString()), a.get(2).getAsLong());
    }
}
