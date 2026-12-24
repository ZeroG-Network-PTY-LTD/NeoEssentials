package com.zerog.neoessentials.auctionhouse.gui;

import com.zerog.neoessentials.auctionhouse.AuctionHouse;
import com.zerog.neoessentials.auctionhouse.Lot;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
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
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * The three paged chest screens: everything for sale ({@code /ah}), the player's own listings
 * ({@code /ah selling}) and their collection box ({@code /ah expired}). Rows 1 to 5 show lots, the
 * bottom row is navigation, as before.
 *
 * <p>Each slot remembers the id of the lot it shows, so a click acts on exactly that lot, and the
 * auction house checks it again before anything happens. A lot sold or gone in the meantime is
 * refused, never swapped for whatever moved into its place.
 */
public final class AuctionMenu extends AbstractContainerMenu {
    public enum View { BROWSE, MINE, BOX }

    private static final int PAGE_SIZE = 45;
    private static final int DISPLAY_SLOTS = 54;
    private final SimpleContainer display = new SimpleContainer(DISPLAY_SLOTS);
    private final ServerPlayer viewer;
    private final View view;
    private final long[] shown = new long[PAGE_SIZE];
    private int page;
    private int pages = 1;

    private AuctionMenu(int containerId, Inventory playerInv, View view) {
        super(MenuType.GENERIC_9x6, containerId);
        this.viewer = (ServerPlayer) playerInv.player;
        this.view = view;
        for (int i = 0; i < DISPLAY_SLOTS; i++) {
            addSlot(new Slot(display, i, 0, 0) {
                @Override public boolean mayPickup(Player p) { return false; }
                @Override public boolean mayPlace(ItemStack s) { return false; }
            });
        }
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                addSlot(new Slot(playerInv, col + row * 9 + 9, 8 + col * 18, 174 + row * 18));
        for (int col = 0; col < 9; col++)
            addSlot(new Slot(playerInv, col, 8 + col * 18, 232));
        render();
    }

    public static void open(ServerPlayer player, View view) {
        String title = switch (view) {
            case BROWSE -> "commands.neoessentials.ah.gui.title_auction_house";
            case MINE -> "commands.neoessentials.ah.gui.my_listings";
            case BOX -> "commands.neoessentials.ah.gui.title_expired_items";
        };
        player.openMenu(new MenuProvider() {
            @Override public Component getDisplayName() { return Component.literal(MessageUtil.localize(title)); }
            @Override public AbstractContainerMenu createMenu(int id, Inventory inv, Player p) { return new AuctionMenu(id, inv, view); }
        });
    }

    private List<Lot> lots(AuctionHouse house) {
        return switch (view) {
            case BROWSE -> house.market().forSale();
            case MINE -> house.market().forSaleBy(viewer.getUUID());
            case BOX -> house.market().waitingFor(viewer.getUUID());
        };
    }

    private void render() {
        display.clearContent();
        java.util.Arrays.fill(shown, 0);
        AuctionHouse house = AuctionHouse.get();
        List<Lot> lots = house == null ? List.of() : lots(house);
        int maxPages = view == View.BOX || house == null ? Integer.MAX_VALUE : house.settings().maxPages();
        pages = Math.max(1, Math.min(maxPages, (lots.size() + PAGE_SIZE - 1) / PAGE_SIZE));
        page = Math.min(page, pages - 1);
        for (int i = 0; i < PAGE_SIZE; i++) {
            int index = page * PAGE_SIZE + i;
            if (index >= lots.size()) break;
            Lot lot = lots.get(index);
            shown[i] = lot.id();
            display.setItem(i, withLore(house.icon(lot), lore(house, lot)));
        }
        display.setItem(48, page > 0 ? AuctionGuiHelper.prevPageItem() : AuctionGuiHelper.prevPageBlockedItem());
        display.setItem(49, AuctionGuiHelper.closeItem());
        display.setItem(50, page + 1 < pages ? AuctionGuiHelper.nextPageItem() : AuctionGuiHelper.nextPageBlockedItem());
        switch (view) {
            case BROWSE -> display.setItem(53, AuctionGuiHelper.myListingsItem());
            case MINE -> {
                display.setItem(45, AuctionGuiHelper.backItem(MessageUtil.localize("commands.neoessentials.ah.gui.back_to_auction_house")));
                display.setItem(53, AuctionGuiHelper.expiredItemsButton());
            }
            case BOX -> display.setItem(45, AuctionGuiHelper.backItem(MessageUtil.localize("commands.neoessentials.ah.gui.back")));
        }
        for (int i = 45; i < 54; i++) if (display.getItem(i).isEmpty()) display.setItem(i, AuctionGuiHelper.fillerItem());
        broadcastChanges();
    }

    private List<Component> lore(AuctionHouse house, Lot lot) {
        List<Component> lines = new ArrayList<>();
        switch (view) {
            case BROWSE -> {
                lines.add(line("commands.neoessentials.ah.gui.seller", ChatFormatting.GRAY, lot.sellerName()));
                lines.add(line("commands.neoessentials.ah.gui.price", ChatFormatting.GOLD, AuctionHouse.price(lot)));
                lines.add(line("commands.neoessentials.ah.gui.time", ChatFormatting.DARK_PURPLE, house.timeLeft(lot)));
                lines.add(Component.empty());
                lines.add(line("commands.neoessentials.ah.gui.click_to_buy", ChatFormatting.YELLOW));
            }
            case MINE -> {
                lines.add(line("commands.neoessentials.ah.gui.price", ChatFormatting.GOLD, AuctionHouse.price(lot)));
                lines.add(line("commands.neoessentials.ah.gui.time", ChatFormatting.DARK_PURPLE, house.timeLeft(lot)));
                lines.add(Component.empty());
                lines.add(line("commands.neoessentials.ah.gui.click_to_manage", ChatFormatting.YELLOW));
            }
            case BOX -> {
                lines.add(line("commands.neoessentials.ah.gui.original_price", ChatFormatting.GOLD, AuctionHouse.price(lot)));
                lines.add(line("commands.neoessentials.ah.gui.why." + lot.why(), ChatFormatting.GRAY));
                lines.add(Component.empty());
                lines.add(line("commands.neoessentials.ah.gui.click_to_collect", ChatFormatting.GREEN));
            }
        }
        return lines;
    }

    static Component line(String key, ChatFormatting style, Object... args) {
        return Component.literal(MessageUtil.localize(key, args)).withStyle(style);
    }

    static ItemStack withLore(ItemStack stack, List<Component> lines) {
        stack.set(DataComponents.LORE, new ItemLore(lines));
        return stack;
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput clickType, Player player) {
        if (slotId < 0 || slotId >= DISPLAY_SLOTS) {
            super.clicked(slotId, button, clickType, player);
            return;
        }
        // Only plain clicks on the display: no dragging, swapping or throwing its items.
        if (clickType != ContainerInput.PICKUP && clickType != ContainerInput.QUICK_MOVE) return;
        ServerPlayer sp = (ServerPlayer) player;
        AuctionHouse house = AuctionHouse.get();
        if (house == null) {
            sp.closeContainer();
            return;
        }
        com.zerog.neoessentials.util.SoundCompat.playNotifySound(sp, SoundEvents.UI_BUTTON_CLICK, SoundSource.MASTER, 1f, 1f);
        if (slotId < PAGE_SIZE) {
            long id = shown[slotId];
            if (id == 0) return;
            if (view == View.BOX) {
                house.collect(sp, id);
                render();
            } else {
                LotMenu.open(sp, id, view);
            }
            return;
        }
        switch (slotId) {
            case 45 -> {
                if (view == View.MINE) open(sp, View.BROWSE);
                else if (view == View.BOX) open(sp, View.MINE);
            }
            case 48 -> { if (page > 0) { page--; render(); } }
            case 49 -> sp.closeContainer();
            case 50 -> { if (page + 1 < pages) { page++; render(); } }
            case 53 -> {
                if (view == View.BROWSE) open(sp, View.MINE);
                else if (view == View.MINE) open(sp, View.BOX);
            }
            default -> { }
        }
    }

    @Override public ItemStack quickMoveStack(Player player, int index) { return ItemStack.EMPTY; }
    @Override public boolean stillValid(Player player) { return true; }
}
