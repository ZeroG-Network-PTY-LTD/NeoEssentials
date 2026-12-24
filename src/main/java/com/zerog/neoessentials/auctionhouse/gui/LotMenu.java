package com.zerog.neoessentials.auctionhouse.gui;

import com.zerog.neoessentials.auctionhouse.AuctionHouse;
import com.zerog.neoessentials.auctionhouse.Lot;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * One listing: the item, and a button to buy it, or for the seller to cancel it. One row, as before.
 * The button acts on the lot's id; the auction house checks it is still for sale at that moment.
 */
public final class LotMenu extends AbstractContainerMenu {
    private static final int DISPLAY_SLOTS = 9;
    private final SimpleContainer display = new SimpleContainer(DISPLAY_SLOTS);
    private final ServerPlayer viewer;
    private final long lotId;
    private final AuctionMenu.View back;

    private LotMenu(int containerId, Inventory playerInv, long lotId, AuctionMenu.View back) {
        super(MenuType.GENERIC_9x1, containerId);
        this.viewer = (ServerPlayer) playerInv.player;
        this.lotId = lotId;
        this.back = back;
        for (int i = 0; i < DISPLAY_SLOTS; i++) {
            addSlot(new Slot(display, i, 0, 0) {
                @Override public boolean mayPickup(Player p) { return false; }
                @Override public boolean mayPlace(ItemStack s) { return false; }
            });
        }
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                addSlot(new Slot(playerInv, col + row * 9 + 9, 8 + col * 18, 84 + row * 18));
        for (int col = 0; col < 9; col++)
            addSlot(new Slot(playerInv, col, 8 + col * 18, 142));
        render();
    }

    public static void open(ServerPlayer player, long lotId, AuctionMenu.View back) {
        String title = back == AuctionMenu.View.MINE ? "commands.neoessentials.ah.gui.title_my_listing" : "commands.neoessentials.ah.gui.title_buy_item";
        player.openMenu(new MenuProvider() {
            @Override public Component getDisplayName() { return Component.literal(MessageUtil.localize(title)); }
            @Override public AbstractContainerMenu createMenu(int id, Inventory inv, Player p) { return new LotMenu(id, inv, lotId, back); }
        });
    }

    private void render() {
        display.clearContent();
        AuctionHouse house = AuctionHouse.get();
        Lot lot = house == null ? null : house.market().lot(lotId).orElse(null);
        if (lot != null) {
            display.setItem(0, AuctionMenu.withLore(house.icon(lot), List.of(
                AuctionMenu.line("commands.neoessentials.ah.gui.seller", ChatFormatting.GRAY, lot.sellerName()),
                AuctionMenu.line("commands.neoessentials.ah.gui.price", ChatFormatting.GOLD, AuctionHouse.price(lot)),
                AuctionMenu.line("commands.neoessentials.ah.gui.time", ChatFormatting.DARK_PURPLE, house.timeLeft(lot)))));
            display.setItem(4, button(lot));
        }
        display.setItem(8, AuctionGuiHelper.backItem(MessageUtil.localize("commands.neoessentials.ah.gui.back")));
        for (int i : new int[]{1, 2, 3, 5, 6, 7}) display.setItem(i, AuctionGuiHelper.fillerItem());
        broadcastChanges();
    }

    private ItemStack button(Lot lot) {
        if (lot.seller().equals(viewer.getUUID())) {
            return AuctionGuiHelper.named(new ItemStack(Items.CONCRETE.pick(net.minecraft.world.item.DyeColor.RED)),
                Component.literal(MessageUtil.localize("commands.neoessentials.ah.gui.cancel_listing")).withStyle(ChatFormatting.RED));
        }
        Economy economy = Economy.get();
        long balance = economy == null ? 0 : economy.balance(viewer.getUUID()).orElse(0);
        boolean canAfford = economy != null && balance >= lot.price();
        ItemStack button = AuctionMenu.withLore(new ItemStack(canAfford ? Items.EMERALD : Items.BARRIER), List.of(
            AuctionMenu.line("commands.neoessentials.ah.gui.your_balance", ChatFormatting.GRAY, economy == null ? "-" : economy.format(balance))));
        return AuctionGuiHelper.named(button, Component.literal(MessageUtil.localize(canAfford
            ? "commands.neoessentials.ah.gui.buy" : "commands.neoessentials.ah.gui.not_enough_money"))
            .withStyle(canAfford ? ChatFormatting.GREEN : ChatFormatting.RED));
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput clickType, Player player) {
        if (slotId < 0 || slotId >= DISPLAY_SLOTS) {
            super.clicked(slotId, button, clickType, player);
            return;
        }
        if (clickType != ContainerInput.PICKUP && clickType != ContainerInput.QUICK_MOVE) return;
        ServerPlayer sp = (ServerPlayer) player;
        AuctionHouse house = AuctionHouse.get();
        if (house == null) {
            sp.closeContainer();
            return;
        }
        com.zerog.neoessentials.util.SoundCompat.playNotifySound(sp, SoundEvents.UI_BUTTON_CLICK, SoundSource.MASTER, 1f, 1f);
        if (slotId == 4) {
            Lot lot = house.market().lot(lotId).orElse(null);
            if (lot == null) {
                sp.sendSystemMessage(MessageUtil.error("commands.neoessentials.ah.gui.no_longer_available"));
            } else if (lot.seller().equals(sp.getUUID())) {
                house.cancel(sp, lotId);
            } else {
                house.buy(sp, lotId);
            }
            AuctionMenu.open(sp, back);
        } else if (slotId == 8) {
            AuctionMenu.open(sp, back);
        }
    }

    @Override public ItemStack quickMoveStack(Player player, int index) { return ItemStack.EMPTY; }
    @Override public boolean stillValid(Player player) { return true; }
}
