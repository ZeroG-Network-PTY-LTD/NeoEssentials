package com.zerog.neoessentials.api.economy;

import com.zerog.neoessentials.money.api.ApiEconomy;

/**
 * Where another mod gets the NeoEssentials economy. See the package documentation for how to
 * depend on it without making NeoEssentials required.
 *
 * <pre>{@code
 * EconomyApi economy = NeoEssentialsEconomy.api();
 * if (economy.isAvailable()) {
 *     economy.payNow(PaymentRequest.give(PaymentReason.of("mymod", "quest.reward"), player.getUUID(), new BigDecimal("25")));
 * }
 * }</pre>
 */
public final class NeoEssentialsEconomy {
    /**
     * The version of this API that a mod was compiled against. Java copies this constant into the
     * mod's own classes, so compare it with {@link #runtimeApiVersion()} to see what is installed.
     */
    public static final String API_VERSION = "1.0.0";

    private NeoEssentialsEconomy() {}

    /**
     * The economy. Never null and the same object for the whole game, so it may be kept in a
     * field. While the economy is off, every call refuses or fails; see {@link EconomyApi#isAvailable()}.
     */
    public static EconomyApi api() {
        return ApiEconomy.INSTANCE;
    }

    /** The version of this API that is installed, which may be newer than {@link #API_VERSION}. */
    public static String runtimeApiVersion() {
        // Runs in the installed jar, so this is the installed constant, not the caller's copy.
        return API_VERSION;
    }

    /** Whether the installed API is at least {@code major.minor}, with the same major version. */
    public static boolean isAtLeast(int major, int minor) {
        String[] parts = runtimeApiVersion().split("\\.");
        int installedMajor = Integer.parseInt(parts[0]);
        int installedMinor = Integer.parseInt(parts[1]);
        return installedMajor == major && installedMinor >= minor;
    }
}
