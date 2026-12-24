package com.zerog.neoessentials.bank;

import com.zerog.neoessentials.bank.Transaction.Posting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.zip.CRC32;

/**
 * Plain text records of what the bank does, for people to open and read without tools. In the folder:
 *
 * <ul>
 *   <li>{@code transactions/<day>.log}: every transaction
 *   <li>{@code accounts/<kind>-<id>.log}: a statement per account, for players the id is the UUID
 *   <li>{@code reasons/<kind of reason>/<month>.log}: transactions by the first part of their reason;
 *       a mod's reasons ({@code mymod:quest.reward}) under {@code mod-<modid>}
 *   <li>{@code refused/<day>.log}: refused payments and why; a flood of identical ones becomes a count
 *   <li>{@code balances/<day>.txt}: every balance and the money in circulation, once a day
 *   <li>{@code imports/}: one report per import of old data, problems included
 *   <li>{@code admin/<month>.log}: checkpoints, imports, catch-ups, storage errors
 * </ul>
 *
 * <p>The ledger stays the truth. These files are written on a background thread from a queue, so a
 * slow or full disk never holds up or fails a payment, and are flushed about every quarter second.
 * {@code written.txt} remembers how far the transaction logs got. After a crash, the next start
 * catches up from the ledger. Each file also knows the last transaction it holds, so nothing is
 * written twice. Deleting log files and calling {@link #rebuild} writes them again from the ledger.
 * Refusals, notices and import reports are not in the ledger: one that hits a write error is kept
 * and tried again, but what a crash lost of those is gone. Old history is added to a statement
 * only once, even when the import runs again after a crash.
 *
 * <p>Nothing here is ever deleted. Text from players can't break a line or fake one.
 */
public final class Records implements BankListener, AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(Records.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xxx", Locale.ROOT);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT);
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT);
    /** Transaction lines have the {@code #} of the number here, right after the time. */
    private static final int SEQ_COLUMN = 28;
    private static final int MAX_QUEUED = 100_000;
    private static final int MAX_OPEN_FILES = 32;
    /** A transaction touching more accounts than this (an import) is summed up in the shared logs. */
    private static final int MANY_ACCOUNTS = 8;
    private static final Duration REPEAT_WINDOW = Duration.ofSeconds(10);
    private static final Duration RETRY_AFTER_ERROR = Duration.ofSeconds(10);
    /** Width of the reason column. A longer reason is cut there and written in full at the end of the line. */
    static final int REASON_WIDTH = 30;
    private static final String OLD_HISTORY_END = "# End of old history.";

    private final Path folder;
    private final Bank bank;
    private final Function<AccountId, String> names;
    private final Clock clock;
    private final ZoneId zone;
    private final Map<String, Currency> currencies = new HashMap<>();
    private final ScheduledExecutorService writer;

    private final Queue<Object> queue = new ConcurrentLinkedQueue<>();
    /** Events that hit a write error, tried again first. Only touched by the writer thread. */
    private final Deque<Object> retry = new ArrayDeque<>();
    private final AtomicInteger queued = new AtomicInteger();
    private final AtomicBoolean missedTransactions = new AtomicBoolean();
    private final AtomicLong missedOther = new AtomicLong();
    private final AtomicBoolean rebuildAsked = new AtomicBoolean();

    // Everything below is only touched by the writer thread.
    private boolean ready;
    /** The transaction the running balances are after; everything up to it is in the logs. */
    private long seq;
    private final Map<Holding, Long> balances = new HashMap<>();
    private long markedSeq = -1;
    private final LinkedHashMap<Path, Out> open = new LinkedHashMap<>(16, 0.75f, true);
    private LocalDate snapshotDay;
    private Repeat repeat;
    /** {@link System#nanoTime} before which nothing is tried after an error. */
    private long pausedUntil;
    private boolean paused;

    private record Notice(Instant time, String text) {}
    private static final class ImportReport {
        final Instant time; final String what; final String source; final List<String> broughtOver; final List<String> problems;
        /** Set once the report file is written, so a retry after an error only writes what is missing. */
        Path file;
        ImportReport(Instant time, String what, String source, List<String> broughtOver, List<String> problems) {
            this.time = time; this.what = what; this.source = source; this.broughtOver = broughtOver; this.problems = problems;
        }
    }
    private record OldHistory(Instant time, AccountId account, String source, List<String> entries) {}
    /** Identical refusals within {@link #REPEAT_WINDOW} of the one written are only counted. */
    private static final class Repeat {
        final List<Object> key; final Instant first; final Path file; int count; Instant last;
        Repeat(List<Object> key, Instant first, Path file) { this.key = key; this.first = first; this.file = file; }
    }
    private static final class Out {
        final BufferedWriter writer; long lastSeq; String lastName;
        Out(BufferedWriter writer) { this.writer = writer; }
        void line(String text) throws IOException { writer.write(text.stripTrailing()); writer.newLine(); }
    }

    /**
     * Starts writing. Attach it right after the bank is created; it catches up from the ledger itself.
     *
     * @param names the last known name of an account, or null; called on the writer thread, so it must be thread safe
     */
    public Records(Path folder, Bank bank, Function<AccountId, String> names, Clock clock) {
        this.folder = folder;
        this.bank = bank;
        this.names = names;
        this.clock = clock;
        this.zone = clock.getZone();
        for (Currency c : bank.currencies()) currencies.put(c.id(), c);
        this.writer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "NeoEssentials-Bank-Records");
            t.setDaemon(true);
            return t;
        });
        bank.addListener(this);
        writer.scheduleWithFixedDelay(() -> tick(false), 0, 250, TimeUnit.MILLISECONDS);
    }

    // Called by the bank, under its lock: only queue.

    @Override public void committed(Transaction transaction) {
        if (!offer(transaction)) missedTransactions.set(true);
    }

    @Override public void refused(Refusal refusal) {
        if (!offer(refusal)) missedOther.incrementAndGet();
    }

    @Override public void notice(String text) { admin(text); }

    /** Adds a line to the admin log: a reload, an import, an error. */
    public void admin(String text) {
        if (!offer(new Notice(clock.instant(), text))) missedOther.incrementAndGet();
    }

    /**
     * Writes a report of an import from the old data, and a line in the admin log.
     *
     * @param broughtOver one line per record carried over
     * @param problems    one line per record that couldn't be read, with the record itself
     */
    public void importReport(String what, String source, List<String> broughtOver, List<String> problems) {
        if (!offer(new ImportReport(clock.instant(), what, source, List.copyOf(broughtOver), List.copyOf(problems)))) {
            missedOther.incrementAndGet();
            LOGGER.error("The import report for {} could not be queued: {} records brought over, {} problems {}",
                what, broughtOver.size(), problems.size(), problems);
        }
    }

    /** The report for {@link Bank#importOpeningBalances}: every balance, and every record that couldn't be read. */
    public void importedBalances(String source, LegacyBalances old, Currency currency) {
        List<String> lines = new ArrayList<>();
        old.units().forEach((account, units) ->
            lines.add(pad(display(account), 20) + "  " + pad(account.toString(), 45) + "  " + lpad(currency.format(units), 16)));
        importReport("balances", source, lines, old.problems());
    }

    /**
     * Adds an account's history from the old economy to its statement, as comment lines so they
     * can't be mistaken for bank transactions. The old entries were free text without amounts.
     */
    public void oldHistory(AccountId account, String source, List<String> entries) {
        if (!offer(new OldHistory(clock.instant(), account, source, List.copyOf(entries)))) {
            missedOther.incrementAndGet();
            LOGGER.error("The old history of {} could not be queued for its statement: {}", account, entries);
        }
    }

    /** Writes the transaction logs again from the start of the ledger, filling in whatever is missing. */
    public void rebuild() { rebuildAsked.set(true); }

    private boolean offer(Object event) {
        if (queued.incrementAndGet() > MAX_QUEUED) {
            queued.decrementAndGet();
            return false;
        }
        queue.add(event);
        return true;
    }

    // The writer thread.

    /** @param force also during the pause after an error, for {@link #flush()} */
    private void tick(boolean force) {
        if (!force && paused && System.nanoTime() - pausedUntil < 0) return;
        paused = false;
        Instant now = clock.instant();
        Object current = null;
        long lost = 0;
        try {
            if (rebuildAsked.getAndSet(false)) {
                ready = false;
                start(true);
            } else if (!ready) {
                start(false);
            }
            if (missedTransactions.getAndSet(false)) {
                note(now, "The records queue was full, catching up from the ledger");
                catchUp();
            }
            lost = missedOther.getAndSet(0);
            if (lost > 0) note(now, lost + " refusals or notices were not recorded because the records queue was full");
            lost = 0;
            while ((current = retry.peekFirst()) != null) {
                handle(current);
                retry.pollFirst();
            }
            while ((current = queue.poll()) != null) {
                queued.decrementAndGet();
                handle(current);
                current = null;
            }
            snapshotIfDue(now);
            endRepeatIfOver(now, false);
            for (Out out : open.values()) out.writer.flush();
            mark();
        } catch (IOException | RuntimeException e) {
            // Start over from written.txt later. The per-file numbers stop anything being written twice.
            // Transactions come back from the ledger; anything else is kept to be tried again.
            if (lost > 0) missedOther.addAndGet(lost);
            if (current != null && !(current instanceof Transaction) && retry.peekFirst() != current) retry.addFirst(current);
            LOGGER.error("Could not write the bank records in {}, trying again in {} seconds. The ledger is not affected.",
                folder, RETRY_AFTER_ERROR.toSeconds(), e);
            closeAll();
            ready = false;
            paused = true;
            pausedUntil = System.nanoTime() + RETRY_AFTER_ERROR.toNanos();
        }
    }

    private void handle(Object event) throws IOException {
        if (event instanceof Transaction tx) {
            if (tx.seq() <= seq) return;
            if (tx.seq() > seq + 1) catchUp();
            if (tx.seq() == seq + 1) write(tx);
        } else if (event instanceof Refusal r) {
            refusal(r);
        } else if (event instanceof Notice n) {
            note(n.time(), n.text());
        } else if (event instanceof ImportReport r) {
            report(r);
        } else if (event instanceof OldHistory h) {
            oldHistory(h);
        }
    }

    /**
     * Gets the running balances to where the logs got, then writes what is missing. The balances at
     * that point are worked out backwards from the bank's current ones, so only the missed part of
     * the ledger is read.
     */
    private void start(boolean fromScratch) throws IOException {
        long mark = fromScratch ? 0 : readMark();
        Ledger.State now = bank.snapshot();
        if (mark > now.seq()) {
            note(clock.instant(), "The records were written up to #" + mark + " but the ledger ends at #" + now.seq()
                + ". Was the ledger replaced? Writing the logs from the start of the ledger.");
            mark = 0;
        }
        long written = mark;
        balances.clear();
        seq = 0;
        if (written > 0) {
            balances.putAll(now.balances());
            long[] at = {now.seq()};
            bank.transactionsNewestFirst(tx -> {
                if (tx.seq() <= written) return false;
                if (tx.seq() <= at[0]) {
                    for (Posting p : tx.postings()) balances.merge(p.holding(), -p.change(), Math::addExact);
                    at[0] = tx.seq() - 1;
                }
                return true;
            });
            if (at[0] != written) throw new IOException("The ledger does not reach back to #" + written);
            seq = written;
        }
        ready = true;
        long before = seq;
        catchUp();
        if (fromScratch) note(clock.instant(), "Rebuilt the transaction logs from the ledger, up to #" + seq);
        else if (seq > before) note(clock.instant(), "Caught up " + (seq - before) + " transactions from the ledger that were not in the logs yet");
    }

    private void catchUp() throws IOException {
        IOException[] failed = {null};
        bank.transactionsAfter(seq, tx -> {
            if (tx.seq() != seq + 1) {
                failed[0] = new IOException("The ledger skips from #" + seq + " to #" + tx.seq());
                return false;
            }
            try {
                write(tx);
                return true;
            } catch (IOException e) {
                failed[0] = e;
                return false;
            }
        });
        if (failed[0] != null) throw failed[0];
    }

    // Transactions

    private void write(Transaction tx) throws IOException {
        Map<Holding, long[]> beforeAfter = new LinkedHashMap<>();
        for (Posting p : tx.postings()) {
            long before = balances.getOrDefault(p.holding(), 0L);
            long after = Math.addExact(before, p.change());
            balances.put(p.holding(), after);
            beforeAfter.merge(p.holding(), new long[]{before, after}, (a, b) -> new long[]{a[0], b[1]});
        }
        LocalDate day = tx.time().atZone(zone).toLocalDate();
        String head = TIME.format(tx.time().atZone(zone)) + "  " + String.format(Locale.ROOT, "#%-9d", tx.seq()) + "  ";
        String shared = head + reasonColumn(tx.reason()) + "  " + lpad(amount(tx.postings()), 16) + "  "
            + pad(sides(tx.postings()), 36) + "  by " + pad(by(tx.by()), 18) + "  "
            + (beforeAfter.size() > MANY_ACCOUNTS ? beforeAfter.size() + " accounts, see their statements" : balancesText(beforeAfter))
            + note(tx.note()) + fullReason(tx.reason());

        append(folder.resolve("transactions").resolve(day + ".log"), tx.seq(), shared, () -> List.of(
            "# Bank transactions on " + day + ". Times are in " + zone + ".",
            pad("# time", 28) + pad("transaction", 12) + pad("reason", REASON_WIDTH + 2) + lpad("amount", 16) + "  "
                + pad("from -> to", 38) + pad("caused by", 23) + "balances before -> after, note"));
        String kind = kind(tx.reason());
        String month = MONTH.format(day);
        append(folder.resolve("reasons").resolve(kind).resolve(month + ".log"), tx.seq(), shared, () -> List.of(
            "# Bank transactions with a reason starting with '" + kind + "', " + month + ". Times are in " + zone + "."));

        Set<AccountId> accounts = new LinkedHashSet<>();
        for (Posting p : tx.postings()) accounts.add(p.holding().account());
        for (AccountId account : accounts) statement(account, tx, head, beforeAfter);
        seq = tx.seq();
    }

    /**
     * The folder under {@code reasons/}: the first part of a built-in reason, or {@code mod-<modid>}
     * for a mod's, so a mod id can't land in a built-in kind's folder.
     */
    static String kind(String reason) {
        int colon = reason.indexOf(':');
        if (colon > 0) return "mod-" + safe(reason.substring(0, colon));
        return safe(reason.contains(".") ? reason.substring(0, reason.indexOf('.')) : reason);
    }

    private void oldHistory(OldHistory h) throws IOException {
        Path file = statementFile(h.account());
        if (hasOldHistory(file)) return;
        Out out = out(file, () -> statementHeader(h.account()));
        out.line("# Old history from " + clean(h.source(), 200) + ", imported " + TIME.format(h.time().atZone(zone))
            + ". Oldest first. These are not bank transactions:");
        for (String entry : h.entries()) out.line("#   " + clean(entry, 400));
        out.line(OLD_HISTORY_END);
    }

    /**
     * Whether a statement already ends an old history block: the import ran before and a crash
     * kept it from noting so. Reads the whole file, but this happens once per player.
     */
    private boolean hasOldHistory(Path file) throws IOException {
        Out open = this.open.get(file);
        if (open != null) open.writer.flush();
        if (!Files.exists(file)) return false;
        // InputStreamReader replaces bytes that are not UTF-8 instead of failing.
        try (BufferedReader in = new BufferedReader(new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                if (line.equals(OLD_HISTORY_END)) return true;
            }
        }
        return false;
    }

    private Path statementFile(AccountId account) {
        return folder.resolve("accounts").resolve(safe(account.kind()) + "-" + safe(account.id()) + ".log");
    }

    private List<String> statementHeader(AccountId account) {
        return List.of(
            "# Statement of account " + clean(account.toString(), 100) + ". Times are in " + zone + ".",
            pad("# time", 28) + pad("transaction", 12) + pad("reason", REASON_WIDTH + 2) + lpad("change", 16) + "  "
                + pad("balance before -> after", 34) + pad("other side", 36) + "caused by, note");
    }

    private void statement(AccountId account, Transaction tx, String head, Map<Holding, long[]> beforeAfter) throws IOException {
        List<String> change = new ArrayList<>(), balance = new ArrayList<>();
        boolean paying = false;
        for (Map.Entry<Holding, long[]> e : beforeAfter.entrySet()) {
            if (!e.getKey().account().equals(account)) continue;
            long[] ba = e.getValue();
            String currency = e.getKey().currency();
            change.add((ba[1] >= ba[0] ? "+" : "") + money(ba[1] - ba[0], currency));
            balance.add(money(ba[0], currency) + " -> " + money(ba[1], currency));
            paying |= ba[1] < ba[0];
        }
        List<AccountId> others = new ArrayList<>();
        for (Posting p : tx.postings()) {
            AccountId other = p.holding().account();
            if (!other.equals(account) && !others.contains(other) && (p.change() > 0 == paying)) others.add(other);
        }
        String name = account.isSystem() ? null : known(account);
        String line = head + reasonColumn(tx.reason()) + "  " + lpad(String.join(", ", change), 16) + "  "
            + pad(String.join(", ", balance), 32) + "  " + pad((paying ? "to " : "from ") + list(others), 34)
            + "  by " + pad(by(tx.by()), 18) + note(tx.note()) + fullReason(tx.reason());
        Out out = append(statementFile(account), tx.seq(), null, () -> statementHeader(account));
        if (out == null) return;
        if (name != null && !name.equals(out.lastName)) {
            out.line("# Name: " + name);
            out.lastName = name;
        }
        out.line(line);
        out.lastSeq = tx.seq();
    }

    /**
     * Appends a transaction line unless the file already has it. Returns the file, or null if the
     * line is already there. With a null line, the caller writes it.
     */
    private Out append(Path file, long txSeq, String line, Supplier<List<String>> header) throws IOException {
        Out out = out(file, header);
        if (txSeq <= out.lastSeq) return null;
        if (line != null) {
            out.line(line);
            out.lastSeq = txSeq;
        }
        return out;
    }

    // Refusals

    private void refusal(Refusal r) throws IOException {
        List<Object> key = List.of(r.reason(), r.by(), r.note(), r.moves(), r.why());
        Path file = folder.resolve("refused").resolve(r.time().atZone(zone).toLocalDate() + ".log");
        if (repeat != null && repeat.key.equals(key) && repeat.file.equals(file)
            && r.time().isBefore(repeat.first.plus(REPEAT_WINDOW))) {
            repeat.count++;
            repeat.last = r.time();
            return;
        }
        endRepeatIfOver(r.time(), true);
        Map<String, Long> amounts = new LinkedHashMap<>();
        List<AccountId> from = new ArrayList<>(), to = new ArrayList<>();
        for (Payment.Move m : r.moves()) {
            amounts.merge(m.currency(), m.units(), (a, b) -> a + b);
            if (!from.contains(m.from())) from.add(m.from());
            if (!to.contains(m.to())) to.add(m.to());
        }
        List<String> amount = new ArrayList<>();
        amounts.forEach((currency, units) -> amount.add(money(units, currency)));
        String why = r.why().why().name().toLowerCase(Locale.ROOT).replace('_', ' ')
            + (r.why().account() == null ? "" : " (" + display(r.why().account()) + ")");
        String line = TIME.format(r.time().atZone(zone)) + "  " + pad("refused", 10) + "  " + reasonColumn(r.reason()) + "  "
            + lpad(String.join(" + ", amount), 16) + "  " + pad(list(from) + " -> " + list(to), 36)
            + "  by " + pad(by(r.by()), 18) + "  why: " + why + note(r.note()) + fullReason(r.reason());
        out(file, () -> List.of("# Refused payments on " + file.getFileName().toString().replace(".log", "")
            + ". Nothing changed for any of them. Times are in " + zone + ".")).line(line);
        repeat = new Repeat(key, r.time(), file);
    }

    /** Writes how often the last refusal repeated, once its window is over (or right away if {@code now}). */
    private void endRepeatIfOver(Instant time, boolean now) throws IOException {
        if (repeat == null || (!now && time.isBefore(repeat.first.plus(REPEAT_WINDOW)))) return;
        if (repeat.count > 0) {
            out(repeat.file, List::of).line(" ".repeat(SEQ_COLUMN) + "the same refusal " + repeat.count + " more time"
                + (repeat.count == 1 ? "" : "s") + ", the last at " + TIME.format(repeat.last.atZone(zone)));
        }
        repeat = null;
    }

    // Balances, imports, admin

    private void snapshotIfDue(Instant now) throws IOException {
        LocalDate today = now.atZone(zone).toLocalDate();
        // Not before the first transaction: at the first start the records begin before the import, and an
        // empty list taken then would stand for the whole day.
        if (today.equals(snapshotDay) || seq == 0) return;
        Path file = folder.resolve("balances").resolve(today + ".txt");
        if (!Files.exists(file)) {
            List<String> lines = new ArrayList<>();
            lines.add("# Every balance after transaction #" + seq + ", taken " + TIME.format(now.atZone(zone)) + ".");
            lines.add("# Money in circulation is what players and other non-system accounts hold. The system accounts are the");
            lines.add("# server's side: the server account goes below zero by the money it has created.");
            Map<String, List<Map.Entry<Holding, Long>>> byCurrency = new java.util.TreeMap<>();
            balances.entrySet().forEach(e -> byCurrency.computeIfAbsent(e.getKey().currency(), c -> new ArrayList<>()).add(e));
            for (Map.Entry<String, List<Map.Entry<Holding, Long>>> c : byCurrency.entrySet()) {
                List<Map.Entry<Holding, Long>> rows = new ArrayList<>(c.getValue());
                rows.sort(Comparator.comparing((Map.Entry<Holding, Long> e) -> e.getKey().account().isSystem())
                    .thenComparing(Map.Entry::getValue, Comparator.reverseOrder()));
                long circulating = 0; int holders = 0;
                lines.add("");
                lines.add("Currency " + clean(c.getKey(), 40));
                for (Map.Entry<Holding, Long> e : rows) {
                    AccountId account = e.getKey().account();
                    if (!account.isSystem()) { circulating = Math.addExact(circulating, e.getValue()); holders++; }
                    lines.add("  " + pad(display(account), 20) + "  " + pad(clean(account.toString(), 60), 45) + "  " + lpad(money(e.getValue(), c.getKey()), 18));
                }
                lines.add("  Money in circulation: " + money(circulating, c.getKey()) + " in " + holders + " accounts");
            }
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temp, lines, StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
            } catch (FileAlreadyExistsException someoneElse) {
                Files.deleteIfExists(temp);
            }
        }
        snapshotDay = today;
    }

    private void report(ImportReport r) throws IOException {
        if (r.file == null) {
            Path dir = Files.createDirectories(folder.resolve("imports"));
            String base = FILE_TIME.format(r.time.atZone(zone)) + "-" + safe(r.what);
            Path file = dir.resolve(base + ".txt");
            for (int i = 2; Files.exists(file); i++) file = dir.resolve(base + "-" + i + ".txt");
            List<String> lines = new ArrayList<>();
            lines.add("# Import of " + clean(r.what, 60) + " from " + clean(r.source, 200) + ", " + TIME.format(r.time.atZone(zone)) + ".");
            lines.add("# The old data was only read. It is still where it was and stays the backup.");
            lines.add("");
            lines.add("Brought over: " + r.broughtOver.size());
            for (String s : r.broughtOver) lines.add("  " + clean(s, 400));
            lines.add("");
            lines.add("Could not be read, NOT brought over: " + r.problems.size());
            for (String s : r.problems) lines.add("  " + clean(s, 400));
            Files.write(file, lines, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            r.file = file;
        }
        note(r.time, "Import of " + r.what + " from " + r.source + ": " + r.broughtOver.size() + " brought over, "
            + r.problems.size() + " could not be read. See imports/" + r.file.getFileName());
    }

    private void note(Instant time, String text) throws IOException {
        Path file = folder.resolve("admin").resolve(MONTH.format(time.atZone(zone)) + ".log");
        out(file, () -> List.of("# Bank admin events. Times are in " + zone + ".")).line(TIME.format(time.atZone(zone)) + "  " + clean(text, 1000));
    }

    // Files

    private Out out(Path file, Supplier<List<String>> header) throws IOException {
        Out out = open.get(file);
        if (out != null) return out;
        Files.createDirectories(file.getParent());
        boolean fresh = !Files.exists(file) || Files.size(file) == 0;
        List<String> known = fresh ? header.get() : tail(file);
        out = new Out(Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND));
        open.put(file, out);
        if (open.size() > MAX_OPEN_FILES) {
            Iterator<Out> eldest = open.values().iterator();
            Out closing = eldest.next();
            eldest.remove();
            closing.writer.close();
        }
        for (String line : known) {
            if (fresh) out.line(line);
            long lineSeq = seqOf(line);
            if (lineSeq > 0) out.lastSeq = lineSeq;
            if (line.startsWith("# Name: ")) out.lastName = line.substring(8);
        }
        return out;
    }

    /** The last lines of a file: enough to find the last transaction and name in it. */
    private static List<String> tail(Path file) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "r")) {
            long start = Math.max(0, f.length() - 32 * 1024);
            byte[] bytes = new byte[(int) (f.length() - start)];
            f.seek(start);
            f.readFully(bytes);
            List<String> lines = new ArrayList<>(List.of(new String(bytes, StandardCharsets.UTF_8).split("\r?\n")));
            if (start > 0 && !lines.isEmpty()) lines.remove(0);
            return lines;
        }
    }

    static long seqOf(String line) {
        if (line.length() <= SEQ_COLUMN + 1 || line.charAt(SEQ_COLUMN) != '#' || line.charAt(0) == '#') return 0;
        int end = SEQ_COLUMN + 1;
        while (end < line.length() && Character.isDigit(line.charAt(end))) end++;
        return end == SEQ_COLUMN + 1 ? 0 : Long.parseLong(line.substring(SEQ_COLUMN + 1, end));
    }

    private long readMark() {
        try {
            String text = Files.readString(folder.resolve("written.txt"));
            return Long.parseLong(text.substring(0, text.indexOf('\n')).strip());
        } catch (IOException | RuntimeException missing) {
            return 0;
        }
    }

    private void mark() throws IOException {
        if (seq == markedSeq) return;
        Files.createDirectories(folder);
        Path temp = folder.resolve("written.txt.tmp");
        Files.writeString(temp, seq + "\n# The transaction logs hold everything up to this transaction. Delete this file to rebuild them.\n");
        Files.move(temp, folder.resolve("written.txt"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        markedSeq = seq;
    }

    private void closeAll() {
        for (Out out : open.values()) {
            try {
                out.writer.close();
            } catch (IOException ignored) {
                // Already reported by the write that failed.
            }
        }
        open.clear();
        repeat = null;
    }

    int openFiles() { return open.size(); }

    /**
     * Writes everything queued so far and waits for it, also right after a write error.
     *
     * @return true if all of it is written; false if something is still waiting after an error
     */
    public boolean flush() {
        try {
            return writer.submit(() -> {
                tick(true);
                return !paused && retry.isEmpty() && queue.isEmpty();
            }).get(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            LOGGER.warn("The bank records did not finish writing in time", e);
        }
        return false;
    }

    /** Writes what is still queued and closes the files. Close this before the bank. */
    @Override public void close() {
        bank.removeListener(this);
        flush();
        writer.shutdown();
        try {
            writer.awaitTermination(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            endRepeatIfOver(clock.instant(), true);
            for (Out out : open.values()) out.writer.flush();
        } catch (IOException e) {
            LOGGER.error("Could not write the last bank records", e);
        }
        closeAll();
    }

    // Text

    private String display(AccountId account) {
        if (account.isSystem()) return clean(account.id(), 40);
        String name = known(account);
        if (name != null) return name;
        return account.playerUuid().map(u -> u.toString().substring(0, 8)).orElse(clean(account.toString(), 60));
    }

    private String known(AccountId account) {
        try {
            String name = names.apply(account);
            return name == null || name.isBlank() ? null : clean(name, 40);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Shows a player's name if {@code by} is a UUID or player account, otherwise the text. */
    private String by(String by) {
        try {
            AccountId account = by.contains(":") ? AccountId.parse(by) : AccountId.player(UUID.fromString(by));
            if (account.playerUuid().isPresent()) return display(account);
        } catch (RuntimeException notAnAccount) {
            // Plain text, such as "console".
        }
        return clean(by, 40);
    }

    private String sides(List<Posting> postings) {
        List<AccountId> from = new ArrayList<>(), to = new ArrayList<>();
        for (Posting p : postings) {
            List<AccountId> side = p.change() < 0 ? from : to;
            if (!side.contains(p.holding().account())) side.add(p.holding().account());
        }
        return list(from) + " -> " + list(to);
    }

    private String list(List<AccountId> accounts) {
        if (accounts.isEmpty()) return "nobody";
        if (accounts.size() > MANY_ACCOUNTS) return accounts.size() + " accounts";
        List<String> shown = new ArrayList<>();
        for (AccountId a : accounts) shown.add(display(a));
        return String.join(", ", shown);
    }

    /** What was paid: everything that went into an account, per currency. */
    private String amount(List<Posting> postings) {
        Map<String, Long> paid = new LinkedHashMap<>();
        for (Posting p : postings) paid.merge(p.holding().currency(), Math.max(0, p.change()), Math::addExact);
        List<String> parts = new ArrayList<>();
        paid.forEach((currency, units) -> parts.add(money(units, currency)));
        return String.join(" + ", parts);
    }

    private String balancesText(Map<Holding, long[]> beforeAfter) {
        List<String> parts = new ArrayList<>();
        beforeAfter.forEach((h, ba) -> parts.add(display(h.account()) + " " + money(ba[0], h.currency()) + " -> " + money(ba[1], h.currency())));
        return String.join(", ", parts);
    }

    private String money(long units, String currency) {
        Currency c = currencies.get(currency);
        return c != null ? c.format(units) : units + " " + clean(currency, 20);
    }

    /** The reason, padded or cut to {@link #REASON_WIDTH} so the columns after it stay in line. */
    private static String reasonColumn(String reason) {
        String text = clean(reason, 200);
        return text.length() <= REASON_WIDTH ? pad(text, REASON_WIDTH) : text.substring(0, REASON_WIDTH - 3) + "...";
    }

    /** At the end of the line, a reason that {@link #reasonColumn} had to cut. */
    private static String fullReason(String reason) {
        String text = clean(reason, 200);
        return text.length() <= REASON_WIDTH ? "" : "  reason: " + text;
    }

    private static String note(String note) {
        return note.isEmpty() ? "" : "  \"" + clean(note, 200).replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /**
     * Makes text safe for one line: control, format (such as right-to-left overrides) and line
     * separator characters become {@code ?}, and long text is cut.
     */
    static String clean(String text, int max) {
        StringBuilder sb = new StringBuilder();
        text.codePoints().limit(max + 1L).forEach(cp -> {
            int type = Character.getType(cp);
            boolean bad = Character.isISOControl(cp) || type == Character.FORMAT || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR || type == Character.SURROGATE || type == Character.UNASSIGNED;
            sb.appendCodePoint(bad ? '?' : cp);
        });
        if (sb.codePointCount(0, sb.length()) > max) return sb.substring(0, sb.offsetByCodePoints(0, max)) + "...";
        return sb.toString();
    }

    /** A file name part with only letters, digits, {@code _} and {@code -}; changed names get a checksum so they stay unique. */
    static String safe(String text) {
        String safe = text.replaceAll("[^A-Za-z0-9_-]", "_");
        if (safe.length() > 64) safe = safe.substring(0, 64);
        if (safe.equals(text) && !safe.isEmpty()) return safe;
        CRC32 crc = new CRC32();
        crc.update(text.getBytes(StandardCharsets.UTF_8));
        return safe + "-" + String.format("%08x", crc.getValue());
    }

    private static String pad(String text, int width) {
        return text.length() >= width ? text : text + " ".repeat(width - text.length());
    }

    private static String lpad(String text, int width) {
        return text.length() >= width ? text : " ".repeat(width - text.length()) + text;
    }
}
