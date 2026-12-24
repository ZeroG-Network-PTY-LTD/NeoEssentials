package com.zerog.neoessentials.shop;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Who may open a sign shop's management window and use each of its buttons, and how the new
 * prices and quantity typed into chat are read. No game code, so it can be tested on its own;
 * {@link OwnerMenu} and {@link ShopEdits} ask this class.
 *
 * <p>The checks are the same as the commands that do the same thing: {@code /chestshop setprice}
 * for prices, {@code /chestshop remove} for removing, the shift-right-click with an item for the
 * item, {@code /chestshop hologram} for the hologram, and the storage block's own click rule.
 */
final class OwnerMenuRules {
    private OwnerMenuRules() {}

    /** The buttons of the window. */
    enum Action { INFO, OPEN_STORAGE, PRICES, QUANTITY, ITEM, HOLOGRAM, REMOVE, LINK, UNLINK }

    /**
     * What is known about the player and the shop.
     *
     * @param owner         the player owns the shop
     * @param adminShop     the shop is an admin shop (no owner, no storage)
     * @param commandShop   the shop runs commands instead of handing over an item
     * @param op            the player is an operator (level 3), as the commands accept
     * @param createAdmin   {@code neoessentials.shop.create.admin}: manages admin shops
     * @param adminRemove   {@code neoessentials.shop.admin.remove}: removes any shop and opens any shop's storage
     * @param adminSetPrice {@code neoessentials.shop.admin.setprice}: changes prices on any shop
     * @param setPrice      {@code neoessentials.shop.setprice}: changes prices on their own shops
     */
    record Who(boolean owner, boolean adminShop, boolean commandShop, boolean op, boolean createAdmin,
               boolean adminRemove, boolean adminSetPrice, boolean setPrice) {
        /** Manages the shop as its owner would: the owner, or for an admin shop anyone who may make them. */
        boolean manages() { return adminShop ? createAdmin : owner; }
    }

    /**
     * Whether the window opens at all. The owner always; for someone else's player shop, the
     * shop admins who may already open its storage and remove it; for an admin shop, those who
     * manage admin shops. Only the owner gets it by right-clicking the sign: everyone else who
     * right-clicks trades, and admins use {@code /chestshop menu}.
     */
    static boolean mayOpen(Who who) {
        if (who.adminShop()) return who.createAdmin() || who.op();
        return who.owner() || who.adminRemove() || who.op();
    }

    /** Whether a right-click on the sign opens the window instead of trading: the owner of a player shop, not sneaking. */
    static boolean rightClickOpens(boolean owner, boolean adminShop, boolean sneaking, boolean pending) {
        return owner && !adminShop && !sneaking && !pending;
    }

    static boolean allowed(Action action, Who who) {
        if (!mayOpen(who)) return false;
        return switch (action) {
            case INFO -> true;
            case OPEN_STORAGE, UNLINK -> !who.adminShop() && (who.owner() || who.adminRemove());
            case PRICES -> who.op() || who.adminSetPrice() || (who.setPrice() && who.owner());
            case QUANTITY -> !who.commandShop() && (who.op() || who.adminSetPrice() || (who.setPrice() && who.owner()));
            case ITEM -> !who.commandShop() && who.manages();
            case HOLOGRAM -> who.manages();
            case REMOVE -> who.op() || who.adminRemove() || who.owner();
            case LINK -> !who.adminShop() && who.owner();
        };
    }

    /**
     * New prices, or why the typed text can't be used.
     *
     * @param problem a message key under {@code commands.neoessentials.shop.menu_}, or null when the prices are fine
     */
    record Prices(BigDecimal buy, BigDecimal sell, String problem) {
        boolean ok() { return problem == null; }
    }

    /**
     * Reads a price typed into chat for one side of the shop. The same amounts as on a sign:
     * {@code 10}, {@code 2.5}, {@code 3K}, {@code 1M}, {@code FREE}. {@code none}, {@code off} or
     * {@code -} stops that side (the shop no longer sells, or no longer buys). A shop must keep at
     * least one price, as a sign must have one, and a command shop only sells.
     *
     * @param buySide true for the price customers pay (B on the sign), false for what they get (S)
     */
    static Prices price(boolean buySide, String typed, BigDecimal buy, BigDecimal sell, boolean commandShop) {
        String text = typed == null ? "" : typed.trim().toUpperCase(Locale.ROOT);
        if (text.startsWith(buySide ? "B" : "S") && text.length() > 1) text = text.substring(1).trim();
        BigDecimal value;
        if (text.equals("NONE") || text.equals("OFF") || text.equals("-")) {
            value = null;
        } else {
            if (text.isEmpty()) return new Prices(buy, sell, "bad_price");
            value = SignText.amount(text);
            if (value == null) return new Prices(buy, sell, "bad_price");
        }
        if (!buySide && commandShop && value != null) return new Prices(buy, sell, "command_buy_only");
        BigDecimal newBuy = buySide ? value : buy;
        BigDecimal newSell = buySide ? sell : value;
        if (newBuy == null && newSell == null) return new Prices(buy, sell, "need_a_price");
        return new Prices(newBuy, newSell, null);
    }

    /** A new quantity, or why the typed text can't be used ({@code problem} as in {@link Prices}). */
    record Quantity(int quantity, String problem) {
        boolean ok() { return problem == null; }
    }

    /** Items per trade typed into chat: a whole number from 1 to {@link SignText#MAX_QUANTITY}, as on a sign. */
    static Quantity quantity(String typed, int current, boolean commandShop) {
        if (commandShop) return new Quantity(current, "command_quantity");
        try {
            int q = Integer.parseInt(typed == null ? "" : typed.trim());
            if (q < 1 || q > SignText.MAX_QUANTITY) return new Quantity(current, "bad_quantity");
            return new Quantity(q, null);
        } catch (NumberFormatException e) {
            return new Quantity(current, "bad_quantity");
        }
    }

    /** Whether text typed while a prompt is open gives the prompt up. */
    static boolean cancels(String typed) {
        String t = typed == null ? "" : typed.trim().toLowerCase(Locale.ROOT);
        return t.equals("cancel") || t.equals("stop") || t.equals("exit");
    }
}
