package com.zerog.neoessentials.crates;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Crate wording and the drop rates the preview shows (#156). */
class CrateDefinitionTest {
    static CrateDefinition.Reward reward(String id, double weight) {
        JsonObject json = JsonParser.parseString("{\"id\":\"" + id + "\",\"weight\":" + weight + ",\"money\":1}").getAsJsonObject();
        return CrateDefinition.Reward.fromJson(json, id);
    }

    static CrateDefinition crate(CrateDefinition.Reward... rewards) {
        return new CrateDefinition("test", "Test", "", "", "minecraft:chest", CrateDefinition.Animation.SCROLL,
            new JsonObject(), List.of(rewards), new JsonObject());
    }

    @Test void theOldAnimationNameStillWorks() {
        assertEquals(CrateDefinition.Animation.SCROLL, CrateDefinition.Animation.parse("roulette"));
        assertEquals(CrateDefinition.Animation.SCROLL, CrateDefinition.Animation.parse(" Scroll "));
        assertEquals(CrateDefinition.Animation.INSTANT, CrateDefinition.Animation.parse("instant"));
        assertEquals(CrateDefinition.Animation.SEQUENTIAL, CrateDefinition.Animation.parse("nonsense"));
    }

    @Test void rewardsThatCanNeverBeDrawnAreNotShown() {
        CrateDefinition crate = crate(reward("a", 3), reward("never", 0), reward("b", 1));
        assertEquals(List.of("a", "b"), crate.drawable().stream().map(CrateDefinition.Reward::id).toList());
        double shown = crate.drawable().stream().mapToDouble(crate::chance).sum();
        assertEquals(100.0, shown, 1e-9, "the rates shown add up to 100");
    }

    @Test void veryRareRewardsDoNotShowAsZero() {
        assertEquals("25.00", CrateDefinition.rate(25));
        assertEquals("0.01", CrateDefinition.rate(0.005));
        assertEquals("<0.01", CrateDefinition.rate(0.0049));
        assertEquals("<0.01", CrateDefinition.rate(1e-9));
        assertEquals("0", CrateDefinition.rate(0));
        CrateDefinition crate = crate(reward("common", 99_999), reward("rare", 1));
        assertEquals("<0.01", CrateDefinition.rate(crate.chance(crate.rewards().get(1))));
    }
}
