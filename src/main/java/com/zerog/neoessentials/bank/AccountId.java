package com.zerog.neoessentials.bank;

import java.util.Optional;
import java.util.UUID;

/**
 * Who holds money. {@code kind} leaves room for shared accounts later (a team, a town).
 *
 * <p>{@code system} accounts are the server's side of a payment. New money comes out of one and
 * spent money goes into one, so they may go below zero and no limits apply to them.
 */
public record AccountId(String kind, String id) {
    private static final String SYSTEM = "system";
    private static final String PLAYER = "player";

    /** Where money is created and destroyed: opening balances, {@code /eco give}, admin shops. */
    public static final AccountId SERVER = system("server");
    /** Where payment tax ends up. */
    public static final AccountId TAX = system("tax");

    public AccountId {
        if (!kind.matches("[a-z]+") || id.isEmpty()) throw new IllegalArgumentException("Bad account: " + kind + ":" + id);
    }

    public static AccountId player(UUID uuid) { return new AccountId(PLAYER, uuid.toString()); }
    public static AccountId system(String name) { return new AccountId(SYSTEM, name); }

    public static AccountId parse(String text) {
        int colon = text.indexOf(':');
        if (colon < 1) throw new IllegalArgumentException("Bad account: " + text);
        return new AccountId(text.substring(0, colon), text.substring(colon + 1));
    }

    public boolean isSystem() { return kind.equals(SYSTEM); }
    public Optional<UUID> playerUuid() { return kind.equals(PLAYER) ? Optional.of(UUID.fromString(id)) : Optional.empty(); }

    @Override public String toString() { return kind + ":" + id; }
}
