package com.zerog.neoessentials.storage;

import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentHashMap.KeySetView;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * One file per collection, at {@code <baseDir>/<collection>.<extension>}, with one top-level
 * entry per record id. The subclasses only say how a file is parsed and written
 * ({@link JsonFileDataStore}, {@link YamlFileDataStore}).
 *
 * <p>Each collection is read once and kept in memory. {@code put()} and {@code delete()} change
 * the memory copy and mark the collection dirty; a background thread writes dirty collections
 * about every two seconds, through a temporary file and an atomic rename, so a crash never leaves
 * a half-written file. {@link #flush()} writes them at once.
 *
 * <p>A file that can't be read (not valid, or an I/O error) is copied aside as
 * {@code <name>.corrupt-<time>} and the collection is marked unreadable. The lenient methods then
 * treat it as empty, as before; the strict ones ({@link #readAll}, {@link #read}, {@link #create})
 * throw a {@link StoreReadException}, so imports never take it for "no data".
 *
 * <p>The lenient methods keep working on such a collection, and their first save replaces the
 * broken file with what is in memory. Before that save, a note {@code <name>.unreadable} is
 * written next to it, and while that note is there the strict reads keep throwing at every start.
 * Otherwise the next start would read the smaller, valid file and take it for the whole
 * collection. An admin checks the {@code .corrupt-} copy, then deletes the note.
 */
public abstract class FileDataStore implements DataStore {
    private static final Logger LOGGER = LoggerFactory.getLogger(FileDataStore.class);
    private static final long DEBOUNCE_MILLIS = 2000;

    private final File baseDir;
    private final String extension;
    private final Map<String, Map<String, JsonObject>> cache = new ConcurrentHashMap<>();
    /** Collections whose file could not be read at this start, with why. */
    private final Map<String, String> unreadable = new ConcurrentHashMap<>();
    private final KeySetView<String, Boolean> dirtyCollections = ConcurrentHashMap.newKeySet();
    /** Collections whose last save failed since the last {@link #flush()}. */
    private final KeySetView<String, Boolean> failedSaves = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService saveExecutor;
    private volatile boolean flushScheduled = false;
    // Set by close(). A write that still arrives afterwards (a late shutdown hook) is saved at
    // once, because the save executor no longer runs.
    private volatile boolean closed = false;
    private final Object scheduleLock = new Object();
    /** One save at a time: the background thread, flush() and close() can all save. */
    private final Object saveLock = new Object();

    protected FileDataStore(File baseDir, String extension, String threadName) {
        this.baseDir = baseDir;
        this.extension = extension;
        this.saveExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, threadName);
            t.setDaemon(true);
            return t;
        });
        if (!baseDir.exists() && !baseDir.mkdirs()) {
            LOGGER.error("Failed to create storage directory: {}", baseDir.getAbsolutePath());
        }
    }

    /**
     * Reads a whole file. Throws (any exception) if it is not valid; an entry that is not a
     * record may be skipped or make the file invalid, as the format decides.
     */
    protected abstract Map<String, JsonObject> parse(Reader reader) throws IOException;

    /** Writes every record of a collection. */
    protected abstract void write(Map<String, JsonObject> records, Writer writer) throws IOException;

    /** The format's name for log lines, such as "JSON". */
    protected abstract String formatName();

    // Lenient

    @Override
    public boolean put(String collection, String id, JsonObject data) {
        loadCollection(collection).put(id, data);
        markDirtyAndScheduleFlush(collection);
        return true;
    }

    @Override
    public JsonObject get(String collection, String id) {
        return loadCollection(collection).get(id);
    }

    @Override
    public boolean delete(String collection, String id) {
        boolean removed = loadCollection(collection).remove(id) != null;
        if (removed) markDirtyAndScheduleFlush(collection);
        return removed;
    }

    @Override
    public Map<String, JsonObject> getAll(String collection) {
        return new LinkedHashMap<>(loadCollection(collection));
    }

    @Override
    public boolean hasAnyData(String collection) {
        return !loadCollection(collection).isEmpty();
    }

    // Strict

    @Override
    public Map<String, JsonObject> readAll(String collection) throws StoreReadException {
        return new LinkedHashMap<>(readable(collection));
    }

    @Override
    public JsonObject read(String collection, String id) throws StoreReadException {
        return readable(collection).get(id);
    }

    @Override
    public boolean create(String collection, String id, JsonObject data) throws StoreReadException {
        // Only this server uses these files, so the map's own atomic putIfAbsent is enough.
        if (readable(collection).putIfAbsent(id, data) != null) return false;
        markDirtyAndScheduleFlush(collection);
        return true;
    }

    @Override
    public void flush() throws IOException {
        flushAllDirty();
        if (failedSaves.isEmpty()) return;
        List<String> failed = new ArrayList<>(failedSaves);
        failedSaves.removeAll(failed);
        throw new IOException("Could not save the storage collections " + failed + " in " + baseDir.getAbsolutePath()
            + "; see the errors above. They are tried again with the next change.");
    }

    @Override
    public void close() {
        // Flush any pending changes synchronously before the executor is torn down, so a
        // server shutdown never loses writes that were still waiting out the debounce delay.
        closed = true;
        flushAllDirty();
        saveExecutor.shutdown();
        try {
            if (!saveExecutor.awaitTermination(10, TimeUnit.SECONDS)) {
                saveExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            saveExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    // Inside

    private Map<String, JsonObject> readable(String collection) throws StoreReadException {
        Map<String, JsonObject> records = loadCollection(collection);
        String why = unreadable.get(collection);
        if (why != null) throw new StoreReadException("The storage collection '" + collection + "' could not be read at this start: " + why);
        return records;
    }

    /** Marks a collection dirty and schedules a single debounced flush of all dirty collections. */
    private void markDirtyAndScheduleFlush(String collection) {
        dirtyCollections.add(collection);
        if (closed) {
            flushAllDirty();
            return;
        }
        if (flushScheduled) return;
        synchronized (scheduleLock) {
            if (flushScheduled) return;
            flushScheduled = true;
            saveExecutor.schedule(() -> {
                synchronized (scheduleLock) {
                    flushScheduled = false;
                }
                flushAllDirty();
            }, DEBOUNCE_MILLIS, TimeUnit.MILLISECONDS);
        }
    }

    /** Writes every dirty collection now. One that fails stays dirty, so the next flush tries again. */
    private void flushAllDirty() {
        synchronized (saveLock) {
            for (String collection : Set.copyOf(dirtyCollections)) {
                dirtyCollections.remove(collection);
                if (save(collection, loadCollection(collection))) {
                    failedSaves.remove(collection);
                } else {
                    failedSaves.add(collection);
                    dirtyCollections.add(collection);
                }
            }
        }
    }

    private Map<String, JsonObject> loadCollection(String collection) {
        return cache.computeIfAbsent(collection, this::readFromDisk);
    }

    private Map<String, JsonObject> readFromDisk(String collection) {
        Map<String, JsonObject> records = new ConcurrentHashMap<>();
        File file = fileFor(collection);
        File note = noteFor(collection);
        if (note.exists()) {
            unreadable.put(collection, "an earlier start could not read " + file.getName() + " and it has been saved over since. "
                + "Check the " + file.getName() + ".corrupt- copy, then delete " + note.getName());
            LOGGER.error("Collection '{}' is marked unreadable by {}. Imports that need it stay off until that file is deleted.",
                collection, note.getAbsolutePath());
        }
        if (!file.exists()) return records;
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            Map<String, JsonObject> parsed = parse(reader);
            if (parsed != null) records.putAll(parsed);
            return records;
        } catch (IOException | RuntimeException e) {
            // A truncated, hand-broken or unreadable file. Treating it as empty without a trace
            // would let the next put() overwrite it with one record, so keep a copy, and remember
            // that the collection is unknown, not empty, for the strict reads.
            File corrupted = new File(file.getParentFile(), file.getName() + ".corrupt-" + System.currentTimeMillis());
            unreadable.put(collection, e.getClass().getSimpleName() + ": " + e.getMessage() + " (a copy is kept as " + corrupted.getName() + ")");
            LOGGER.error("Collection '{}' at {} could not be read as {}. It is treated as empty for now and a copy is kept at {} "
                + "for manual recovery. Imports that need it stay off until it is fixed.", collection, file.getAbsolutePath(),
                formatName(), corrupted.getName(), e);
            try {
                Files.copy(file.toPath(), corrupted.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException copyEx) {
                LOGGER.error("Could not preserve corrupted collection file {}: {}", file.getAbsolutePath(), copyEx.getMessage());
            }
            return new ConcurrentHashMap<>();
        }
    }

    private boolean save(String collection, Map<String, JsonObject> records) {
        File file = fileFor(collection);
        String why = unreadable.get(collection);
        File note = noteFor(collection);
        if (why != null && !note.exists()) {
            // The broken file is about to be replaced; leave a note first, so the next start
            // still knows the collection is not whole. No note, no save.
            try {
                Files.writeString(note.toPath(), "This collection could not be read: " + why + System.lineSeparator()
                    + "It was saved over with what this server had in memory. Check the .corrupt- copy, then delete this file."
                    + System.lineSeparator(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                LOGGER.error("Could not write {}, so '{}' is not saved over", note.getAbsolutePath(), collection, e);
                return false;
            }
        }
        // Write to a temp file first, then atomically replace the target: writing directly into
        // the target truncates it at once, so a crash mid-write would leave it empty or half written.
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp-" + System.currentTimeMillis());
        try {
            try (Writer writer = Files.newBufferedWriter(tmp.toPath(), StandardCharsets.UTF_8)) {
                write(new LinkedHashMap<>(records), writer);
            }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Failed to save collection '{}' to {}", collection, file.getAbsolutePath(), e);
            try { Files.deleteIfExists(tmp.toPath()); } catch (IOException ignored) { /* best effort cleanup */ }
            return false;
        }
    }

    private File fileFor(String collection) {
        return new File(baseDir, collection + "." + extension);
    }

    private File noteFor(String collection) {
        return new File(baseDir, collection + "." + extension + ".unreadable");
    }
}
