package com.zerog.neoessentials.bank;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.zerog.neoessentials.bank.Transaction.Posting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * A ledger in a MySQL or MariaDB database that several servers can share, for storage type {@code mysql}.
 *
 * <p>Tables: {@code <prefix>bank_transactions}, one row per transaction with its number as the
 * primary key, and {@code <prefix>bank_postings}, its balance changes. The primary key makes an
 * append a compare-and-swap: only one server can write number N, and a server only writes N after
 * it has seen N - 1. The loser gets {@link Ledger.Conflict} and its bank catches up and tries again.
 * A transaction and its postings are written in one database transaction, so all or nothing.
 *
 * <p>{@code <prefix>bank_turn} has one row and keeps that fair. Every append reads it with a shared
 * lock, in the same statement as the insert. A server that lost a race takes it with an exclusive
 * lock before its bank catches up, so nobody can append until its retry is in. Without this, a busy
 * server that never needs to catch up wins every race and the other one never gets a payment through.
 *
 * <p>There are no stored balances or checkpoints: {@link #load} adds up the postings, so the
 * transactions are the only truth.
 *
 * <p>If the connection breaks while committing, it is unknown whether the commit arrived. Every
 * transaction row carries a random token, and the ledger asks again with a locking read, which waits
 * for the lost commit to finish or roll back, until it gets an answer. Only if the database stays
 * unreachable for {@code doubtTimeout} does append give up with {@link Ledger.InDoubt}.
 */
public final class MySqlLedger implements Ledger {
    private static final Logger LOGGER = LoggerFactory.getLogger(MySqlLedger.class);
    private static final int PAGE = 500;

    private final DataSource db;
    private final String transactions;
    private final String postings;
    private final String turnTable;
    private final Duration doubtTimeout;
    /** The token and session of the transaction in doubt, if any. */
    private record Doubt(long seq, String token, long session) {}
    private volatile Doubt doubt;
    /** After a lost race: a connection holding the exclusive lock on the turn row, for the retry. */
    private Connection turn;

    /** {@link #connect(String, String, String, String)} with the settings of {@code storage.mysql} in main.json. */
    public static MySqlLedger connect(String host, int port, String database, String username, String password,
                                      boolean useSSL, String tablePrefix) throws IOException {
        // The same URL the other NeoEssentials data uses (storage/MySqlDataStore).
        return connect("jdbc:mysql://" + host + ":" + port + "/" + database + "?useSSL=" + useSSL
            + "&allowPublicKeyRetrieval=true&characterEncoding=utf8", username, password, tablePrefix);
    }

    /**
     * Connects with its own small pool. Throws if the database can't be reached: then the economy
     * must stay off, never fall back to files, which would split everyone's money in two.
     */
    public static MySqlLedger connect(String jdbcUrl, String username, String password, String tablePrefix) throws IOException {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(4);
        config.setPoolName("NeoEssentials-Bank");
        config.setConnectionTimeout(3000);
        config.setInitializationFailTimeout(5000);
        // A payment waits at most this long for another server's commit of the same number.
        config.setConnectionInitSql("SET SESSION innodb_lock_wait_timeout = 5");
        HikariDataSource pool;
        try {
            pool = new HikariDataSource(config);
        } catch (RuntimeException e) {
            throw new IOException("The bank is set to use MySQL but the database can't be reached (" + e.getMessage()
                + "). The economy stays off and does not fall back to files, which would split balances in two."
                + " Fix storage.mysql in main.json and restart.", e);
        }
        try {
            return new MySqlLedger(pool, tablePrefix, Duration.ofSeconds(15));
        } catch (IOException | RuntimeException e) {
            pool.close();
            throw e;
        }
    }

    MySqlLedger(DataSource db, String tablePrefix, Duration doubtTimeout) throws IOException {
        if (!tablePrefix.matches("[A-Za-z0-9_]*")) throw new IllegalArgumentException("Bad table prefix: " + tablePrefix);
        this.db = db;
        this.transactions = tablePrefix + "bank_transactions";
        this.postings = tablePrefix + "bank_postings";
        this.turnTable = tablePrefix + "bank_turn";
        this.doubtTimeout = doubtTimeout;
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            // Text compares exactly (utf8mb4_bin), so account ids and tokens match byte for byte.
            s.execute("CREATE TABLE IF NOT EXISTS " + transactions + " ("
                + "seq BIGINT NOT NULL PRIMARY KEY, token CHAR(36) NOT NULL, time VARCHAR(40) NOT NULL,"
                + " reason VARCHAR(255) NOT NULL, caused_by TEXT NOT NULL, note TEXT NOT NULL, reverses BIGINT NOT NULL"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin");
            // by_account serves history(account, limit): newest numbers for one account, from the index alone.
            s.execute("CREATE TABLE IF NOT EXISTS " + postings + " ("
                + "seq BIGINT NOT NULL, position INT NOT NULL, account VARCHAR(191) NOT NULL, currency VARCHAR(64) NOT NULL,"
                + " change_units BIGINT NOT NULL, PRIMARY KEY (seq, position), KEY by_account (account, seq)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin");
            s.execute("CREATE TABLE IF NOT EXISTS " + turnTable + " (id TINYINT NOT NULL PRIMARY KEY) ENGINE=InnoDB");
            s.execute("INSERT IGNORE INTO " + turnTable + " (id) VALUES (1)");
        } catch (SQLException e) {
            throw new IOException("Could not prepare the bank tables in the database: " + e.getMessage(), e);
        }
    }

    @Override public boolean shared() { return true; }

    /** Adds up every posting, in one consistent snapshot. Also checks that no transaction number is missing. */
    @Override public State load() throws IOException {
        try (Connection c = db.getConnection()) {
            c.setAutoCommit(false);
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            try (Statement s = c.createStatement()) {
                s.execute("START TRANSACTION WITH CONSISTENT SNAPSHOT");
                long seq, count;
                try (ResultSet r = s.executeQuery("SELECT COALESCE(MAX(seq), 0), COUNT(*) FROM " + transactions)) {
                    r.next();
                    seq = r.getLong(1);
                    count = r.getLong(2);
                }
                if (seq != count) {
                    throw new IOException("The bank ledger in the database is damaged: it ends at transaction #" + seq + " but holds "
                        + count + " transactions. The economy stays off so no balances are lost. Restore the tables from a backup.");
                }
                Map<Holding, Long> balances = new HashMap<>();
                try (ResultSet r = s.executeQuery("SELECT account, currency, SUM(change_units) FROM " + postings + " GROUP BY account, currency")) {
                    while (r.next()) {
                        BigDecimal sum = r.getBigDecimal(3);
                        balances.put(new Holding(AccountId.parse(r.getString(1)), r.getString(2)), sum.longValueExact());
                    }
                }
                c.commit();
                return new State(seq, balances);
            }
        } catch (SQLException | RuntimeException e) {
            throw new IOException("Could not read the bank ledger from the database: " + e.getMessage(), e);
        }
    }

    // Writing

    @Override public synchronized void append(Transaction tx) throws IOException {
        String token = UUID.randomUUID().toString();
        Connection c = turn;
        turn = null;
        if (c == null) {
            try {
                c = db.getConnection();
                c.setAutoCommit(false);
            } catch (SQLException e) {
                if (c != null) closeQuietly(c);
                throw failure("Can't reach the bank database: " + e.getMessage(), e);
            }
        }
        long session = session(c);
        boolean keep = false;
        try {
            // The shared lock on the turn row waits while a server that lost a race has its retry.
            try (PreparedStatement p = c.prepareStatement("INSERT INTO " + transactions
                + " (seq, token, time, reason, caused_by, note, reverses) SELECT ?, ?, ?, ?, ?, ?, ? FROM " + turnTable
                + " WHERE id = 1 LOCK IN SHARE MODE")) {
                p.setLong(1, tx.seq());
                p.setString(2, token);
                p.setString(3, tx.time().toString());
                p.setString(4, tx.reason());
                p.setString(5, tx.by());
                p.setString(6, tx.note());
                p.setLong(7, tx.reverses());
                if (p.executeUpdate() != 1) throw new SQLException("The row in " + turnTable + " is missing");
            } catch (SQLException e) {
                if (!lostRace(e)) throw e;
                c.rollback();
                keep = takeTurn(c);
                throw new Conflict(tx.seq());
            }
            try (PreparedStatement p = c.prepareStatement("INSERT INTO " + postings
                + " (seq, position, account, currency, change_units) VALUES (?, ?, ?, ?, ?)")) {
                int position = 0;
                for (Posting posting : tx.postings()) {
                    p.setLong(1, tx.seq());
                    p.setInt(2, position++);
                    p.setString(3, posting.holding().account().toString());
                    p.setString(4, posting.holding().currency());
                    p.setLong(5, posting.change());
                    p.addBatch();
                }
                p.executeBatch();
            }
            try {
                c.commit();
            } catch (SQLException e) {
                keep = true;
                discard(c);
                settle(tx.seq(), token, session, e);
            }
        } catch (SQLException e) {
            // Not committed: anything before the commit is rolled back, also when the connection dies.
            rollbackQuietly(c);
            throw failure("The bank database did not take transaction #" + tx.seq() + ": " + e.getMessage(), e);
        } finally {
            if (!keep) closeQuietly(c);
        }
    }

    /** {@link Ledger.Unreachable} when the database could not be reached, else a plain IOException. */
    private static IOException failure(String message, SQLException e) {
        return connectionProblem(e) ? new Unreachable(message, e) : new IOException(message, e);
    }

    /** No connection, or it broke: the database did not answer. Not an error the database gave. */
    static boolean connectionProblem(SQLException e) {
        String state = e.getSQLState();
        return e instanceof SQLTransientConnectionException || e instanceof SQLNonTransientConnectionException
            || (state != null && state.startsWith("08"));
    }

    /** Duplicate number, or waited too long for or deadlocked with another server: nothing was written. */
    private static boolean lostRace(SQLException e) {
        return e instanceof SQLIntegrityConstraintViolationException || e.getErrorCode() == 1062
            || e.getErrorCode() == 1205 || e.getErrorCode() == 1213;
    }

    /** Waits for the exclusive lock on the turn row and keeps it for the retry. False if it didn't get it. */
    private boolean takeTurn(Connection c) {
        try (PreparedStatement p = c.prepareStatement("SELECT id FROM " + turnTable + " WHERE id = 1 FOR UPDATE");
             ResultSet r = p.executeQuery()) {
            turn = c;
            return true;
        } catch (SQLException e) {
            // Then the retry just races like any other append.
            rollbackQuietly(c);
            return false;
        }
    }

    /** Lets other servers append again if the bank won't retry after all. */
    @Override public synchronized void release() {
        Connection c = turn;
        turn = null;
        if (c != null) {
            rollbackQuietly(c);
            closeQuietly(c);
        }
    }

    @Override public synchronized boolean arrived(Transaction tx) throws IOException {
        Doubt d = doubt;
        if (d == null || d.seq() != tx.seq()) throw new IllegalStateException("Transaction #" + tx.seq() + " is not in doubt");
        try {
            settle(d.seq(), d.token(), d.session(), null);
            return true;
        } catch (InDoubt still) {
            throw still;
        } catch (IOException notSaved) {
            return false;
        }
    }

    /**
     * Finds out whether a commit whose answer was lost arrived. Returns if it did, throws a plain
     * IOException or {@link Ledger.Conflict} if it did not, and {@link Ledger.InDoubt} if the
     * database can't be asked within {@code doubtTimeout}.
     */
    private void settle(long seq, String token, long session, SQLException cause) throws IOException {
        long deadline = System.nanoTime() + doubtTimeout.toNanos();
        SQLException last = cause;
        do {
            try (Connection c = db.getConnection()) {
                // Ends the old session if it still lives, so its transaction finishes one way or the other.
                if (session > 0) {
                    try (Statement s = c.createStatement()) {
                        s.execute("KILL " + session);
                    } catch (SQLException alreadyGone) {
                        // Unknown thread id: the session is already over, which is what we want.
                    }
                }
                c.setAutoCommit(false);
                String found = null;
                // A locking read waits until the lost transaction has committed or rolled back.
                try (PreparedStatement p = c.prepareStatement("SELECT token FROM " + transactions + " WHERE seq = ? LOCK IN SHARE MODE")) {
                    p.setLong(1, seq);
                    try (ResultSet r = p.executeQuery()) {
                        if (r.next()) found = r.getString(1);
                    }
                }
                c.rollback();
                doubt = null;
                if (token.equals(found)) {
                    LOGGER.warn("The answer to the commit of transaction #{} was lost, but it was saved", seq);
                    return;
                }
                if (found != null) throw new Conflict(seq);
                throw new IOException("The connection to the bank database broke before transaction #" + seq + " was saved", cause);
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
        doubt = new Doubt(seq, token, session);
        throw new InDoubt("The bank database stopped answering while saving transaction #" + seq, last);
    }

    /** The database's id for this connection, without asking the database. 0 if unknown. */
    private static long session(Connection c) {
        try {
            return c.unwrap(com.mysql.cj.jdbc.JdbcConnection.class).getId();
        } catch (SQLException | RuntimeException notMysql) {
            return 0;
        }
    }

    /** Keeps a broken connection out of the pool. */
    private void discard(Connection c) {
        if (db instanceof HikariDataSource pool) {
            pool.evictConnection(c);
        } else {
            closeQuietly(c);
        }
    }

    private static void rollbackQuietly(Connection c) {
        try {
            c.rollback();
        } catch (SQLException ignored) {
            // The connection is gone, and with it the transaction.
        }
    }

    private static void closeQuietly(Connection c) {
        try {
            c.close();
        } catch (SQLException ignored) {
            // Nothing left to do with it.
        }
    }

    @Override public boolean checkpointDue() { return false; }
    @Override public void checkpoint(State state) {}

    // Reading

    @Override public void scan(Predicate<Transaction> visitor) throws IOException {
        long top;
        try (Connection c = db.getConnection(); Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT COALESCE(MAX(seq), 0) FROM " + transactions)) {
            r.next();
            top = r.getLong(1);
        } catch (SQLException e) {
            throw failure("Could not read the bank ledger: " + e.getMessage(), e);
        }
        for (long high = top; high > 0; high -= PAGE) {
            List<Transaction> page = range(high - PAGE, high);
            for (int i = page.size() - 1; i >= 0; i--) {
                if (!visitor.test(page.get(i))) return;
            }
        }
    }

    @Override public void readAfter(long seq, Predicate<Transaction> visitor) throws IOException {
        for (long low = seq; ; low += PAGE) {
            List<Transaction> page = range(low, low + PAGE);
            for (Transaction tx : page) {
                if (!visitor.test(tx)) return;
            }
            // Numbers have no gaps, so a short page is the end.
            if (page.size() < PAGE) return;
        }
    }

    @Override public List<Transaction> history(AccountId account, int limit) throws IOException {
        List<Long> numbers = new ArrayList<>();
        try (Connection c = db.getConnection();
             PreparedStatement p = c.prepareStatement("SELECT DISTINCT seq FROM " + postings + " WHERE account = ? ORDER BY seq DESC LIMIT ?")) {
            p.setString(1, account.toString());
            p.setInt(2, limit);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) numbers.add(r.getLong(1));
            }
        } catch (SQLException e) {
            throw failure("Could not read the bank ledger: " + e.getMessage(), e);
        }
        List<Transaction> found = new ArrayList<>();
        for (long seq : numbers) found.addAll(range(seq - 1, seq));
        return found;
    }

    /** The transactions with numbers above {@code low} up to and including {@code high}, oldest first. */
    private List<Transaction> range(long low, long high) throws IOException {
        List<Transaction> result = new ArrayList<>();
        // One statement, so a transaction and its postings come from the same moment.
        try (Connection c = db.getConnection();
             PreparedStatement p = c.prepareStatement("SELECT t.seq, t.time, t.reason, t.caused_by, t.note, t.reverses,"
                 + " p.account, p.currency, p.change_units FROM " + transactions + " t JOIN " + postings + " p ON p.seq = t.seq"
                 + " WHERE t.seq > ? AND t.seq <= ? ORDER BY t.seq, p.position")) {
            p.setLong(1, low);
            p.setLong(2, high);
            try (ResultSet r = p.executeQuery()) {
                long current = -1;
                List<Posting> changes = null;
                String[] text = null;
                long reverses = 0;
                while (r.next()) {
                    long seq = r.getLong(1);
                    if (seq != current) {
                        if (changes != null) result.add(transaction(current, text, reverses, changes));
                        current = seq;
                        changes = new ArrayList<>();
                        text = new String[]{r.getString(2), r.getString(3), r.getString(4), r.getString(5)};
                        reverses = r.getLong(6);
                    }
                    changes.add(new Posting(new Holding(AccountId.parse(r.getString(7)), r.getString(8)), r.getLong(9)));
                }
                if (changes != null) result.add(transaction(current, text, reverses, changes));
            }
        } catch (SQLException e) {
            throw failure("Could not read the bank ledger: " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new IOException("Could not read the bank ledger: " + e.getMessage(), e);
        }
        return result;
    }

    private static Transaction transaction(long seq, String[] text, long reverses, List<Posting> changes) {
        return new Transaction(seq, Instant.parse(text[0]), text[1], text[2], text[3], reverses, changes);
    }

    @Override public void close() {
        release();
        if (db instanceof HikariDataSource pool) pool.close();
    }
}
