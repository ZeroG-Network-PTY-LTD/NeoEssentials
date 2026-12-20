package com.zerog.neoessentials.auctionhouse;

import com.zerog.neoessentials.api.economy.auction.AuctionEvent;
import com.zerog.neoessentials.api.economy.auction.AuctionLotView;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.money.api.ApiEvents;
import com.zerog.neoessentials.money.api.Convert;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** The API's {@link AuctionEvent}s for {@link AuctionHouse}. All on the server thread. */
final class AuctionApiEvents {
    private AuctionApiEvents() {}

    static AuctionLotView view(Lot lot, ItemStack item) {
        return new AuctionLotView(lot.id(), lot.seller(), lot.sellerName(), item, lot.itemId(), lot.count(),
            amount(lot.price(), lot.currency()), lot.currency(), lot.listed(), lot.ends());
    }

    /** Units of a lot's currency as an amount; bare units if the economy is off or the currency gone. */
    static BigDecimal amount(long units, String currency) {
        Economy economy = Economy.get();
        Map<String, Currency> currencies = economy == null ? Map.of() : economy.currencies();
        return Convert.amount(units, currency, currencies);
    }

    /**
     * Posts a cancellable event; if it was cancelled, tells the player.
     *
     * @return true if it may go on
     */
    static boolean allowed(ServerPlayer player, AuctionEvent.Listing event) {
        return allowed(player, ApiEvents.cancelled(NeoForge.EVENT_BUS, event), event.cancelMessage());
    }

    static boolean allowed(ServerPlayer player, AuctionEvent.Buying event) {
        return allowed(player, ApiEvents.cancelled(NeoForge.EVENT_BUS, event), event.cancelMessage());
    }

    static boolean allowed(ServerPlayer player, AuctionEvent.Cancelling event) {
        return allowed(player, ApiEvents.cancelled(NeoForge.EVENT_BUS, event), event.cancelMessage());
    }

    private static boolean allowed(ServerPlayer player, boolean cancelled, String message) {
        if (!cancelled) return true;
        player.sendSystemMessage(message.isEmpty() ? MessageUtil.error("commands.neoessentials.ah.cancelled_by_mod") : Component.literal(message));
        return false;
    }

    static void sold(Lot lot, ItemStack item, UUID buyer, String buyerName, long taxUnits, long transaction, AuctionEvent.Sold.ItemState state) {
        ApiEvents.after(NeoForge.EVENT_BUS, new AuctionEvent.Sold(view(lot, item), buyer, buyerName,
            amount(taxUnits, lot.currency()), transaction, state));
    }

    static void after(AuctionEvent event) {
        ApiEvents.after(NeoForge.EVENT_BUS, event);
    }
}
