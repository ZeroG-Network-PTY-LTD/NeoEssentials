package com.zerog.neoessentials.crates;

import com.google.gson.JsonObject;

import com.zerog.neoessentials.util.Place;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Reads what the old crates kept in the DataStore. Only reads: the old records stay where they
 * are, as the backup. Every record that can't be understood is listed in {@code problems} with
 * the record itself, so nothing is dropped without a word.
 *
 * <ul>
 *   <li>{@code crate_keys}: {@code "<uuid>:<crate>" -> {"count": n}}
 *   <li>{@code crate_blocks}: {@code "<dimension>@<x>,<y>,<z>" -> {"crateId": "..."}}
 *   <li>{@code crate_block_holograms}: same ids {@code -> {"hologramId": "..."}}
 *   <li>{@code crate_history}: {@code "<uuid>:<millis>" -> {"player", "crate", "reward", "timestamp"}}
 * </ul>
 */
public final class OldCrateData {
    public static final String KEYS = "crate_keys";
    public static final String BLOCKS = "crate_blocks";
    public static final String HOLOGRAMS = "crate_block_holograms";
    public static final String HISTORY = "crate_history";

    /**
     * @param lines    one readable line per record brought over
     * @param problems one line per record that could not be read, with the record
     */
    public record Found<T>(T values, List<String> lines, List<String> problems) {}

    public record Placement(String crate, String hologram) {}

    public record OldOpening(String key, UUID player, String crate, String reward, Instant time) {}

    private OldCrateData() {}

    /** Key balances by player and lowercase crate id. Zero balances are listed but not brought over. */
    public static Found<Map<UUID, Map<String, Integer>>> keys(Map<String, JsonObject> records) {
        Map<UUID, Map<String, Integer>> keys = new LinkedHashMap<>();
        List<String> lines = new ArrayList<>(), problems = new ArrayList<>();
        new TreeMap<>(records).forEach((id, record) -> {
            try {
                int colon = id.indexOf(':');
                UUID player = UUID.fromString(id.substring(0, colon));
                String crate = CrateState.id(id.substring(colon + 1));
                if (crate.isEmpty()) throw new IllegalArgumentException("no crate");
                int count = record.get("count").getAsInt();
                if (count < 0) throw new IllegalArgumentException("negative count");
                if (count == 0) {
                    lines.add(player + "  " + crate + "  0 keys, nothing to bring over");
                    return;
                }
                keys.computeIfAbsent(player, p -> new LinkedHashMap<>()).merge(crate, count, Math::addExact);
                lines.add(player + "  " + crate + "  " + count + " keys");
            } catch (RuntimeException e) {
                problems.add(id + ": " + record);
            }
        });
        return new Found<>(keys, lines, problems);
    }

    /** Crate blocks, with the hologram each one had. A hologram link without a crate block is a problem: it is not brought over. */
    public static Found<Map<String, Placement>> blocks(Map<String, JsonObject> blocks, Map<String, JsonObject> holograms) {
        Map<String, Placement> found = new LinkedHashMap<>();
        List<String> lines = new ArrayList<>(), problems = new ArrayList<>();
        new TreeMap<>(blocks).forEach((pos, record) -> {
            try {
                if (Place.parse(pos).isEmpty()) throw new IllegalArgumentException("not a place: " + pos);
                String crate = CrateState.id(record.get("crateId").getAsString());
                if (crate.isEmpty()) throw new IllegalArgumentException("no crate");
                JsonObject link = holograms.get(pos);
                String hologram = link != null && link.has("hologramId") ? link.get("hologramId").getAsString() : "";
                found.put(pos, new Placement(crate, hologram));
                lines.add(pos + "  crate " + crate + (hologram.isEmpty() ? "" : ", hologram " + hologram));
            } catch (RuntimeException e) {
                problems.add(BLOCKS + " " + pos + ": " + record);
            }
        });
        new TreeMap<>(holograms).forEach((pos, record) -> {
            if (!found.containsKey(pos)) problems.add(HOLOGRAMS + " " + pos + ": " + record + " (no crate block there)");
        });
        return new Found<>(found, lines, problems);
    }

    /** The old openings, oldest first. */
    public static Found<List<OldOpening>> history(Map<String, JsonObject> records) {
        List<OldOpening> found = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        records.forEach((key, record) -> {
            try {
                found.add(new OldOpening(key, UUID.fromString(record.get("player").getAsString()),
                    CrateState.id(record.get("crate").getAsString()), record.get("reward").getAsString(),
                    Instant.ofEpochMilli(record.get("timestamp").getAsLong())));
            } catch (RuntimeException e) {
                problems.add(key + ": " + record);
            }
        });
        found.sort(Comparator.comparing(OldOpening::time).thenComparing(OldOpening::key));
        List<String> lines = new ArrayList<>();
        for (OldOpening o : found) lines.add(o.time() + "  " + o.player() + "  " + o.crate() + "  won " + o.reward());
        return new Found<>(found, lines, problems);
    }
}
