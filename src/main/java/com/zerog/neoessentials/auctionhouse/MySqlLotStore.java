package com.zerog.neoessentials.auctionhouse;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lots in a MySQL or MariaDB database that several servers share, for storage type {@code mysql}.
 *
 * <p>{@code <prefix>auction_lots} has one row per lot. A change is
 * {@code UPDATE ... WHERE id = ? AND version = ?}, so of two servers changing the same version only
 * one changes a row. Rows of handed-out lots stay, with state {@code DONE}, as a record.
 * {@code <prefix>auction_imports} holds one row per import of old data, so it runs once for all servers.
 *
 * <p>Every write puts a new random {@code rev} in the row. If the connection breaks before the
 * database answers, the row is read again, waiting for the lost write to finish, to see whether
 * that rev arrived. Only if the database can't be asked for {@code doubtTimeout} does the write
 * give up with {@link LotStore.InDoubt}.
 */
public final class MySqlLotStore implements LotStore {
    private static final Logger LOGGER = LoggerFactory.getLogger(MySqlLotStore.class);

    private final DataSource db;
    private final String lots;
    private final String imports;
    private final Duration doubtTimeout;

    /** Connects with the settings of {@code storage.mysql} in config.json and its own small pool. */
    public static MySqlLotStore connect(String host, int port, String database, String username, String password,
                                        boolean useSSL, String tablePrefix) throws IOException {
        return connect("jdbc:mysql://" + host + ":" + port + "/" + database + "?useSSL=" + useSSL
            + "&allowPublicKeyRetrieval=true&characterEncoding=utf8", username, password, tablePrefix);
    }

    public static MySqlLotStore connect(String jdbcUrl, String username, String password, String tablePrefix) throws IOException {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(3);
        config.setPoolName("NeoEssentials-Auction");
        config.setConnectionTimeout(3000);
        config.setInitializationFailTimeout(5000);
        config.setConnectionInitSql("SET SESSION innodb_lock_wait_timeout = 5");
        HikariDataSource pool;
        try {
            pool = new HikariDataSource(config);
        } catch (RuntimeException e) {
            throw new IOException("The auction house is set to use MySQL but the database can't be reached (" + e.getMessage()
                + "). It stays off and does not fall back to files, which would put the same items on sale twice.", e);
        }
        try {
            return new MySqlLotStore(pool, tablePrefix, Duration.ofSeconds(15));
        } catch (IOException | RuntimeException e) {
            pool.close();
            throw e;
        }
    }

    MySqlLotStore(DataSource db, String tablePrefix, Duration doubtTimeout) throws IOException {
        if (!tablePrefix.matches("[A-Za-z0-9_]*")) throw new IllegalArgumentException("Bad table prefix: " + tablePrefix);
        this.db = db;
        this.lots = tablePrefix + "auction_lots";
        this.imports = tablePrefix + "auction_imports";
        this.doubtTimeout = doubtTimeout;
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS " + lots + " ("
                + "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, version BIGINT NOT NULL, state VARCHAR(16) NOT NULL,"
                + " rev CHAR(36) NOT NULL, changed VARCHAR(40) NOT NULL, data MEDIUMTEXT NOT NULL,"
                + " KEY by_state (state), KEY by_rev (rev)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin");
            s.execute("CREATE TABLE IF NOT EXISTS " + imports + " ("
                + "marker VARCHAR(191) NOT NULL PRIMARY KEY, token CHAR(36) NOT NULL, time VARCHAR(40) NOT NULL"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin");
        } catch (SQLException e) {
            throw new IOException("Could not prepare the auction tables in the database: " + e.getMessage(), e);
        }
    }

    @Override public boolean shared() { return true; }

    @Override public List<Lot> loadAll() throws IOException {
        List<Lot> result = new ArrayList<>();
        try (Connection c = db.getConnection(); Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT id, version, data FROM " + lots + " WHERE state <> 'DONE' ORDER BY id")) {
            while (r.next()) result.add(lot(r.getLong(1), r.getLong(2), r.getString(3)));
        } catch (SQLException | RuntimeException e) {
            throw new IOException("Could not read the auction lots from the database: " + e.getMessage(), e);
        }
        return result;
    }

    private static Lot lot(long id, long version, String data) {
        return Lot.fromJson(JsonParser.parseString(data).getAsJsonObject()).withId(id).withVersion(version);
    }

    @Override public Lot add(Lot lot) throws IOException {
        String rev = UUID.randomUUID().toString();
        Lot first = lot.withVersion(1);
        long session;
        SQLException failure;
        Connection c = connection();
        try {
            session = session(c);
            try (PreparedStatement p = c.prepareStatement("INSERT INTO " + lots + " (version, state, rev, changed, data) VALUES (1, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
                p.setString(1, first.state().name());
                p.setString(2, rev);
                p.setString(3, Instant.now().toString());
                p.setString(4, data(first.withId(0)));
                p.executeUpdate();
                try (ResultSet keys = p.getGeneratedKeys()) {
                    if (!keys.next()) throw new SQLException("The database did not say which id the lot got");
                    return first.withId(keys.getLong(1));
                }
            } catch (SQLException e) {
                failure = e;
                discard(c);
            }
        } finally {
            closeQuietly(c);
        }
        long id = whereRev(rev, session, failure);
        if (id == 0) throw new IOException("The auction database did not take the new lot: " + failure.getMessage(), failure);
        LOGGER.warn("The answer to adding auction lot #{} was lost, but it was saved", id);
        return first.withId(id);
    }

    @Override public Optional<Lot> change(Lot current, Lot next) throws IOException {
        if (next.id() != current.id()) throw new IllegalArgumentException("A change can't move a lot to another id");
        String rev = UUID.randomUUID().toString();
        Lot changed = next.withVersion(current.version() + 1);
        long session;
        SQLException failure;
        Connection c = connection();
        try {
            session = session(c);
            try (PreparedStatement p = c.prepareStatement("UPDATE " + lots
                + " SET version = ?, state = ?, rev = ?, changed = ?, data = ? WHERE id = ? AND version = ?")) {
                p.setLong(1, changed.version());
                p.setString(2, changed.state().name());
                p.setString(3, rev);
                p.setString(4, Instant.now().toString());
                p.setString(5, data(changed));
                p.setLong(6, current.id());
                p.setLong(7, current.version());
                return p.executeUpdate() == 1 ? Optional.of(changed) : Optional.empty();
            } catch (SQLException e) {
                // Waited too long for another server's lock: nothing was written, it got there first.
                if (lostRace(e)) return Optional.empty();
                failure = e;
                discard(c);
            }
        } finally {
            closeQuietly(c);
        }
        if (revOf(current.id(), session, failure).equals(rev)) {
            LOGGER.warn("The answer to changing auction lot #{} was lost, but it was saved", current.id());
            return Optional.of(changed);
        }
        throw new IOException("The auction database did not take the change to lot #" + current.id() + ": " + failure.getMessage(), failure);
    }

    @Override public boolean importOnce(String marker, List<Lot> imported) throws IOException {
        String token = UUID.randomUUID().toString();
        long session;
        SQLException failure;
        Connection c = connection();
        try {
            session = session(c);
            try {
                c.setAutoCommit(false);
                try (PreparedStatement p = c.prepareStatement("INSERT INTO " + imports + " (marker, token, time) VALUES (?, ?, ?)")) {
                    p.setString(1, marker);
                    p.setString(2, token);
                    p.setString(3, Instant.now().toString());
                    p.executeUpdate();
                } catch (SQLException e) {
                    if (!lostRace(e)) throw e;
                    c.rollback();
                    return false;
                }
                try (PreparedStatement p = c.prepareStatement("INSERT INTO " + lots + " (id, version, state, rev, changed, data) VALUES (?, 1, ?, ?, ?, ?)")) {
                    for (Lot lot : imported) {
                        p.setLong(1, lot.id());
                        p.setString(2, lot.state().name());
                        p.setString(3, UUID.randomUUID().toString());
                        p.setString(4, Instant.now().toString());
                        p.setString(5, data(lot.withVersion(1)));
                        p.addBatch();
                    }
                    p.executeBatch();
                } catch (SQLException e) {
                    if (!lostRace(e)) throw e;
                    c.rollback();
                    throw new IOException("Imported lots clash with lots that exist, nothing was imported: " + e.getMessage(), e);
                }
                c.commit();
                return true;
            } catch (SQLException e) {
                failure = e;
                discard(c);
            }
        } finally {
            closeQuietly(c);
        }
        String found = markerToken(marker, session, failure);
        if (found == null) throw new IOException("The auction database did not take the import: " + failure.getMessage(), failure);
        return found.equals(token);
    }

    private Connection connection() throws IOException {
        try {
            return db.getConnection();
        } catch (SQLException e) {
            throw new IOException("Can't reach the auction database: " + e.getMessage(), e);
        }
    }

    /** Closing never fails a change that was saved; a broken connection just goes. */
    private static void closeQuietly(Connection c) {
        try {
            c.close();
        } catch (SQLException ignored) {
            // The pool replaces it.
        }
    }

    /** Keeps a connection whose state is unknown out of the pool, before its session may be ended. */
    private void discard(Connection c) {
        if (db instanceof HikariDataSource pool) pool.evictConnection(c);
    }

    // After a lost answer: find out what arrived.

    private long whereRev(String rev, long session, SQLException cause) throws IOException {
        String[] found = settle(session, cause, c -> {
            try (PreparedStatement p = c.prepareStatement("SELECT id FROM " + lots + " WHERE rev = ? LOCK IN SHARE MODE")) {
                p.setString(1, rev);
                try (ResultSet r = p.executeQuery()) {
                    return r.next() ? String.valueOf(r.getLong(1)) : "0";
                }
            }
        });
        return Long.parseLong(found[0]);
    }

    private String revOf(long id, long session, SQLException cause) throws IOException {
        return settle(session, cause, c -> {
            try (PreparedStatement p = c.prepareStatement("SELECT rev FROM " + lots + " WHERE id = ? LOCK IN SHARE MODE")) {
                p.setLong(1, id);
                try (ResultSet r = p.executeQuery()) {
                    return r.next() ? r.getString(1) : "";
                }
            }
        })[0];
    }

    private String markerToken(String marker, long session, SQLException cause) throws IOException {
        String found = settle(session, cause, c -> {
            try (PreparedStatement p = c.prepareStatement("SELECT token FROM " + imports + " WHERE marker = ? LOCK IN SHARE MODE")) {
                p.setString(1, marker);
                try (ResultSet r = p.executeQuery()) {
                    return r.next() ? r.getString(1) : "";
                }
            }
        })[0];
        return found.isEmpty() ? null : found;
    }

    private interface Question { String ask(Connection c) throws SQLException; }

    /**
     * Ends the old session if it still lives, so its write finishes one way or the other, then asks.
     * A locking read waits until a lost write has committed or rolled back.
     */
    private String[] settle(long session, SQLException cause, Question question) throws IOException {
        long deadline = System.nanoTime() + doubtTimeout.toNanos();
        SQLException last = cause;
        do {
            try (Connection c = db.getConnection()) {
                if (session > 0) {
                    try (Statement s = c.createStatement()) {
                        s.execute("KILL " + session);
                    } catch (SQLException alreadyGone) {
                        // Unknown thread id: the session is over, which is what we want.
                    }
                }
                c.setAutoCommit(false);
                String answer = question.ask(c);
                c.rollback();
                return new String[]{answer};
            } catch (SQLException e) {
                last = e;
                try {
                    Thread.sleep(250);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        } while (System.nanoTime() - deadline < 0);
        throw new InDoubt("The auction database stopped answering while saving a change", last);
    }

    /** A duplicate key, or a lock another server held too long: nothing was written. */
    private static boolean lostRace(SQLException e) {
        return e instanceof SQLIntegrityConstraintViolationException || e.getErrorCode() == 1062
            || e.getErrorCode() == 1205 || e.getErrorCode() == 1213;
    }

    private static String data(Lot lot) {
        JsonObject o = lot.toJson();
        return o.toString();
    }

    /** The database's id for this connection, without asking the database. 0 if unknown. */
    private static long session(Connection c) {
        try {
            return c.unwrap(com.mysql.cj.jdbc.JdbcConnection.class).getId();
        } catch (SQLException | RuntimeException notMysql) {
            return 0;
        }
    }

    @Override public void close() {
        if (db instanceof HikariDataSource pool) pool.close();
    }
}
