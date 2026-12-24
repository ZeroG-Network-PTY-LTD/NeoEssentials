package com.zerog.neoessentials.api.economy;

import java.util.Objects;
import java.util.UUID;

/**
 * Who holds money. Match on the type with {@code instanceof}, never with record patterns, so new
 * components in later versions don't break a mod.
 */
public sealed interface AccountRef {
    /** A player's account. It opens when the player first joins. */
    record Player(UUID uuid) implements AccountRef {
        public Player { Objects.requireNonNull(uuid); }
    }

    /**
     * The server's side of a payment: money paid to a player out of nowhere comes from here, money
     * spent on the server goes here. It may go below zero.
     */
    record Server() implements AccountRef {}

    /** Where taxes end up, such as the tax on {@code /pay} and auction sales. */
    record Tax() implements AccountRef {}

    /**
     * An account this API has no name for, such as a future shared account. Only appears in what is
     * read; a payment with it is refused when it is built.
     */
    record Other(String id) implements AccountRef {
        public Other { Objects.requireNonNull(id); }
    }

    static AccountRef player(UUID uuid) { return new Player(uuid); }

    static AccountRef server() { return new Server(); }

    static AccountRef tax() { return new Tax(); }
}
