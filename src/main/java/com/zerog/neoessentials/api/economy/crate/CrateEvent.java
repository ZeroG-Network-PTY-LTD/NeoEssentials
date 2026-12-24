package com.zerog.neoessentials.api.economy.crate;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

import java.util.List;

/**
 * Something happened with a crate. Fired on {@code NeoForge.EVENT_BUS}, on the server thread.
 * Listen to the nested classes.
 */
public abstract class CrateEvent extends Event {
    /** Which key paid for an opening. */
    public enum KeyKind { VIRTUAL, ITEM }

    private final ServerPlayer player;
    private final String crateId;

    protected CrateEvent(ServerPlayer player, String crateId) {
        this.player = player;
        this.crateId = crateId;
    }

    public ServerPlayer player() { return player; }
    /** The crate's id, lowercase. */
    public String crateId() { return crateId; }

    /**
     * A player is about to open a crate, before a key is spent. Cancel it and no key is spent and
     * a key item stays as it is. A listener that throws counts as a cancel.
     */
    public static class Open extends CrateEvent implements ICancellableEvent {
        private final KeyKind keyKind;
        private String message = "";

        /** Made by NeoEssentials. */
        public Open(ServerPlayer player, String crateId, KeyKind keyKind) {
            super(player, crateId);
            this.keyKind = keyKind;
        }

        public KeyKind keyKind() { return keyKind; }

        /** Stops the opening. {@code message} is shown to the player; empty for the general message. */
        public void cancel(String message) {
            this.message = message == null ? "" : message;
            setCanceled(true);
        }

        public String cancelMessage() { return message; }
    }

    /** A key was spent and the reward picked; the opening screen comes next. */
    public static class KeyUsed extends CrateEvent {
        private final KeyKind keyKind;
        private final long openingId;
        private final String rewardId;

        /** Made by NeoEssentials. */
        public KeyUsed(ServerPlayer player, String crateId, KeyKind keyKind, long openingId, String rewardId) {
            super(player, crateId);
            this.keyKind = keyKind;
            this.openingId = openingId;
            this.rewardId = rewardId;
        }

        public KeyKind keyKind() { return keyKind; }
        public long openingId() { return openingId; }
        /** The reward that was won. */
        public String rewardId() { return rewardId; }
    }

    /**
     * A reward was handed over: its item, money, custom parts and commands. Parts that could not
     * be given now (money while the economy is off, a custom part that asked for later) are owed
     * and come in a later event of their own with {@link #late()} true.
     */
    public static class RewardGiven extends CrateEvent {
        private final long openingId;
        private final String rewardId;
        private final List<String> outcome;
        private final boolean late;

        /** Made by NeoEssentials. */
        public RewardGiven(ServerPlayer player, String crateId, long openingId, String rewardId, List<String> outcome, boolean late) {
            super(player, crateId);
            this.openingId = openingId;
            this.rewardId = rewardId;
            this.outcome = List.copyOf(outcome);
            this.late = late;
        }

        public long openingId() { return openingId; }
        public String rewardId() { return rewardId; }
        /** What each part did, as written to the crate journal. */
        public List<String> outcome() { return outcome; }
        /** True when handed over at a later join, not right after the opening. */
        public boolean late() { return late; }
    }
}
