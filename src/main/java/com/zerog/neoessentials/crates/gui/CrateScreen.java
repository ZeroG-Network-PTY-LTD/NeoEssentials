package com.zerog.neoessentials.crates.gui;

import com.zerog.neoessentials.crates.GhostSweeper;
import com.zerog.neoessentials.util.ReadOnlyContainer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * A six-row screen that only shows things: nothing can be taken out or put in. Everything shown
 * is a marked display copy, swept out of the inventory if a client mod copies it there.
 */
abstract class CrateScreen extends AbstractContainerMenu {
    protected final ReadOnlyContainer display = new ReadOnlyContainer(54);
    protected final ServerPlayer viewer;

    CrateScreen(int id, ServerPlayer viewer) {
        super(MenuType.GENERIC_9x6, id);
        this.viewer = viewer;
        for (int i = 0; i < 54; i++) {
            addSlot(new Slot(display, i, 0, 0) {
                @Override public boolean mayPickup(Player p) { return false; }
                @Override public boolean mayPlace(ItemStack s) { return false; }
            });
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) addSlot(new Slot(viewer.getInventory(), col + row * 9 + 9, 8 + col * 18, 174 + row * 18));
        }
        for (int col = 0; col < 9; col++) addSlot(new Slot(viewer.getInventory(), col, 8 + col * 18, 232));
        GhostSweeper.opened(viewer);
    }

    @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
    @Override public boolean stillValid(Player player) { return true; }
}
