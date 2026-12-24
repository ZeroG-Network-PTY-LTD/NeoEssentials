package com.zerog.neoessentials.storage;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.sql.Statement;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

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

    private final DataSource dataSource;
    private final Set<String> knownTables = new CopyOnWriteArraySet<>();

    // put()/delete() run their JDBC round-trip on this background executor instead of the
    // calling (often main server) thread - mirrors JsonFileDataStore's debounced-async writes,
    // except here each write is dispatched immediately (no in-memory cache to coalesce against).
    // Callers get an optimistic true back (same contract JsonFileDataStore already uses), with
    // actual failures logged by the background task instead of surfaced synchronously.
    // The same thread also tries failed writes again, every RETRY_EVERY (see retryFailed).
    private final ScheduledExecutorService writeExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "MySqlDataStore-Write");
        t.setDaemon(true);
        return t;
    });

    // Queued and failed writes, updated synchronously by put()/delete() so a read issued right
    // after a write sees it instead of racing the queued JDBC task. A failed write is kept and
    // tried again until it gets through (see PendingWrites and retryFailed).
    private final PendingWrites pending = new PendingWrites();
    private static final JsonObject TOMBSTONE = PendingWrites.TOMBSTONE;
    /** MySQL's error for a duplicate primary key. */
    private static final int DUPLICATE_KEY = 1062;
    /** How often writes that failed, because the database was down, are tried again. */
    static final Duration RETRY_EVERY = Duration.ofSeconds(10);

    public MySqlDataStore(String host, int port, String database, String username, String password,
                          boolean useSSL, int poolSize) {
        this(openPool(host, port, database, username, password, useSSL, poolSize), RETRY_EVERY);
    }

    /**
     * Uses a pool made elsewhere, for tests. A null pool is a database that could not be reached.
     * Failed writes are tried again every {@code retryEvery}, so a change made while the database
     * was down reaches it once it is back, without anyone calling {@link #flush()}.
     */
    MySqlDataStore(DataSource dataSource, Duration retryEvery) {
        this.dataSource = dataSource;
        if (dataSource != null) {
            long millis = retryEvery.toMillis();
            writeExecutor.scheduleWithFixedDelay(this::retryFailedQuietly, millis, millis, TimeUnit.MILLISECONDS);
        }
    }

    private static HikariDataSource openPool(String host, int port, String database, String username, String password,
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
            return ds;
        } catch (Exception e) {
            LOGGER.error("MySqlDataStore: failed to connect to {}:{}/{}", host, port, database, e);
            if (ds != null) ds.close();
            return null;
        }
    }

    public boolean isConnected() {
        return dataSource != null && !(dataSource instanceof HikariDataSource pool && pool.isClosed());
    }

    @Override
    public boolean put(String collection, String id, JsonObject data) {
        if (dataSource == null || closedForWrites(collection, id)) return false;
        queue(collection, id, data);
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
        JsonObject cached = pending.cached(collection, id);
        if (cached != null) return cached == TOMBSTONE ? null : cached;
        String sql = "SELECT data FROM " + tableName(collection) + " WHERE id = ?";
        try (Connection conn = dataSource.getConnection()) {
            ensureTable(conn, collection);
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, id);
                try (ResultSet rs = stmt.executeQuery()) {
                    return rs.next() ? parseRow(collection, id, rs.getString("data")) : null;
                }
            }
        } catch (SQLException e) {
            throw new StoreReadException("Could not read " + collection + "/" + id + " from MySQL: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean delete(String collection, String id) {
        if (dataSource == null || closedForWrites(collection, id)) return false;
        // Backgrounded like put() above, so the return value here can only report "the delete
        // was accepted", not "the row actually existed" - the same optimistic-return trade-off
        // JsonFileDataStore's debounced put()/delete() already make. Callers that use the
        // return value only do so for a best-effort log message, not for correctness.
        queue(collection, id, TOMBSTONE);
        return true;
    }

    /** Queues a put ({@code value}) or a delete ({@link #TOMBSTONE}) on the write thread. */
    private void queue(String collection, String id, JsonObject value) {
        pending.begin(collection, id, value);
        writeExecutor.execute(() -> {
            boolean written = false;
            try {
                writeRow(collection, id, value);
                written = true;
            } catch (SQLException e) {
                LOGGER.error("MySqlDataStore: failed to {} {}/{}; it is tried again every {} seconds until it is saved",
                    value == TOMBSTONE ? "delete" : "put", collection, id, RETRY_EVERY.toSeconds(), e);
            } finally {
                pending.end(collection, id, value, written);
            }
        });
    }

    private void writeRow(String collection, String id, JsonObject value) throws SQLException {
        String sql = value == TOMBSTONE ? "DELETE FROM " + tableName(collection) + " WHERE id = ?"
            : "INSERT INTO " + tableName(collection) + " (id, data) VALUES (?, ?) ON DUPLICATE KEY UPDATE data = VALUES(data)";
        try (Connection conn = dataSource.getConnection()) {
            // Made here, on the write thread, so that a write whose first try found the database
            // down still gets its table when flush() tries it again.
            ensureTable(conn, collection);
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, id);
                if (value != TOMBSTONE) stmt.setString(2, GSON.toJson(value));
                stmt.executeUpdate();
            }
        }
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
        Map<String, JsonObject> pendingSnapshot = pending.snapshot(collection);
        String sql = "SELECT id, data FROM " + tableName(collection);
        try (Connection conn = dataSource.getConnection()) {
            ensureTable(conn, collection);
            try (Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery(sql)) {
                while (rs.next()) {
                    String id = rs.getString("id");
                    results.put(id, parseRow(collection, id, rs.getString("data")));
                }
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
            try (Connection conn = dataSource.getConnection()) {
                ensureTable(conn, collection);
                try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO " + tableName(collection) + " (id, data) VALUES (?, ?)")) {
                    stmt.setString(1, id);
                    stmt.setString(2, json);
                    stmt.executeUpdate();
                    return true;
                }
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

    /**
     * Waits for the writes queued so far, tries the failed ones again, and throws if any still
     * fails. A failed write stays failed for every caller until it is written, so one caller's
     * flush never hides another's.
     */
    @Override
    public void flush() throws IOException {
        if (dataSource != null && !writeExecutor.isShutdown()) {
            await(writeExecutor.submit(() -> {
                retryFailed();
                return true;
            }), "the queued writes");
        }
        int failed = pending.failed().size();
        if (failed > 0) {
            throw new IOException(failed + " MySQL writes in " + pending.failedCollections()
                + " could not be saved; see the errors above. They are tried again every "
                + RETRY_EVERY.toSeconds() + " seconds and at the next flush.");
        }
    }

    /**
     * Tries the failed writes again, on the write thread. Stops at the first one that can't reach
     * the database, since the others would only wait for the same timeout; a write refused for
     * another reason doesn't stop the rest.
     */
    private void retryFailed() {
        List<PendingWrites.Failed> failed = pending.failed();
        if (failed.isEmpty()) return;
        int saved = 0;
        for (PendingWrites.Failed write : failed) {
            try {
                writeRow(write.collection(), write.id(), write.value());
            } catch (SQLException e) {
                if (isConnectionProblem(e)) {
                    LOGGER.warn("MySqlDataStore: {} writes are still not saved, the database can't be reached: {}",
                        failed.size() - saved, e.getMessage());
                    break;
                }
                LOGGER.error("MySqlDataStore: retry of {}/{} failed", write.collection(), write.id(), e);
                continue;
            }
            pending.retried(write, true);
            saved++;
        }
        if (saved > 0) {
            // Always shown, and without NeoLog, which loads the config.
            LOGGER.info("MySqlDataStore: saved {} writes that had failed before", saved);
        }
    }

    /** For the timer: an exception must not end the repeating task. */
    private void retryFailedQuietly() {
        try {
            retryFailed();
        } catch (RuntimeException e) {
            LOGGER.error("MySqlDataStore: trying the failed writes again went wrong", e);
        }
    }

    private static boolean isConnectionProblem(SQLException e) {
        String state = e.getSQLState();
        return e instanceof SQLTransientConnectionException || e instanceof SQLNonTransientConnectionException
            || (state != null && state.startsWith("08"));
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
        // server shutdown doesn't lose writes that were still waiting their turn, and give the
        // failed ones a last try. shutdown() cancels the repeating retry.
        boolean finished = false;
        if (!writeExecutor.isShutdown()) {
            if (dataSource != null) writeExecutor.execute(this::retryFailedQuietly);
            writeExecutor.shutdown();
            try {
                finished = writeExecutor.awaitTermination(10, TimeUnit.SECONDS);
                if (!finished) writeExecutor.shutdownNow();
            } catch (InterruptedException e) {
                writeExecutor.shutdownNow();
                Thread.currentThread().interrupt();
            }
            List<PendingWrites.Failed> lost = pending.failed();
            if (!lost.isEmpty() || !finished) {
                LOGGER.error("MySqlDataStore: {} writes could not be saved to MySQL before shutdown and are lost{}: {}",
                    lost.size(), finished ? "" : ", and some queued writes did not run in time",
                    lost.stream().map(w -> w.collection() + "/" + w.id()).toList());
            }
        }
        if (dataSource instanceof AutoCloseable pool) {
            try {
                pool.close();
            } catch (Exception e) {
                LOGGER.warn("MySqlDataStore: closing the connection pool failed", e);
            }
        }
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

    /** Makes the collection's table on first use. Throws if it could not, so the caller's read or write fails. */
    private void ensureTable(Connection conn, String collection) throws SQLException {
        if (knownTables.contains(collection)) return;
        String sql = "CREATE TABLE IF NOT EXISTS " + tableName(collection)
            + " (id VARCHAR(191) PRIMARY KEY, data LONGTEXT NOT NULL)";
        try (Statement stmt = conn.createStatement()) {
            stmt.execute(sql);
        }
        knownTables.add(collection);
    }

    /** Collection names come from our own code (not user input), but sanitize defensively anyway. */
    private String tableName(String collection) {
        String safe = collection.replaceAll("[^a-zA-Z0-9_]", "_");
        return "ne_" + safe;
    }
}
