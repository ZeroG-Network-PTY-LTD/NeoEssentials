package com.zerog.neoessentials.webdashboard.util;

/**
 * Who made a change through the web dashboard, for records such as the bank's and the shops'.
 * The login comes from the {@code auth-username} attribute the dashboard's login check sets:
 * a dashboard user's name, or {@code apikey:<label>} for an API key.
 */
public final class DashboardActor {
    private DashboardActor() {}

    /**
     * {@code dashboard:<login>}, or {@code dashboard} if the login is unknown. Only letters,
     * digits and {@code _ . - : @} are kept (others become {@code _}), at most 64 of them, so a
     * record stays one line.
     */
    public static String of(Object login) {
        if (!(login instanceof String name) || name.isBlank()) return "dashboard";
        StringBuilder clean = new StringBuilder();
        for (char c : name.trim().toCharArray()) {
            if (clean.length() >= 64) break;
            clean.append(Character.isLetterOrDigit(c) && c < 128 || "_.-:@".indexOf(c) >= 0 ? c : '_');
        }
        return "dashboard:" + clean;
    }
}
