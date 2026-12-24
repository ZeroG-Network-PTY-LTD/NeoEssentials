package com.zerog.neoessentials.crates;

import com.google.gson.GsonBuilder;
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
import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * The crate journal: every key given, taken and used, every reward won and handed over, every
 * crate block, as one text line each (see {@link Entry}). It is both the readable record and the
 * truth: the {@link CrateState} is what the lines add up to. In its folder:
 *
 * <ul>
 *   <li>{@code journal-<first number>.log}: the lines, only ever appended to. A new file starts
 *       when one gets large, and old ones are kept.
 *   <li>{@code state.json}: the state at the start of the newest file, so a start only reads that
 *       file. Only a shortcut: if it's missing or damaged, all files are read again.
 * </ul>
 *
 * <p>A line is handed to the operating system before {@link #write} returns, so a crash of the
 * server can't lose it, and forced onto the disk within about a second. A line cut off by a crash
 * is set aside at the next start. Any other line that can't be read stops the crates from
 * starting, because guessing could hand out or take away keys.
 */
public final class Journal implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(Journal.class);
    private static final long DEFAULT_FILE_BYTES = 4L * 1024 * 1024;

    private final Path folder;
    private final long fileBytes;
    private final Clock clock;
    private final ZoneId zone;
    private final FileChannel lockChannel;
    private final ScheduledExecutorService syncer;
    private CrateState state;

    // RandomAccessFile, not FileChannel: a channel closes itself when a thread using it is interrupted.
    private volatile RandomAccessFile out;
    private long outLength;
    private volatile boolean unsynced;
    private boolean broken;

    public Journal(Path folder, Clock clock) throws IOException { this(folder, clock, DEFAULT_FILE_BYTES); }

    Journal(Path folder, Clock clock, long fileBytes) throws IOException {
        this.folder = Files.createDirectories(folder);
        this.fileBytes = fileBytes;
        this.clock = clock;
        this.zone = clock.getZone();
        this.lockChannel = FileChannel.open(folder.resolve("journal.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock = null;
        try {
            lock = lockChannel.tryLock();
        } catch (OverlappingFileLockException inUseHere) {
            // Handled below, same as a lock held by another process.
        }
        if (lock == null) {
            lockChannel.close();
            throw new IOException("The crate journal in " + folder + " is already in use by another server");
        }
        this.syncer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "NeoEssentials-Crate-Journal-Sync");
            t.setDaemon(true);
            return t;
        });
        syncer.scheduleWithFixedDelay(this::syncQuietly, 1, 1, TimeUnit.SECONDS);
        this.state = load();
    }

    public CrateState state() { return state; }

    // Loading

    private record Part(long first, Path file) {}

    private CrateState load() throws IOException {
        List<Part> parts = parts();
        CrateState snapshot = readSnapshot();
        CrateState s = snapshot != null ? snapshot : new CrateState();
        for (int i = 0; i < parts.size(); i++) {
            boolean last = i == parts.size() - 1;
            // Fully covered by the snapshot if the next file starts at or before its end.
            if (!last && parts.get(i + 1).first() <= s.seq + 1) continue;
            Path file = parts.get(i).file();
            if (last) dropUnfinishedLine(file);
            int lineNo = 0;
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                lineNo++;
                if (line.isBlank() || line.startsWith("#")) continue;
                try {
                    Entry e = Entry.parse(line);
                    if (e.seq() <= s.seq) continue;
                    s.apply(e);
                } catch (RuntimeException e) {
                    throw new IOException("The crate journal file " + file.getFileName() + " can't be read at line " + lineNo + ": "
                        + e.getMessage() + ". Crates stay off so no keys or rewards are lost. Restore the file from a backup.", e);
                }
            }
        }
        if (!parts.isEmpty()) open(parts.get(parts.size() - 1).file());
        return s;
    }

    private CrateState readSnapshot() {
        Path file = folder.resolve("state.json");
        if (!Files.exists(file)) return null;
        try {
            return CrateState.fromJson(JsonParser.parseString(Files.readString(file)).getAsJsonObject());
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("The crate state snapshot is damaged ({}), reading the whole journal instead", e.getMessage());
            return null;
        }
    }

    private void dropUnfinishedLine(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        int end = bytes.length;
        while (end > 0 && bytes[end - 1] != '\n') end--;
        if (end == bytes.length) return;
        Path kept = folder.resolve("unfinished-" + System.currentTimeMillis() + ".txt");
        Files.write(kept, Arrays.copyOfRange(bytes, end, bytes.length));
        LOGGER.warn("The last crate journal line was cut off by a crash; what it describes never happened. Kept a copy in {}", kept.getFileName());
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "rw")) {
            f.setLength(end);
            f.getFD().sync();
        }
    }

    private List<Part> parts() throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(f -> f.getFileName().toString().matches("journal-\\d+\\.log"))
                .map(f -> new Part(Long.parseLong(f.getFileName().toString().replaceAll("\\D", "")), f))
                .sorted((a, b) -> Long.compare(a.first(), b.first()))
                .toList();
        }
    }

    // Writing

    /**
     * Writes an entry and applies it to the state. Nothing changes if it can't be written, or if
     * it doesn't fit the state (then it's a bug, and the exception says so).
     */
    public synchronized Entry write(String type, Map<String, String> fields) throws IOException {
        if (broken) throw new IOException("The crate journal stopped after an earlier write error. Restart the server.");
        Entry e = new Entry(state.seq + 1, clock.instant(), type, fields);
        // Check before writing, so a mistake never leaves a line the next start can't replay.
        state.check(e);
        if (out == null) startFile(e.seq());
        byte[] line = (e.format(zone) + "\n").getBytes(StandardCharsets.UTF_8);
        try {
            out.write(line);
        } catch (IOException ex) {
            try {
                out.setLength(outLength);
                out.seek(outLength);
            } catch (IOException again) {
                broken = true;
                ex.addSuppressed(again);
            }
            throw ex;
        }
        outLength += line.length;
        unsynced = true;
        state.apply(e);
        if (outLength >= fileBytes) roll();
        return e;
    }

    private void startFile(long first) throws IOException {
        Path file = folder.resolve(String.format("journal-%012d.log", first));
        boolean fresh = !Files.exists(file);
        open(file);
        if (fresh) {
            byte[] header = ("# NeoEssentials crate journal. Times are in " + zone + ". Each line: time, #number, what happened, details.\n"
                + "# Do not edit: the crates are worked out from these lines.\n").getBytes(StandardCharsets.UTF_8);
            out.write(header);
            outLength += header.length;
        }
    }

    /** Saves the state and starts a new file with the next line. */
    private void roll() {
        try {
            sync();
            Path temp = folder.resolve("state.json.tmp");
            try (RandomAccessFile f = new RandomAccessFile(temp.toFile(), "rw")) {
                f.setLength(0);
                f.write(new GsonBuilder().setPrettyPrinting().create().toJson(state.toJson()).getBytes(StandardCharsets.UTF_8));
                f.getFD().sync();
            }
            Files.move(temp, folder.resolve("state.json"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            closeOut();
        } catch (IOException e) {
            // Harmless: the journal is complete, the next start just reads more of it.
            LOGGER.warn("Could not save the crate state snapshot, will try again with the next file", e);
        }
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

    /** Runs without the lock, so a slow disk never holds up the game. */
    private void syncQuietly() {
        RandomAccessFile before = out;
        try {
            sync();
        } catch (IOException e) {
            if (before == out) LOGGER.error("Could not force the crate journal onto the disk", e);
        }
    }

    /** The journal files, oldest first, for an admin to look at. */
    public List<Path> files() throws IOException {
        List<Path> files = new ArrayList<>();
        for (Part p : parts()) files.add(p.file());
        return files;
    }

    public Path folder() { return folder; }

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
}
