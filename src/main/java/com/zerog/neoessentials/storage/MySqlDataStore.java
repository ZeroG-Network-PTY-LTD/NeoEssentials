package com.zerog.neoessentials.storage;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Networked backend — a shared MySQL/MariaDB database, one table per collection
 * (same {@code (id VARCHAR PRIMARY KEY, data TEXT)} shape the old SQLite backend used).
 * This is the backend that actually enables multi-server shared data: point every
 * Minecraft server in a network at the same database and they all see the same
 * bans/mutes/economy/etc. in real time, matching how ban-management plugins like
 * BanManager use MySQL for their WebUI/network-wide moderation.
 *
 * <p>Uses a small HikariCP connection pool rather than one shared {@code Connection} —
 * unlike SQLite, MySQL genuinely supports concurrent connections, and a pool avoids
 * serializing every database-backed manager's reads/writes through a single socket.
 */
public class MySqlDataStore implements DataStore {
    private static final Logger LOGGER = LoggerFactory.getLogger(MySqlDataStore.class);
    private static final Gson GSON = new Gson();

    private final HikariDataSource dataSource;
    private final Set<String> knownTables = new CopyOnWriteArraySet<>();

    // put()/delete() run their JDBC round-trip on this background executor instead of the
    // calling (often main server) thread - mirrors JsonFileDataStore's debounced-async writes,
    // except here each write is dispatched immediately (no in-memory cache to coalesce against).
    // Callers get an optimistic true back (same contract JsonFileDataStore already uses), with
    // actual failures logged by the background task instead of surfaced synchronously.
    private final ExecutorService writeExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MySqlDataStore-Write");
        t.setDaemon(true);
        return t;
    });

    // Write-through cache per collection (same shape as JsonFileDataStore's cache), updated
    // synchronously by put()/delete() so a get()/getAll() issued right after a write sees that
    // write instead of racing the queued JDBC task. Unlike the JSON store, an entry only lives
    // until its queued write has run: after that the database is the source of truth again, so
    // changes made by other servers sharing this database stay visible.
    private final Map<String, Map<String, JsonObject>> cache = new ConcurrentHashMap<>();
    // Marks a queued delete in the cache. Compared by identity and never returned to callers.
    private static final JsonObject TOMBSTONE = new JsonObject();
    // Number of queued writes per "collection\0id", so a cache entry is only dropped once the
    // last write queued for that id has run. Guarded by pendingLock.
    private final Map<String, Integer> pendingCounts = new HashMap<>();
    private final Object pendingLock = new Object();
    /** Queued writes that failed since the last {@link #flush()}. */
    private final AtomicLong failedWrites = new AtomicLong();
    /** MySQL's error for a duplicate primary key. */
    private static final int DUPLICATE_KEY = 1062;

    public MySqlDataStore(String host, int port, String database, String username, String password,
                          boolean useSSL, int poolSize) {
        HikariDataSource ds = null;
        try {
            // mysql-connector-j is bundled+relocated directly into this mod's jar (see
            // build.gradle's shadowJar block) rather than downloaded at runtime, so the driver
            // class is simply on the classpath/module path like any other dependency, so no
            // special classloader handling is needed here. HikariCP's own driverClassName/
            // jdbcUrl resolution (DriverManager.getConnection(url)) works normally in this case.
            String jdbcUrl = "jdbc:mysql://" + host + ":" + port + "/" + database
                + "?useSSL=" + useSSL + "&allowPublicKeyRetrieval=true&characterEncoding=utf8";

            HikariConfig config = new HikariConfig();
            config.setJdbcUrl(jdbcUrl);
            config.setUsername(username);
            config.setPassword(password);
            config.setMaximumPoolSize(Math.max(1, poolSize));
            config.setPoolName("NeoEssentials-MySQL");
            // Fail fast at startup rather than hanging the server boot if the DB is unreachable —
            // callers (StorageManager) are expected to catch this and fall back to JSON.
            config.setConnectionTimeout(5000);
            config.setInitializationFailTimeout(5000);
            ds = new HikariDataSource(config);
            NeoLog.info(LOGGER, LogCategory.GENERAL, "MySqlDataStore: connected to {}:{}/{}", host, port, database);
        } catch (Exception e) {
            LOGGER.error("MySqlDataStore: failed to connect to {}:{}/{}", host, port, database, e);
            if (ds != null) ds.close();
            ds = null;
        }
        this.dataSource = ds;
    }

    public boolean isConnected() {
        return dataSource != null && !dataSource.isClosed();
    }

    @Override
    public boolean put(String collection, String id, JsonObject data) {
        if (dataSource == null || closedForWrites(collection, id)) return false;
        ensureTable(collection);
        String json = GSON.toJson(data);
        beginPending(collection, id, data);
        writeExecutor.execute(() -> {
            String sql = "INSERT INTO " + tableName(collection) + " (id, data) VALUES (?, ?) "
                + "ON DUPLICATE KEY UPDATE data = VALUES(data)";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, id);
                stmt.setString(2, json);
                stmt.executeUpdate();
            } catch (SQLException e) {
                failedWrites.incrementAndGet();
                LOGGER.error("MySqlDataStore: failed to put {}/{}", collection, id, e);
            } finally {
                endPending(collection, id);
            }
        });
        return true;
    }

    @Override
    public JsonObject get(String collection, String id) {
        if (dataSource == null) return null;
        try {
            return read(collection, id);
        } catch (StoreReadException e) {
            LOGGER.error("MySqlDataStore: failed to get {}/{}", collection, id, e);
            return null;
        }
    }

    @Override
    public JsonObject read(String collection, String id) throws StoreReadException {
        if (dataSource == null) throw new StoreReadException("The MySQL database is not connected");
        Map<String, JsonObject> pending = cache.get(collection);
        if (pending != null) {
            JsonObject cached = pending.get(id);
            if (cached != null) return cached == TOMBSTONE ? null : cached;
        }
        ensureTable(collection);
        String sql = "SELECT data FROM " + tableName(collection) + " WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, id);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? parseRow(collection, id, rs.getString("data")) : null;
            }
        } catch (SQLException e) {
            throw new StoreReadException("Could not read " + collection + "/" + id + " from MySQL: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean delete(String collection, String id) {
        if (dataSource == null || closedForWrites(collection, id)) return false;
        ensureTable(collection);
        // Backgrounded like put() above, so the return value here can only report "the delete
        // was accepted", not "the row actually existed" - the same optimistic-return trade-off
        // JsonFileDataStore's debounced put()/delete() already make. Callers that use the
        // return value only do so for a best-effort log message, not for correctness.
        beginPending(collection, id, TOMBSTONE);
        writeExecutor.execute(() -> {
            String sql = "DELETE FROM " + tableName(collection) + " WHERE id = ?";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, id);
                stmt.executeUpdate();
            } catch (SQLException e) {
                failedWrites.incrementAndGet();
                LOGGER.error("MySqlDataStore: failed to delete {}/{}", collection, id, e);
            } finally {
                endPending(collection, id);
            }
        });
        return true;
    }

    @Override
    public Map<String, JsonObject> getAll(String collection) {
        if (dataSource == null) return new LinkedHashMap<>();
        try {
            return readAll(collection);
        } catch (StoreReadException e) {
            LOGGER.error("MySqlDataStore: failed to read collection '{}'", collection, e);
            return new LinkedHashMap<>();
        }
    }

    @Override
    public Map<String, JsonObject> readAll(String collection) throws StoreReadException {
        if (dataSource == null) throw new StoreReadException("The MySQL database is not connected");
        Map<String, JsonObject> results = new LinkedHashMap<>();
        // Snapshot the cache before querying: a write that finishes between the snapshot and
        // the query is already in the database, and one still queued is covered by the snapshot.
        Map<String, JsonObject> pending = cache.get(collection);
        Map<String, JsonObject> pendingSnapshot = pending == null ? Map.of() : new HashMap<>(pending);
        ensureTable(collection);
        String sql = "SELECT id, data FROM " + tableName(collection);
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                String id = rs.getString("id");
                results.put(id, parseRow(collection, id, rs.getString("data")));
            }
        } catch (SQLException e) {
            throw new StoreReadException("Could not read the collection '" + collection + "' from MySQL: " + e.getMessage(), e);
        }
        for (Map.Entry<String, JsonObject> entry : pendingSnapshot.entrySet()) {
            if (entry.getValue() == TOMBSTONE) {
                results.remove(entry.getKey());
            } else {
                results.put(entry.getKey(), entry.getValue());
            }
        }
        return results;
    }

    @Override
    public boolean hasAnyData(String collection) {
        return !getAll(collection).isEmpty();
    }

    /**
     * Runs on the write thread after the writes queued before it, so it sees them, and inserts
     * without replacing: the primary key decides which server got there first.
     */
    @Override
    public boolean create(String collection, String id, JsonObject data) throws IOException {
        if (dataSource == null || closedForWrites(collection, id)) throw new IOException("The MySQL database is not connected");
        String json = GSON.toJson(data);
        Future<Boolean> created = writeExecutor.submit(() -> {
            ensureTable(collection);
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement stmt = conn.prepareStatement("INSERT INTO " + tableName(collection) + " (id, data) VALUES (?, ?)")) {
                stmt.setString(1, id);
                stmt.setString(2, json);
                stmt.executeUpdate();
                return true;
            } catch (SQLException e) {
                if (e.getErrorCode() == DUPLICATE_KEY) return false;
                // The answer may have been lost after the row was saved: then the row is ours.
                JsonObject there = read(collection, id);
                if (there != null && there.equals(data)) return true;
                throw new IOException("Could not create " + collection + "/" + id + " in MySQL: " + e.getMessage(), e);
            }
        });
        return await(created, collection + "/" + id);
    }

    /** Waits for the writes queued so far, and reports any that failed since the last call. */
    @Override
    public void flush() throws IOException {
        if (dataSource != null && !writeExecutor.isShutdown()) await(writeExecutor.submit(() -> true), "the queued writes");
        long failed = failedWrites.getAndSet(0);
        if (failed > 0) throw new IOException(failed + " MySQL writes failed since the last check; see the errors above");
    }

    private static boolean await(Future<Boolean> task, String what) throws IOException {
        try {
            return task.get(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for " + what, e);
        } catch (TimeoutException e) {
            throw new IOException("MySQL did not answer within 30 seconds for " + what, e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException io) throw io;
            throw new IOException("MySQL failed for " + what + ": " + cause.getMessage(), cause);
        }
    }

    private static JsonObject parseRow(String collection, String id, String json) throws StoreReadException {
        try {
            JsonObject parsed = GSON.fromJson(json, JsonObject.class);
            if (parsed == null) throw new StoreReadException("The row " + collection + "/" + id + " in MySQL is empty");
            return parsed;
        } catch (RuntimeException e) {
            throw new StoreReadException("The row " + collection + "/" + id + " in MySQL is not valid JSON: " + e.getMessage(), e);
        }
    }

    @Override
    public void close() {
        // Let already-queued put()/delete() tasks finish before closing the pool, so a
        // server shutdown doesn't lose writes that were still waiting their turn.
        writeExecutor.shutdown();
        try {
            if (!writeExecutor.awaitTermination(10, TimeUnit.SECONDS)) {
                writeExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            writeExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        if (dataSource != null) dataSource.close();
    }

    /**
     * A write that arrives after close() (a late shutdown hook) can't be queued any more. Say so
     * in the log instead of throwing into the caller, which may be a player logout.
     */
    private boolean closedForWrites(String collection, String id) {
        if (!writeExecutor.isShutdown()) return false;
        LOGGER.warn("MySqlDataStore: storage is already closed, {}/{} was not saved", collection, id);
        return true;
    }

    /** Records a queued write in the cache before it is handed to writeExecutor. */
    private void beginPending(String collection, String id, JsonObject value) {
        synchronized (pendingLock) {
            cache.computeIfAbsent(collection, c -> new ConcurrentHashMap<>()).put(id, value);
            pendingCounts.merge(collection + '\0' + id, 1, Integer::sum);
        }
    }

    /** Called by writeExecutor once a queued write has run; drops the cache entry after the last one. */
    private void endPending(String collection, String id) {
        synchronized (pendingLock) {
            String key = collection + '\0' + id;
            Integer remaining = pendingCounts.merge(key, -1, (a, b) -> a + b <= 0 ? null : a + b);
            if (remaining == null) {
                Map<String, JsonObject> pending = cache.get(collection);
                if (pending != null) pending.remove(id);
            }
        }
    }

    private void ensureTable(String collection) {
        if (knownTables.contains(collection)) return;
        String table = tableName(collection);
        String sql = "CREATE TABLE IF NOT EXISTS " + table
            + " (id VARCHAR(191) PRIMARY KEY, data LONGTEXT NOT NULL)";
        try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute(sql);
            knownTables.add(collection);
        } catch (SQLException e) {
            LOGGER.error("MySqlDataStore: failed to create table for collection '{}'", collection, e);
        }
    }

    /** Collection names come from our own code (not user input), but sanitize defensively anyway. */
    private String tableName(String collection) {
        String safe = collection.replaceAll("[^a-zA-Z0-9_]", "_");
        return "ne_" + safe;
    }
}
