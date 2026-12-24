package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.util.ChatComponentUtil;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The window of an NPC shop: a vanilla 6-row chest, so clients need nothing extra. Right-click
 * a listing to buy, left-click to sell, shift-click for a stack. The shop is looked up again on
 * every click, so a change made while the window is open is shown and nothing stale is traded.
 */
final class NpcMenu extends AbstractContainerMenu {
    private static final int SLOTS = 54;
    private static final int BALANCE_SLOT = SLOTS - 1;
    /** How far the player may walk from the NPC before the window closes. */
    private static final double REACH = 12;

    private final UUID shopId;
    private final Entity npc;
    private final SimpleContainer display = new SimpleContainer(SLOTS);
    private List<NpcShop.Listing> shown = List.of();

    static void open(ServerPlayer player, UUID shopId, Entity npc) {
        Optional<NpcShop> shop = Shops.get() == null ? Optional.empty() : Shops.get().npc(shopId);
        if (shop.isEmpty()) return;
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new NpcMenu(id, inventory, shopId, npc),
            Component.literal("§6" + shop.get().name())), buf -> buf.writeUtf(shopId.toString()));
    }

    private NpcMenu(int id, Inventory inventory, UUID shopId, Entity npc) {
        super(MenuType.GENERIC_9x6, id);
        this.shopId = shopId;
        this.npc = npc;
        for (int row = 0; row < 6; row++) {
            for (int col = 0; col < 9; col++) addSlot(new Shown(display, col + row * 9, 8 + col * 18, 18 + row * 18));
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, 140 + row * 18));
        }
        for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col, 8 + col * 18, 198));
        fill(inventory.player);
    }

    @Override
    public void clicked(int slot, int button, ContainerInput type, Player player) {
        if (slot < 0 || slot >= SLOTS) {
            super.clicked(slot, button, type, player);
            return;
        }
        if (!(player instanceof ServerPlayer sp) || (type != ContainerInput.PICKUP && type != ContainerInput.QUICK_MOVE)) return;
        if (slot < shown.size() && (button == 0 || button == 1)) {
            // A stale window (the shop changed) trades nothing; the refill below shows the new state.
            Trades.npc(sp, shopId, slot, shown.get(slot), button == 1, type == ContainerInput.QUICK_MOVE);
        }
        fill(sp);
        // The client guessed the click moved an item; send the real state, cursor included.
        sendAllDataToRemote();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        Shops shops = Shops.get();
        return shops != null && shops.npc(shopId).isPresent() && npc.isAlive() && npc.level() == player.level()
            && player.distanceToSqr(npc) <= REACH * REACH;
    }

    /** Shows the shop's listings as they are now, and the player's balance. */
    private void fill(Player player) {
        Optional<NpcShop> shop = Shops.get() == null ? Optional.empty() : Shops.get().npc(shopId);
        shown = shop.map(NpcShop::listings).orElse(List.of());
        display.clearContent();
        for (int i = 0; i < shown.size() && i < SLOTS; i++) display.setItem(i, icon(shown.get(i)));
        if (shown.size() <= BALANCE_SLOT) {
            ItemStack balance = new ItemStack(net.minecraft.world.item.Items.GOLD_INGOT);
            balance.set(DataComponents.CUSTOM_NAME, MessageUtil.component("commands.neoessentials.shop.npc_balance_item",
                ShopMoney.format(ShopMoney.balance(player.getUUID()))));
            display.setItem(BALANCE_SLOT, balance);
        }
        broadcastChanges();
    }

    private static ItemStack icon(NpcShop.Listing listing) {
        ItemStack stack = Items.stack(listing);
        if (stack.isEmpty()) return ItemStack.EMPTY;
        stack.setCount(Math.max(1, Math.min(listing.quantity(), stack.getMaxStackSize())));
        if (listing.displayName() != null && !listing.displayName().isBlank()) {
            stack.set(DataComponents.CUSTOM_NAME, ChatComponentUtil.parseColorCodes(listing.displayName()));
        }
        List<Component> lore = new ArrayList<>();
        String key = "commands.neoessentials.shop.";
        if (listing.commandListing()) lore.add(MessageUtil.component(key + "npc_lore_command"));
        boolean buy = listing.forSale(), sell = listing.bought();
        if (buy) lore.add(MessageUtil.component(key + "npc_lore_buy", listing.buy().toPlainString()));
        if (sell) lore.add(MessageUtil.component(key + "npc_lore_sell", listing.sell().toPlainString()));
        if (buy && sell) lore.add(MessageUtil.component(key + "npc_lore_click_both"));
        else if (buy) lore.add(MessageUtil.component(key + "npc_lore_click"));
        else if (sell) lore.add(MessageUtil.component(key + "npc_lore_click_sell"));
        if (!listing.commandListing() && (buy || sell)) lore.add(MessageUtil.component(key + "npc_lore_shift"));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        return stack;
    }

    /** What a listing is called in messages: its own name, else the item's. */
    static String label(NpcShop.Listing listing) {
        if (listing.displayName() != null && !listing.displayName().isBlank()) {
            return ChatComponentUtil.parseColorCodes(listing.displayName()).getString();
        }
        return Items.name(listing.itemId(), listing.components());
    }

    /** A display slot: nothing can be taken out or put in. */
    private static final class Shown extends Slot {
        Shown(SimpleContainer container, int index, int x, int y) {
            super(container, index, x, y);
        }

        @Override public boolean mayPickup(Player player) { return false; }
        @Override public boolean mayPlace(ItemStack stack) { return false; }
    }
}
