package com.zerog.neoessentials.api.economy;

import java.util.regex.Pattern;

/**
 * What a payment is for, such as {@code mymod:quest.reward}. It is stored with the transaction and
 * shown in the bank records, where a mod's transactions are filed under
 * {@code reasons/mod-<modid>/}.
 *
 * <p>NeoEssentials' own reasons (such as {@code shop.buy}) are shown through this API as
 * {@code neoessentials:shop.buy}. The namespace {@code neoessentials} is reserved: mods can't use it.
 *
 * @param namespace the mod id: a lowercase letter, then 1 to 63 lowercase letters, digits or {@code _}
 * @param path      dotted words of lowercase letters, digits and {@code _}, such as {@code quest.reward}
 */
public record PaymentReason(String namespace, String path) {
    /** The namespace of the reasons NeoEssentials uses itself. */
    public static final String NEOESSENTIALS = "neoessentials";
    private static final Pattern NAMESPACE = Pattern.compile("[a-z][a-z0-9_]{1,63}");
    private static final Pattern PATH = Pattern.compile("[a-z0-9_]+(\\.[a-z0-9_]+)*");
    /** The ledger stores up to 255 characters; this leaves room. */
    private static final int MAX_LENGTH = 128;

    /** @throws IllegalArgumentException if a part has the wrong form or the whole is too long */
    public PaymentReason {
        if (namespace == null || !NAMESPACE.matcher(namespace).matches()) throw new IllegalArgumentException("Bad namespace: " + namespace);
        if (path == null || !PATH.matcher(path).matches()) throw new IllegalArgumentException("Bad path: " + path);
        if (namespace.length() + 1 + path.length() > MAX_LENGTH) throw new IllegalArgumentException("Reason longer than " + MAX_LENGTH + " characters");
    }

    /**
     * A reason for a mod's payment.
     *
     * @throws IllegalArgumentException for a bad form, or the reserved namespace {@code neoessentials}
     */
    public static PaymentReason of(String modId, String path) {
        if (NEOESSENTIALS.equals(modId)) throw new IllegalArgumentException("The namespace neoessentials is reserved");
        return new PaymentReason(modId, path);
    }

    /**
     * Reads {@code modid:path}, as {@link #of} would make it.
     *
     * @throws IllegalArgumentException without a colon, for a bad form, or the reserved namespace
     */
    public static PaymentReason parse(String text) {
        int colon = text.indexOf(':');
        if (colon < 0) throw new IllegalArgumentException("A reason needs a namespace, such as mymod:quest.reward: " + text);
        return of(text.substring(0, colon), text.substring(colon + 1));
    }

    /** Whether NeoEssentials made the payment. */
    public boolean builtIn() { return NEOESSENTIALS.equals(namespace); }

    @Override public String toString() { return namespace + ":" + path; }
}
