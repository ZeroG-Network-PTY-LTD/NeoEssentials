package com.zerog.neoessentials.crates;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * One crate from {@code crates.json}. Items stay JSON here ({@code {item, count, components}},
 * the format the old code wrote), and become item stacks only where the game needs them, so this
 * class works without Minecraft and saves back what it read.
 *
 * @param json the crate's own object in crates.json; admin commands change a copy and save it
 *             back, so fields this class doesn't know are kept
 */
public record CrateDefinition(String id, String displayName, String chatDisplayName, String crateKeyDisplayName, String block,
                              Animation animation, JsonObject keyItem, List<Reward> rewards, JsonObject json) {

    /** How the opening screen reveals the reward. It never changes which reward is drawn. */
    public enum Animation {
        /** A strip of rewards that scrolls and slows down onto the drawn one. Was called "roulette" (#156). */
        SCROLL,
        /** A few quick flickers before settling. */
        SEQUENTIAL,
        /** No animation. */
        INSTANT;

        /** Unknown or missing values mean {@code SEQUENTIAL}, as before. The old name "roulette" means {@link #SCROLL}. */
        public static Animation parse(String value) {
            if (value == null) return SEQUENTIAL;
            String name = value.trim().toUpperCase(Locale.ROOT);
            if (name.equals("ROULETTE")) return SCROLL;
            try {
                return valueOf(name);
            } catch (IllegalArgumentException e) {
                return SEQUENTIAL;
            }
        }
    }

    /**
     * One possible reward. Weights are relative; a weight of zero or less is never won.
     *
     * @param item  the item JSON, empty for none
     * @param money an amount of the main currency, paid through the bank, or null for none. New:
     *              the old crates could only pay money through a command
     * @param json  the reward as configured; its optional {@code "custom"} list holds parts of
     *              reward types other mods registered, see {@link #custom()}
     */
    public record Reward(String id, double weight, JsonObject item, BigDecimal money, List<String> commands,
                         boolean broadcastRare, String broadcastMessage, JsonObject json) {
        public boolean hasItem() { return item.has("item"); }

        /** @param fallbackId the id when the reward has none */
        public static Reward fromJson(JsonObject json, String fallbackId) {
            String id = json.has("id") ? json.get("id").getAsString() : fallbackId;
            BigDecimal money = null;
            if (json.has("money")) {
                money = json.get("money").getAsBigDecimal();
                if (money.signum() <= 0) throw new IllegalArgumentException("reward " + id + ": money must be above zero");
            }
            List<String> commands = new ArrayList<>();
            if (json.has("commands")) for (JsonElement c : json.getAsJsonArray("commands")) commands.add(c.getAsString());
            custom(json, id);
            return new Reward(id, json.has("weight") ? json.get("weight").getAsDouble() : 1.0,
                json.has("item") && json.get("item").isJsonObject() ? json.getAsJsonObject("item").deepCopy() : new JsonObject(),
                money, List.copyOf(commands),
                json.has("broadcastRare") && json.get("broadcastRare").getAsBoolean(),
                json.has("broadcastMessage") ? json.get("broadcastMessage").getAsString() : "",
                json.deepCopy());
        }

        /**
         * The parts of reward types other mods registered, such as
         * {@code {"type": "mymod:xp_levels", "levels": 5}}, in order. Copies.
         */
        public List<JsonObject> custom() { return custom(json, id); }

        /** @throws IllegalArgumentException unless {@code "custom"} is a list of objects that each name a type */
        private static List<JsonObject> custom(JsonObject json, String id) {
            if (!json.has("custom")) return List.of();
            if (!json.get("custom").isJsonArray()) throw new IllegalArgumentException("reward " + id + ": custom must be a list");
            List<JsonObject> parts = new ArrayList<>();
            for (JsonElement e : json.getAsJsonArray("custom")) {
                if (!e.isJsonObject() || !e.getAsJsonObject().has("type") || !e.getAsJsonObject().get("type").isJsonPrimitive()) {
                    throw new IllegalArgumentException("reward " + id + ": every custom part needs a \"type\"");
                }
                parts.add(e.getAsJsonObject().deepCopy());
            }
            return parts;
        }

        /** The reward as configured, with its id, so a won reward is handed over exactly as it was won. */
        public JsonObject toJson() {
            JsonObject copy = json.deepCopy();
            copy.addProperty("id", id);
            return copy;
        }
    }

    public CrateDefinition {
        rewards = List.copyOf(rewards);
    }

    /**
     * Reads one crate. Rewards without an id get one from their position ({@code reward1}, ...),
     * so the same file always gives the same ids; the old code made up a random one at every load.
     *
     * @throws RuntimeException if the crate can't be used; the message says why
     */
    public static CrateDefinition fromJson(String id, JsonObject json) {
        List<Reward> rewards = new ArrayList<>();
        if (json.has("rewards")) {
            JsonArray array = json.getAsJsonArray("rewards");
            for (int i = 0; i < array.size(); i++) rewards.add(Reward.fromJson(array.get(i).getAsJsonObject(), "reward" + (i + 1)));
        }
        JsonObject key = json.has("keyItem") && json.get("keyItem").isJsonObject() && json.getAsJsonObject("keyItem").has("item")
            ? json.getAsJsonObject("keyItem").deepCopy() : defaultKey();
        return new CrateDefinition(CrateState.id(id), text(json, "displayName", id), text(json, "chatDisplayName", null),
            text(json, "crateKeyDisplayName", null), text(json, "block", "minecraft:chest"),
            Animation.parse(text(json, "animation", null)), key, rewards, json.deepCopy());
    }

    /** All crates in a crates.json, by lowercase id. A crate that can't be read is left out and listed in {@code problems}. */
    public static Map<String, CrateDefinition> all(JsonObject root, List<String> problems) {
        Map<String, CrateDefinition> crates = new LinkedHashMap<>();
        if (!root.has("crates")) return crates;
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("crates").entrySet()) {
            try {
                crates.put(CrateState.id(e.getKey()), fromJson(e.getKey(), e.getValue().getAsJsonObject()));
            } catch (RuntimeException ex) {
                problems.add("crate '" + e.getKey() + "': " + ex.getMessage());
            }
        }
        return crates;
    }

    private static JsonObject defaultKey() {
        JsonObject key = new JsonObject();
        key.addProperty("item", "minecraft:tripwire_hook");
        key.addProperty("count", 1);
        return key;
    }

    private static String text(JsonObject json, String key, String fallback) {
        return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : fallback;
    }

    /** The name for chat, which can't animate. */
    public String chatName() { return chatDisplayName != null && !chatDisplayName.isEmpty() ? chatDisplayName : displayName; }

    /** The name of the physical key item. */
    public String keyName() { return crateKeyDisplayName != null && !crateKeyDisplayName.isEmpty() ? crateKeyDisplayName : "&6" + displayName + " Key"; }

    public boolean canBeWon() { return rewards.stream().anyMatch(r -> r.weight() > 0); }

    /** Picks a reward by weight, or null if none can be won. */
    public Reward pick(RandomGenerator random) {
        double total = 0;
        for (Reward r : rewards) if (r.weight() > 0) total += r.weight();
        if (total <= 0) return null;
        double roll = random.nextDouble() * total;
        Reward last = null;
        for (Reward r : rewards) {
            if (r.weight() <= 0) continue;
            last = r;
            roll -= r.weight();
            if (roll < 0) return r;
        }
        return last;
    }

    /** A reward's drop rate in percent, for the preview. */
    public double chance(Reward reward) {
        double total = 0;
        for (Reward r : rewards) if (r.weight() > 0) total += r.weight();
        return total <= 0 || reward.weight() <= 0 ? 0 : reward.weight() * 100 / total;
    }

    /** The rewards the preview shows: only those that can be drawn, so nothing is shown that nobody can get (#156). */
    public List<Reward> drawable() { return rewards.stream().filter(r -> r.weight() > 0).toList(); }

    /** A drop rate as the preview shows it: two decimals, and "<0.01" instead of "0.00" for very rare rewards (#156). */
    public static String rate(double percent) {
        if (percent <= 0) return "0";
        if (percent < 0.005) return "<0.01";
        return String.format(Locale.ROOT, "%.2f", percent);
    }
}
