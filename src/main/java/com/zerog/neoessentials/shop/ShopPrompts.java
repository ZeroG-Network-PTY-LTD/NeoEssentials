package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ServerChatEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Asks the owner, from the owner window, for a new price or quantity in chat. The next chat line
 * of that player is the answer: it is not shown to anyone, and goes to {@link ShopEdits}. The
 * question lapses after a minute or on {@code cancel}. Afterwards the owner window opens again.
 */
@EventBusSubscriber(modid = "neoessentials")
public final class ShopPrompts {
    private static final String SHOP = "commands.neoessentials.shop.";
    static final long WAIT_MS = 60_000;

    enum Kind { BUY, SELL, QUANTITY }

    private record Asked(String shopKey, Kind kind, long until) {}

    private static final Map<UUID, Asked> asked = new ConcurrentHashMap<>();

    private ShopPrompts() {}

    /** Closes the window and asks. */
    static void ask(ServerPlayer player, SignShop shop, Kind kind) {
        player.closeContainer();
        asked.put(player.getUUID(), new Asked(shop.key(), kind, System.currentTimeMillis() + WAIT_MS));
        switch (kind) {
            case BUY -> tell(player, SHOP + "menu_ask_buy", Economy.symbol(), ShopEdits.text(shop.buy()));
            case SELL -> tell(player, SHOP + "menu_ask_sell", Economy.symbol(), ShopEdits.text(shop.sell()));
            case QUANTITY -> tell(player, SHOP + "menu_ask_quantity", shop.quantity(), SignText.MAX_QUANTITY);
        }
        tell(player, SHOP + "menu_ask_cancel");
    }

    static void forget(UUID player) { asked.remove(player); }

    /** First, so the answer never reaches chat channels, Discord relays or other players. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onChat(ServerChatEvent event) {
        ServerPlayer player = event.getPlayer();
        Asked q = asked.remove(player.getUUID());
        if (q == null) return;
        if (System.currentTimeMillis() > q.until()) return;
        event.setCanceled(true);
        String typed = event.getRawText();
        MinecraftServer server = player.level().getServer();
        if (server == null) return;
        server.schedule(new TickTask(server.getTickCount(), () -> answer(player, q, typed)));
    }

    private static void answer(ServerPlayer player, Asked q, String typed) {
        if (player.hasDisconnected()) return;
        if (OwnerMenuRules.cancels(typed)) {
            tell(player, SHOP + "menu_ask_cancelled");
        } else {
            switch (q.kind()) {
                case BUY -> ShopEdits.prices(player, q.shopKey(), true, typed);
                case SELL -> ShopEdits.prices(player, q.shopKey(), false, typed);
                case QUANTITY -> ShopEdits.quantity(player, q.shopKey(), typed);
            }
        }
        Shops shops = Shops.get();
        if (shops != null) shops.sign(q.shopKey()).ifPresent(shop -> OwnerMenu.open(player, shop));
    }

    private static void tell(ServerPlayer player, String key, Object... args) {
        player.sendSystemMessage(MessageUtil.component(key, args));
    }
}
