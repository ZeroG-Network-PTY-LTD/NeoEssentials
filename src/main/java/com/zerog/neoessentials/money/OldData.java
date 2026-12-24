package com.zerog.neoessentials.money;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zerog.neoessentials.storage.DataStore;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * Reads what the old economy left behind, without changing any of it. Each part comes from its
 * DataStore collection (JSON, YAML or MySQL, whatever the server uses), or, when that collection
 * is really empty, from the older single files that the old managers still migrated.
 *
 * <p>A read that fails throws: a collection that could not be read, or an old file that is not
 * valid JSON. It never counts as "no old data", so the import of that part stops and runs again
 * at the next start. A single record that can't be used is only listed as a problem.
 */
final class OldData {
    private OldData() {}

    /**
     * @param values   what could be read, by record id
     * @param problems one line per record that couldn't be read, with the record itself
     */
    record Found<T>(String source, Map<String, T> values, List<String> problems) {
        int count() { return values.size(); }
    }

    /** The files from before the DataStore existed. */
    record LegacyFiles(Path balances, Path activity, Path payToggles, Path history, Path worth) {
        static LegacyFiles in(Path dataFolder, Path configFolder) {
            return new LegacyFiles(dataFolder.resolve("balances.json"), dataFolder.resolve("balances_activity.json"),
                dataFolder.resolve("paytoggles.json"), dataFolder.resolve("transaction_history.json"),
                configFolder.resolve("worth.json"));
        }
    }

    /** Balance records in the {@code economy_balances} shape: {@code {"balance": "1.5", "lastActivity": 123}}. */
    static Found<JsonObject> balances(DataStore store, LegacyFiles legacy) throws IOException {
        Map<String, JsonObject> records = store.readAll("economy_balances");
        if (!records.isEmpty()) return new Found<>("the economy_balances storage collection", new LinkedHashMap<>(records), new ArrayList<>());
        Map<String, JsonObject> merged = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        String source = "the old files " + legacy.balances().getFileName() + " and " + legacy.activity().getFileName();
        readFile(legacy.balances(), problems, (id, value) -> {
            if (id.startsWith("_")) return null;
            merged.computeIfAbsent(id, k -> new JsonObject()).add("balance", value);
            return null;
        });
        readFile(legacy.activity(), problems, (id, value) -> {
            if (id.startsWith("_")) return null;
            JsonObject record = merged.computeIfAbsent(id, k -> new JsonObject());
            record.add("lastActivity", value);
            // The old migration gave an account with only an activity time a balance of zero.
            if (!record.has("balance")) record.addProperty("balance", "0");
            return null;
        });
        return new Found<>(source, merged, problems);
    }

    /** When each player last had a balance change, from the same balance records. */
    static Found<Long> activity(Found<JsonObject> balances) {
        Map<String, Long> times = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        balances.values().forEach((id, record) -> {
            if (!record.has("lastActivity")) return;
            try {
                UUID.fromString(id);
                times.put(id, record.get("lastActivity").getAsLong());
            } catch (RuntimeException e) {
                problems.add(id + ": " + record);
            }
        });
        return new Found<>(balances.source(), times, problems);
    }

    static Found<Boolean> payToggles(DataStore store, LegacyFiles legacy) throws IOException {
        Map<String, Boolean> toggles = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        Map<String, JsonObject> records = store.readAll("pay_toggles");
        if (!records.isEmpty()) {
            records.forEach((id, record) -> {
                try {
                    UUID.fromString(id);
                    // The old code read a missing "enabled" as false.
                    toggles.put(id, record.has("enabled") && record.get("enabled").getAsBoolean());
                } catch (RuntimeException e) {
                    problems.add(id + ": " + record);
                }
            });
            return new Found<>("the pay_toggles storage collection", toggles, problems);
        }
        readFile(legacy.payToggles(), problems, (id, value) -> {
            UUID.fromString(id);
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("not true or false");
            toggles.put(id, value.getAsBoolean());
            return null;
        });
        return new Found<>("the old file " + legacy.payToggles().getFileName(), toggles, problems);
    }

    /** Item prices by item id as the old economy wrote them; ids are normalized by {@link Prices}. */
    static Found<BigDecimal> worth(DataStore store, LegacyFiles legacy) throws IOException {
        Map<String, BigDecimal> prices = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        Map<String, JsonObject> records = store.readAll("item_worth");
        if (!records.isEmpty()) {
            records.forEach((id, record) -> {
                try {
                    prices.put(id, new BigDecimal(record.get("price").getAsString()));
                } catch (RuntimeException e) {
                    problems.add(id + ": " + record);
                }
            });
            return new Found<>("the item_worth storage collection", prices, problems);
        }
        Path file = legacy.worth();
        JsonObject root = readObject(file);
        if (root != null) {
            JsonObject worth = root.has("worth") && root.get("worth").isJsonObject() ? root.getAsJsonObject("worth") : root;
            for (Map.Entry<String, JsonElement> e : worth.entrySet()) {
                try {
                    prices.put(e.getKey(), new BigDecimal(e.getValue().getAsString()));
                } catch (RuntimeException bad) {
                    problems.add(e.getKey() + ": " + e.getValue());
                }
            }
        }
        return new Found<>("the old file " + file.getFileName(), prices, problems);
    }

    /** Each player's old history lines, oldest first. They are free text without amounts. */
    static Found<List<String>> history(DataStore store, LegacyFiles legacy) throws IOException {
        Map<String, List<String>> history = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        Map<String, JsonObject> records = store.readAll("transaction_history");
        if (!records.isEmpty()) {
            records.forEach((id, record) -> {
                try {
                    UUID.fromString(id);
                    history.put(id, lines(record.getAsJsonArray("entries")));
                } catch (RuntimeException e) {
                    problems.add(id + ": " + record);
                }
            });
            return new Found<>("the transaction_history storage collection", history, problems);
        }
        readFile(legacy.history(), problems, (id, value) -> {
            UUID.fromString(id);
            history.put(id, lines(value.getAsJsonArray()));
            return null;
        });
        return new Found<>("the old file " + legacy.history().getFileName(), history, problems);
    }

    /**
     * An old file as a JSON object, or null if there is no such file.
     *
     * @throws IOException if it exists but can't be read or is not a JSON object
     */
    static JsonObject readObject(Path file) throws IOException {
        if (!Files.exists(file)) return null;
        try {
            return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            throw new IOException("the old file " + file.toAbsolutePath() + " could not be read (" + e.getMessage()
                + "). Fix it, or move it away if it holds nothing worth keeping", e);
        }
    }

    private static List<String> lines(com.google.gson.JsonArray array) {
        List<String> lines = new ArrayList<>();
        for (JsonElement e : array) lines.add(e.getAsString());
        return lines;
    }

    /** Reads a {@code {"id": value}} file, handing each entry over; an entry that throws is a problem. */
    private static void readFile(Path file, List<String> problems, BiFunction<String, JsonElement, Void> each) throws IOException {
        JsonObject root = readObject(file);
        if (root == null) return;
        for (Map.Entry<String, JsonElement> e : root.entrySet()) {
            try {
                each.apply(e.getKey(), e.getValue());
            } catch (RuntimeException bad) {
                problems.add(file.getFileName() + " " + e.getKey() + ": " + e.getValue());
            }
        }
    }
}
