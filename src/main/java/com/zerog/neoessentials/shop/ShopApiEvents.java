package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.api.economy.shop.ShopTradeEvent;
import com.zerog.neoessentials.api.economy.shop.ShopTradeEvent.Kind;
import com.zerog.neoessentials.api.economy.shop.ShopTradeEvent.Side;
import com.zerog.neoessentials.money.api.ApiEvents;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;

import java.math.BigDecimal;
import java.util.UUID;

/** {@link ShopTradeEvent} for {@link Trades}: what one trade is, asked before and told after. */
final class ShopApiEvents {
    private ShopApiEvents() {}

    /** One trade, as the events describe it. */
    record Trade(ServerPlayer player, Kind kind, Side side, String shopId, UUID owner, GlobalPos location,
                 ItemStack item, int quantity, BigDecimal price) {

        static Trade sign(ServerPlayer player, SignShop shop, boolean customerBuys, ItemStack item, int quantity, BigDecimal price) {
            return new Trade(player, shop.admin() ? Kind.ADMIN_SIGN : Kind.PLAYER_SIGN, customerBuys ? Side.BUY : Side.SELL,
                shop.key(), shop.owner(), at(shop.sign().dimension(), shop.sign().x(), shop.sign().y(), shop.sign().z()),
                item, quantity, price);
        }

        static Trade npc(ServerPlayer player, NpcShop shop, int slot, boolean customerBuys, ItemStack item, int quantity, BigDecimal price) {
            NpcShop.Spot spot = shop.spawn();
            GlobalPos where = spot == null ? null : at(spot.dimension(), (int) Math.floor(spot.x()), (int) Math.floor(spot.y()), (int) Math.floor(spot.z()));
            return new Trade(player, Kind.NPC, customerBuys ? Side.BUY : Side.SELL, shop.id() + ":" + slot, null, where,
                item, quantity, price);
        }
    }

    /**
     * Asks other mods. If one cancels, tells the player its message (or the general one).
     *
     * @return true if the trade may go on
     */
    static boolean allowed(Trade t) {
        ShopTradeEvent.Pre event = new ShopTradeEvent.Pre(t.player(), t.kind(), t.side(), t.shopId(), t.owner(), t.location(),
            t.item(), t.quantity(), t.price());
        if (!ApiEvents.cancelled(NeoForge.EVENT_BUS, event)) return true;
        t.player().sendSystemMessage(event.cancelMessage().isEmpty()
            ? MessageUtil.component("commands.neoessentials.shop.trade_cancelled")
            : Component.literal(event.cancelMessage()));
        return false;
    }

    /** @param transaction the bank transaction, 0 for a free trade or another mod's economy */
    static void done(Trade t, long transaction) {
        ApiEvents.after(NeoForge.EVENT_BUS, new ShopTradeEvent.Post(t.player(), t.kind(), t.side(), t.shopId(), t.owner(),
            t.location(), t.item(), t.quantity(), t.price(), transaction));
    }

    private static GlobalPos at(String dimension, int x, int y, int z) {
        ResourceLocation id = ResourceLocation.tryParse(dimension);
        return id == null ? null : GlobalPos.of(ResourceKey.create(Registries.DIMENSION, id), new BlockPos(x, y, z));
    }
}
