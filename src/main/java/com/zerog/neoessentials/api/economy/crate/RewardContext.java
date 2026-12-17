package com.zerog.neoessentials.api.economy.crate;

/**
 * Which opening a custom reward is given for. Only NeoEssentials makes these, so components may be
 * added in minor versions.
 *
 * @param openingId the number of this hand-over in the crate journal: the opening, or for a part
 *                  owed earlier, the entry that recorded it as owed
 * @param crateId   the crate's id, lowercase
 * @param rewardId  the reward's id in crates.json
 * @param late      true when given at a later join, not right after the opening
 */
public record RewardContext(long openingId, String crateId, String rewardId, boolean late) {}
