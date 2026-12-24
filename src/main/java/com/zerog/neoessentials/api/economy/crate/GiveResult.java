package com.zerog.neoessentials.api.economy.crate;

import java.util.Objects;

/** What {@link CrateRewardType#give} did. Written to the crate journal. */
public sealed interface GiveResult {
    /** Given. @param what a few words for the journal, such as {@code 5 levels} */
    record Given(String what) implements GiveResult {
        public Given { Objects.requireNonNull(what); }
    }

    /** Could not be given and never will be. Recorded, not tried again. */
    record Failed(String why) implements GiveResult {
        public Failed { Objects.requireNonNull(why); }
    }

    /** Could not be given now. Recorded as owed and given at the player's next join. */
    record Later(String why) implements GiveResult {
        public Later { Objects.requireNonNull(why); }
    }
}
