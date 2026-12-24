package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.shop.OwnerMenuRules.Action;
import com.zerog.neoessentials.shop.OwnerMenuRules.Who;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/** Who may open a shop's owner window and use its buttons, and how typed prices and quantities are read. */
class OwnerMenuRulesTest {
    //                                        owner  admShop cmd    op     crAdm  admRem admSet setPr
    static final Who OWNER = new Who(true, false, false, false, false, false, false, true);
    static final Who OWNER_NO_SETPRICE = new Who(true, false, false, false, false, false, false, false);
    static final Who STRANGER = new Who(false, false, false, false, false, false, false, true);
    static final Who SHOP_ADMIN = new Who(false, false, false, false, false, true, false, true);
    static final Who PRICE_ADMIN = new Who(false, false, false, false, false, false, true, true);
    static final Who OP = new Who(false, false, false, true, false, false, false, false);
    static final Who ADMIN_SHOP_MANAGER = new Who(false, true, false, false, true, false, false, true);
    static final Who ADMIN_SHOP_STRANGER = new Who(false, true, false, false, false, false, false, true);

    @Test void theOwnerAndShopAdminsOpenTheWindowStrangersDoNot() {
        assertTrue(OwnerMenuRules.mayOpen(OWNER));
        assertTrue(OwnerMenuRules.mayOpen(SHOP_ADMIN), "neoessentials.shop.admin.remove already opens any shop's storage");
        assertTrue(OwnerMenuRules.mayOpen(OP));
        assertFalse(OwnerMenuRules.mayOpen(STRANGER));
        assertFalse(OwnerMenuRules.mayOpen(PRICE_ADMIN), "changing prices alone is not managing someone's shop");
        assertTrue(OwnerMenuRules.mayOpen(ADMIN_SHOP_MANAGER));
        assertFalse(OwnerMenuRules.mayOpen(ADMIN_SHOP_STRANGER));
    }

    @Test void onlyTheOwnersPlainRightClickOpensIt() {
        assertTrue(OwnerMenuRules.rightClickOpens(true, false, false, false));
        assertFalse(OwnerMenuRules.rightClickOpens(true, false, true, false), "sneak-right-click keeps setting the item");
        assertFalse(OwnerMenuRules.rightClickOpens(true, false, false, true), "a ? sign still takes its item from the hand");
        assertFalse(OwnerMenuRules.rightClickOpens(false, false, false, false), "everyone else buys");
        assertFalse(OwnerMenuRules.rightClickOpens(false, true, false, false), "admin shops trade on right-click; managers use /chestshop menu");
    }

    @Test void theOwnerMayDoEverything() {
        for (Action a : Action.values()) assertTrue(OwnerMenuRules.allowed(a, OWNER), a.name());
    }

    @Test void buttonsFollowTheCommandsPermissions() {
        assertFalse(OwnerMenuRules.allowed(Action.PRICES, OWNER_NO_SETPRICE), "/chestshop setprice needs neoessentials.shop.setprice");
        assertFalse(OwnerMenuRules.allowed(Action.QUANTITY, OWNER_NO_SETPRICE));
        assertTrue(OwnerMenuRules.allowed(Action.ITEM, OWNER_NO_SETPRICE), "the item is the owner's, as with sneak-right-click");

        assertTrue(OwnerMenuRules.allowed(Action.OPEN_STORAGE, SHOP_ADMIN));
        assertTrue(OwnerMenuRules.allowed(Action.REMOVE, SHOP_ADMIN));
        assertTrue(OwnerMenuRules.allowed(Action.UNLINK, SHOP_ADMIN));
        assertFalse(OwnerMenuRules.allowed(Action.PRICES, SHOP_ADMIN), "needs neoessentials.shop.admin.setprice");
        assertFalse(OwnerMenuRules.allowed(Action.HOLOGRAM, SHOP_ADMIN), "staff do not manage players' holograms, as in /chestshop hologram");
        assertFalse(OwnerMenuRules.allowed(Action.ITEM, SHOP_ADMIN));
        assertFalse(OwnerMenuRules.allowed(Action.LINK, SHOP_ADMIN), "only the owner links blocks");

        assertTrue(OwnerMenuRules.allowed(Action.PRICES, OP));
        assertTrue(OwnerMenuRules.allowed(Action.REMOVE, OP));
        assertFalse(OwnerMenuRules.allowed(Action.LINK, OP));

        for (Action a : Action.values()) assertFalse(OwnerMenuRules.allowed(a, STRANGER), "a stranger gets nothing: " + a);
    }

    @Test void adminShopsHaveNoStorageOrLinks() {
        assertFalse(OwnerMenuRules.allowed(Action.OPEN_STORAGE, ADMIN_SHOP_MANAGER));
        assertFalse(OwnerMenuRules.allowed(Action.LINK, ADMIN_SHOP_MANAGER));
        assertTrue(OwnerMenuRules.allowed(Action.ITEM, ADMIN_SHOP_MANAGER));
        assertTrue(OwnerMenuRules.allowed(Action.HOLOGRAM, ADMIN_SHOP_MANAGER));
        assertFalse(OwnerMenuRules.allowed(Action.REMOVE, ADMIN_SHOP_MANAGER), "as /chestshop remove: admins only");
    }

    @Test void commandShopsKeepOneAtATimeAndHaveNoItem() {
        Who commandOwner = new Who(false, true, true, false, true, false, true, true);
        assertFalse(OwnerMenuRules.allowed(Action.QUANTITY, commandOwner));
        assertFalse(OwnerMenuRules.allowed(Action.ITEM, commandOwner));
        assertTrue(OwnerMenuRules.allowed(Action.PRICES, commandOwner));
    }

    @Test void pricesReadLikeASign() {
        BigDecimal ten = new BigDecimal("10"), five = new BigDecimal("5");
        assertEquals(new BigDecimal("12.5"), OwnerMenuRules.price(true, "12.5", ten, five, false).buy());
        assertEquals(new BigDecimal("3000"), OwnerMenuRules.price(true, "3k", ten, five, false).buy());
        assertEquals(BigDecimal.ZERO, OwnerMenuRules.price(false, "free", ten, five, false).sell());
        assertEquals(new BigDecimal("7"), OwnerMenuRules.price(false, "S 7", ten, five, false).sell(), "the sign's own S prefix is fine");
        assertEquals(new BigDecimal("8"), OwnerMenuRules.price(true, "b8", ten, five, false).buy());
        OwnerMenuRules.Prices sellOnly = OwnerMenuRules.price(false, "4", ten, five, false);
        assertEquals(ten, sellOnly.buy(), "the other side stays");
    }

    @Test void badPricesAreRefusedWithTheirReason() {
        BigDecimal ten = new BigDecimal("10"), five = new BigDecimal("5");
        assertEquals("bad_price", OwnerMenuRules.price(true, "-3", ten, five, false).problem());
        assertEquals("bad_price", OwnerMenuRules.price(true, "lots", ten, five, false).problem());
        assertEquals("bad_price", OwnerMenuRules.price(true, "", ten, five, false).problem());
        assertEquals("bad_price", OwnerMenuRules.price(true, null, ten, five, false).problem());
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> {
            assertEquals("bad_price", OwnerMenuRules.price(true, "1E999999999", ten, five, false).problem(), "typed in chat by a normal client");
            assertEquals("bad_price", OwnerMenuRules.price(false, "1e-9999", ten, five, false).problem());
            assertEquals("bad_price", OwnerMenuRules.price(true, "1".repeat(200), ten, five, false).problem());
        });
        assertEquals("need_a_price", OwnerMenuRules.price(true, "none", ten, null, false).problem(), "a shop keeps at least one price");
        assertEquals("command_buy_only", OwnerMenuRules.price(false, "5", ten, null, true).problem());
        OwnerMenuRules.Prices stop = OwnerMenuRules.price(false, "off", ten, five, false);
        assertTrue(stop.ok());
        assertNull(stop.sell(), "none, off or - stops that side");
        assertEquals(ten, stop.buy());
    }

    @Test void quantitiesAreWholeNumbersInTheSignsRange() {
        assertEquals(64, OwnerMenuRules.quantity(" 64 ", 1, false).quantity());
        assertEquals("bad_quantity", OwnerMenuRules.quantity("0", 1, false).problem());
        assertEquals("bad_quantity", OwnerMenuRules.quantity(String.valueOf(SignText.MAX_QUANTITY + 1), 1, false).problem());
        assertEquals("bad_quantity", OwnerMenuRules.quantity("2.5", 1, false).problem());
        assertEquals("command_quantity", OwnerMenuRules.quantity("5", 1, true).problem());
        assertTrue(OwnerMenuRules.quantity(String.valueOf(SignText.MAX_QUANTITY), 1, false).ok());
    }

    @Test void cancelWordsGiveThePromptUp() {
        assertTrue(OwnerMenuRules.cancels(" Cancel "));
        assertTrue(OwnerMenuRules.cancels("stop"));
        assertFalse(OwnerMenuRules.cancels("10"));
    }
}
