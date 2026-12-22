package com.zerog.neoessentials.shop;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Reads what a player wrote on a shop sign, and writes the sign back neatly. The four lines:
 * <pre>
 *  1  owner: blank or [Shop] for yourself, or Admin Shop
 *  2  items per trade (1 to 3456), or [Command] on an Admin Shop sign
 *  3  prices: B 10, S 5, B 10:S 5; FREE, and K and M for thousands and millions
 *  4  the item (diamond, thermal:copper_ingot), or ? to pick it by right-clicking with it
 * </pre>
 * Finding the item is left to the caller, so this class needs no game code.
 */
public final class SignText {
    public static final int MAX_QUANTITY = 3456;
    public static final String COMMAND_MARKER = "[Command]";
    public static final String SHOP_HEADER = "[Shop]";
    public static final String PICK_LATER = "?";
    private static final int SIGN_WIDTH = 16;

    private SignText() {}

    public enum Problem { BAD_QUANTITY, BAD_PRICE, NO_ITEM, COMMAND_NOT_ADMIN, COMMAND_PRICE }

    /**
     * A sign that reads as a shop.
     *
     * @param item the typed item, ready for lookup; null for {@code ?} and for command signs
     */
    public record Parsed(boolean admin, int quantity, BigDecimal buy, BigDecimal sell, String item, String commandLabel) {
        public boolean command() { return commandLabel != null; }
    }

    /** Either the parsed sign or why it isn't a shop. */
    public record Result(Parsed parsed, Problem problem) {
        public boolean ok() { return parsed != null; }
    }

    /** Whether line 1 asks for an admin shop. */
    public static boolean wantsAdmin(String[] lines) { return OldShops.isAdminName(strip(lines[0])); }

    /** Whether line 2 asks for a command shop. */
    public static boolean wantsCommand(String[] lines) { return COMMAND_MARKER.equalsIgnoreCase(strip(lines[1])); }

    /** Worth trying to read: the old code waited for a quantity and a B or S before reading a new sign. */
    public static boolean looksFilledIn(String[] lines) {
        String price = strip(lines[2]).toUpperCase(Locale.ROOT);
        return !strip(lines[1]).isEmpty() && (price.contains("B") || price.contains("S"));
    }

    public static Result parse(String[] lines) {
        boolean admin = wantsAdmin(lines);
        if (wantsCommand(lines)) {
            if (!admin) return new Result(null, Problem.COMMAND_NOT_ADMIN);
            BigDecimal[] prices = prices(strip(lines[2]));
            if (prices == null || prices[0] == null || prices[1] != null) return new Result(null, Problem.COMMAND_PRICE);
            String label = strip(lines[3]);
            return new Result(new Parsed(true, 1, prices[0], null, null, label.isEmpty() ? "Command" : label), null);
        }
        int quantity;
        try {
            quantity = Integer.parseInt(strip(lines[1]));
        } catch (NumberFormatException e) {
            return new Result(null, Problem.BAD_QUANTITY);
        }
        if (quantity < 1 || quantity > MAX_QUANTITY) return new Result(null, Problem.BAD_QUANTITY);
        BigDecimal[] prices = prices(strip(lines[2]));
        if (prices == null) return new Result(null, Problem.BAD_PRICE);
        String item = strip(lines[3]);
        if (item.isEmpty()) return new Result(null, Problem.NO_ITEM);
        return new Result(new Parsed(admin, quantity, prices[0], prices[1], item.equals(PICK_LATER) ? null : lookupName(item), null), null);
    }

    /** {@code [buy, sell]}, either may be null but not both; null if the line can't be read. */
    static BigDecimal[] prices(String line) {
        String text = line.toUpperCase(Locale.ROOT).trim();
        BigDecimal[] result = new BigDecimal[2];
        String[] parts = text.split(":", -1);
        if (parts.length > 2) return null;
        for (String part : parts) {
            String p = part.trim();
            int side = p.startsWith("B") ? 0 : p.startsWith("S") ? 1 : -1;
            if (side < 0 || result[side] != null) return null;
            BigDecimal value = amount(p.substring(1).trim());
            if (value == null) return null;
            result[side] = value;
        }
        return result;
    }

    /** {@code 10}, {@code 2.5}, {@code 3K}, {@code 1M}, {@code FREE} or nothing (free). Null if unreadable or below zero. */
    private static BigDecimal amount(String text) {
        if (text.isEmpty() || text.equals("FREE")) return BigDecimal.ZERO;
        BigDecimal factor = BigDecimal.ONE;
        if (text.endsWith("K")) factor = BigDecimal.valueOf(1_000);
        if (text.endsWith("M")) factor = BigDecimal.valueOf(1_000_000);
        if (factor.compareTo(BigDecimal.ONE) != 0) text = text.substring(0, text.length() - 1).trim();
        try {
            BigDecimal value = new BigDecimal(text).multiply(factor);
            if (value.signum() < 0) return null;
            // 10 stays 10 (not 1E+1), and 1.5K becomes 1500 (not 1500.0).
            BigDecimal plain = value.stripTrailingZeros();
            return plain.scale() < 0 ? plain.setScale(0) : plain;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Typed item text as an id to look up: spaces become underscores, lower case. */
    static String lookupName(String typed) {
        return typed.trim().replace(' ', '_').toLowerCase(Locale.ROOT);
    }

    /** The four lines written back to a registered sign, with colours. {@code itemName} is what to show on line 4. */
    public static String[] format(SignShop shop, String itemName) {
        String owner = shop.admin() ? "§2" + SignShop.ADMIN_NAME : "§b" + shop.ownerName();
        if (shop.commandShop()) {
            return new String[] {owner, "§d" + COMMAND_MARKER, "§aB " + plain(shop.buy()), fit(shop.commands().label())};
        }
        StringBuilder prices = new StringBuilder();
        if (shop.buy() != null) prices.append("§aB ").append(plain(shop.buy()));
        if (shop.buy() != null && shop.sell() != null) prices.append("§f:");
        if (shop.sell() != null) prices.append("§6S ").append(plain(shop.sell()));
        return new String[] {owner, String.valueOf(shop.quantity()), prices.toString(), shop.pending() ? "§e§l?" : fit(itemName)};
    }

    /** An item id as short text: {@code minecraft:oak_log} becomes {@code oak log}. */
    public static String idName(String id) {
        if (id == null || id.isBlank()) return "?";
        return (id.startsWith("minecraft:") ? id.substring(10) : id).replace('_', ' ');
    }

    /** Signs show about 16 characters a line. */
    static String fit(String text) {
        return text.length() > SIGN_WIDTH ? text.substring(0, SIGN_WIDTH - 1) + "…" : text;
    }

    private static String plain(BigDecimal amount) { return amount.stripTrailingZeros().toPlainString(); }

    /** Without colour codes and surrounding spaces. */
    public static String strip(String line) {
        return line == null ? "" : line.replaceAll("(?i)§[0-9a-fk-or]", "").trim();
    }
}
