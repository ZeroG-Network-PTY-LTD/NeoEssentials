package com.zerog.neoessentials.leaderboard.adapters;

import com.zerog.neoessentials.leaderboard.NamedStatProvider;
import com.zerog.neoessentials.shop.NpcShop;
import com.zerog.neoessentials.shop.Shops;
import com.zerog.neoessentials.shop.SignShop;
import net.minecraft.server.MinecraftServer;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Ranks shops, sign and NPC together, by the money that went through them: the {@code shop_sales}
 * board. Sign shops are keyed by their sign key, NPC shops by their shop id, as before.
 */
public class ShopSalesStatProvider implements NamedStatProvider {
    @Override
    public Map<String, NamedEntry> getAllNamedValues(MinecraftServer server) {
        Map<String, NamedEntry> out = new LinkedHashMap<>();
        Shops shops = Shops.get();
        if (shops == null) return out;
        for (SignShop shop : shops.signs()) {
            if (shop.sales().revenue().signum() <= 0) continue;
            String name = shop.ownerName() != null && !shop.ownerName().isBlank() ? shop.ownerName() : "Shop @ " + shop.key();
            out.put(shop.key(), new NamedEntry(name, shop.sales().revenue().doubleValue()));
        }
        for (NpcShop npc : shops.npcs()) {
            if (npc.sales().revenue().signum() <= 0) continue;
            out.put(npc.id().toString(), new NamedEntry(npc.name(), npc.sales().revenue().doubleValue()));
        }
        return out;
    }

    @Override
    public String formatValue(Number value) {
        return com.zerog.neoessentials.money.Economy.symbol() + String.format("%.2f", value.doubleValue());
    }
}
