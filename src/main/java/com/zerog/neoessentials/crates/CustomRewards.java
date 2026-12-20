package com.zerog.neoessentials.crates;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.zerog.neoessentials.api.economy.crate.CrateRewardType;
import com.zerog.neoessentials.api.economy.crate.GiveResult;
import com.zerog.neoessentials.api.economy.crate.RewardContext;
import com.zerog.neoessentials.crates.CrateDefinition.Reward;
import com.zerog.neoessentials.crates.CrateState.Pending;
import com.zerog.neoessentials.money.api.ApiEvents;
import com.zerog.neoessentials.money.api.Extensions;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Reward parts of types other mods registered (the {@code "custom"} list of a reward in
 * crates.json): checked when crates.json is read, given at the hand-over.
 */
final class CustomRewards {
    private static final Logger LOGGER = LoggerFactory.getLogger(CustomRewards.class);

    private CustomRewards() {}

    /**
     * The crates whose custom parts all name a registered type that accepts them. The others are
     * left out and listed in {@code problems}, as crates that can't be read always were.
     */
    static Map<String, CrateDefinition> leaveOutBroken(Map<String, CrateDefinition> crates,
                                                       Function<String, Optional<CrateRewardType>> types, List<String> problems) {
        Map<String, CrateDefinition> usable = new LinkedHashMap<>();
        for (Map.Entry<String, CrateDefinition> e : crates.entrySet()) {
            String problem = problem(e.getValue(), types);
            if (problem == null) usable.put(e.getKey(), e.getValue());
            else problems.add("crate '" + e.getKey() + "': " + problem);
        }
        return usable;
    }

    private static String problem(CrateDefinition crate, Function<String, Optional<CrateRewardType>> types) {
        for (Reward reward : crate.rewards()) {
            for (JsonObject part : reward.custom()) {
                String typeId = part.get("type").getAsString();
                Optional<CrateRewardType> type = types.apply(typeId);
                if (type.isEmpty()) return "reward " + reward.id() + ": unknown reward type " + typeId + "; is the mod installed?";
                try {
                    type.get().validate(part.deepCopy());
                } catch (Throwable t) {
                    ApiEvents.rethrowIfFatal(t);
                    return "reward " + reward.id() + ", " + typeId + ": " + t.getMessage();
                }
            }
        }
        return null;
    }

    /** The part as the player is told it: what its type says, or the type id if it says nothing. */
    static String forPlayer(JsonObject part) {
        String typeId = part.get("type").getAsString();
        try {
            String text = Extensions.current().crateRewardType(typeId).map(t -> t.describe(part.deepCopy())).orElse("");
            return text == null || text.isBlank() ? typeId : text;
        } catch (Throwable t) {
            ApiEvents.rethrowIfFatal(t);
            return typeId;
        }
    }

    /** The part in a few words: what its type says, or the type id. */
    static String describe(JsonObject part) {
        String typeId = part.get("type").getAsString();
        try {
            String text = Extensions.current().crateRewardType(typeId).map(t -> t.describe(part.deepCopy())).orElse("");
            return text == null || text.isBlank() ? typeId : typeId + " (" + text + ")";
        } catch (Throwable t) {
            ApiEvents.rethrowIfFatal(t);
            return typeId;
        }
    }

    /**
     * Gives one part. {@link GiveResult.Later}, or a type that is not installed any more, is owed:
     * recorded with the crate book and given at the next join. An exception counts as failed.
     *
     * @return what happened, for the journal
     */
    static String give(ServerPlayer player, Pending p, JsonObject part, boolean late,
                       Function<String, Optional<CrateRewardType>> types, CrateBook book) {
        String typeId = part.get("type").getAsString();
        Optional<CrateRewardType> type = types.apply(typeId);
        if (type.isEmpty()) return owe(book, p, part, typeId, "reward type " + typeId + " is not installed");
        GiveResult result;
        try {
            result = type.get().give(player, part.deepCopy(), new RewardContext(p.id(), p.crate(), p.rewardId(), late));
        } catch (Throwable t) {
            // Also errors such as a missing class: the rest of the reward must still be handed over.
            ApiEvents.rethrowIfFatal(t);
            LOGGER.error("Crate reward type {} failed for reward #{}", typeId, p.id(), t);
            result = new GiveResult.Failed(String.valueOf(t));
        }
        if (result instanceof GiveResult.Given g) return "custom " + typeId + ": " + g.what();
        if (result instanceof GiveResult.Later l) return owe(book, p, part, typeId, l.why());
        String why = result instanceof GiveResult.Failed f ? f.why() : "no result";
        return "custom " + typeId + " FAILED: " + why;
    }

    private static String owe(CrateBook book, Pending p, JsonObject part, String typeId, String why) {
        JsonObject rest = new JsonObject();
        rest.addProperty("id", p.rewardId());
        JsonArray custom = new JsonArray();
        custom.add(part.deepCopy());
        rest.add("custom", custom);
        try {
            book.owe(p, rest, why);
            return "custom " + typeId + " NOT given (" + why + "), owed until the next join";
        } catch (IOException e) {
            LOGGER.error("Could not record custom reward {} owed for reward #{}", typeId, p.id(), e);
            return "custom " + typeId + " NOT given (" + why + ") and could not be recorded as owed";
        }
    }
}
