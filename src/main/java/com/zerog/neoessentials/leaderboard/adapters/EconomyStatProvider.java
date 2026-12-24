package com.zerog.neoessentials.leaderboard.adapters;

import com.zerog.neoessentials.leaderboard.StatProvider;
import com.zerog.neoessentials.money.Economy;
import net.minecraft.server.MinecraftServer;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Player balances in the main currency as a leaderboard stat, the same ranking as {@code /baltop}. */
public class EconomyStatProvider implements StatProvider {
    @Override
    public Map<UUID, Number> getAllValues(MinecraftServer server) {
        Map<UUID, Number> out = new LinkedHashMap<>();
        Economy economy = Economy.get();
        if (economy == null) return out;
        economy.playerBalances().forEach((player, units) -> out.put(player, economy.amount(units)));
        return out;
    }

    @Override
    public String formatValue(Number value) {
        return Economy.symbol() + String.format("%.2f", value.doubleValue());
    }
}
