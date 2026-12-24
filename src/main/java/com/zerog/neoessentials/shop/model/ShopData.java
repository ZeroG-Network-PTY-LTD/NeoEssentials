package com.zerog.neoessentials.shop.model;

import net.minecraft.core.BlockPos;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * A sign shop as other mods see it in {@link com.zerog.neoessentials.shop.events.ShopTransactionEvent}.
 * It is a copy made for the event: changing it changes nothing. The shops themselves are
 * {@link com.zerog.neoessentials.shop.SignShop}. Fields and methods are kept as they were for
 * mods that read them.
 */
public class ShopData {
    public static final int NAME_LINE = 0;
    public static final int QUANTITY_LINE = 1;
    public static final int PRICE_LINE = 2;
    public static final int ITEM_LINE = 3;
    public static final String ADMIN_SHOP_NAME = "Admin Shop";
    public static final String COMMAND_MARKER = "[Command]";

    public UUID ownerUUID;
    public String ownerName;
    public int quantity;
    public BigDecimal buyPrice;
    public BigDecimal sellPrice;
    public String itemId;
    /** The item's data components as JSON, or null for a plain item. */
    public String itemNbt;
    public String signDimension;
    public int signX, signY, signZ;
    public String chestDimension;
    public int chestX, chestY, chestZ;
    public boolean hasChest;
    public boolean itemPending;
    public ShopType shopType;
    /** Not used by sign shops; always null. */
    public UUID shopId;
    public long totalSalesCount;
    /** Money moved through the shop in hundredths of the currency. */
    public long totalRevenueCents;
    public long lastSaleTimestamp;
    public int stockLowThreshold;
    public List<String> commands;
    public boolean runAsPlayer;
    public String requiredPermission;
    public String commandLabel;
    public boolean hologramEnabled;
    public double hologramOffsetX = 0.5;
    public double hologramOffsetY = 1.8;
    public double hologramOffsetZ = 0.5;

    public static boolean isAdminShopHeader(String line) {
        if (line == null) return false;
        String s = line.trim();
        if (s.length() >= 2 && s.startsWith("[") && s.endsWith("]")) s = s.substring(1, s.length() - 1).trim();
        return ADMIN_SHOP_NAME.equalsIgnoreCase(s);
    }

    public boolean isCommandShop() { return commands != null; }
    public BlockPos getSignPos() { return new BlockPos(signX, signY, signZ); }
    public BlockPos getChestPos() { return hasChest ? new BlockPos(chestX, chestY, chestZ) : null; }
    public boolean isAdminShop() {
        if (shopType == ShopType.SIGN_ADMIN) return true;
        if (shopType == ShopType.SIGN_PLAYER || shopType == ShopType.NPC) return false;
        return ownerUUID == null || isAdminShopHeader(ownerName);
    }

    public ShopType resolvedShopType() {
        if (shopType != null) return shopType;
        return isAdminShop() ? ShopType.SIGN_ADMIN : ShopType.SIGN_PLAYER;
    }
    public boolean canBuy() { return buyPrice != null; }
    public boolean canSell() { return sellPrice != null; }
    public String toKey() { return signDimension + "@" + signX + "," + signY + "," + signZ; }

    @Override public String toString() {
        return "ShopData{owner=" + ownerName + ", qty=" + quantity + ", buy=" + buyPrice + ", sell=" + sellPrice
            + ", item=" + itemId + ", pos=" + toKey() + ", sales=" + totalSalesCount + "}";
    }
}
