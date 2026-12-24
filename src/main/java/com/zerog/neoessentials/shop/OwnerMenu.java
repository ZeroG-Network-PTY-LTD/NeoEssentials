package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.auctionhouse.gui.AuctionGuiHelper;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The owner window of a sign shop: a vanilla 3-row chest, so clients need nothing extra. It opens
 * when the owner right-clicks their own shop sign (not sneaking), and with {@code /chestshop menu}
 * for the owner and shop admins. Layout:
 * <pre>
 *  row 1:  summary . info . open storage . hologram . remove
 *  row 2:  . buy price . sell price . quantity . item .
 *  row 3:  the blocks with a block entity touching the storage, click to link or unlink
 * </pre>
 * Prices and quantity are typed into chat ({@link ShopPrompts}); the item is set by clicking its
 * button with the new item on the cursor (the item stays on the cursor). Removing asks for a
 * second click. Every change goes through {@link ShopEdits} or {@link ShopLinks}, with the same
 * checks as the commands. The shop is looked up again for every click and redraw.
 */
final class OwnerMenu extends AbstractContainerMenu {
    private static final String SHOP = "commands.neoessentials.shop.";
    private static final int SLOTS = 27;
    static final int SUMMARY = 0, INFO = 2, STORAGE = 4, HOLOGRAM = 6, REMOVE = 8;
    static final int BUY = 10, SELL = 12, QUANTITY = 14, ITEM = 16;
    static final int FIRST_NEIGHBOUR = 18;
    /**
     * How far the player may walk before the window closes: from the sign, or from where they
     * stood when it opened. A hologram can be moved well away from its sign, and a click on it
     * opens this window too.
     */
    private static final double REACH = 8;

    private final String key;
    private final Vec3 openedAt;
    private final SimpleContainer display = new SimpleContainer(SLOTS);
    private List<ShopLinks.Candidate> shownNeighbours = List.of();
    private long removeAskedUntil;

    static void open(ServerPlayer player, SignShop shop) {
        if (!OwnerMenuRules.mayOpen(ShopEdits.who(player, shop))) {
            player.sendSystemMessage(MessageUtil.component(SHOP + "menu_not_allowed"));
            return;
        }
        String key = shop.key();
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new OwnerMenu(id, inventory, key),
            MessageUtil.component(SHOP + "menu_title", shop.ownerName())));
    }

    private OwnerMenu(int id, Inventory inventory, String key) {
        super(MenuType.GENERIC_9x3, id);
        this.key = key;
        this.openedAt = inventory.player.position();
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) addSlot(new Shown(display, col + row * 9, 8 + col * 18, 18 + row * 18));
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, 84 + row * 18));
        }
        for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col, 8 + col * 18, 142));
        if (inventory.player instanceof ServerPlayer sp) fill(sp);
    }

    private Optional<SignShop> shop() {
        Shops shops = Shops.get();
        return shops == null ? Optional.empty() : shops.sign(key);
    }

    @Override
    public void clicked(int slot, int button, ContainerInput type, Player player) {
        if (slot < 0 || slot >= SLOTS) {
            // The player's own inventory works as usual, but nothing is shift-clicked into the window.
            if (type != ContainerInput.QUICK_MOVE) super.clicked(slot, button, type, player);
            return;
        }
        if (!(player instanceof ServerPlayer sp) || type != ContainerInput.PICKUP) {
            sendAllDataToRemote();
            return;
        }
        Optional<SignShop> found = shop();
        if (found.isEmpty()) {
            sp.closeContainer();
            return;
        }
        SignShop shop = found.get();
        switch (slot) {
            case INFO -> later(sp, () -> {
                sp.closeContainer();
                SignEvents.info(sp, shop);
            });
            case STORAGE -> later(sp, () -> ShopEdits.openStorage(sp, key));
            case HOLOGRAM -> ShopEdits.hologram(sp, key);
            case REMOVE -> {
                long now = System.currentTimeMillis();
                if (now <= removeAskedUntil) {
                    if (ShopEdits.remove(sp, key)) later(sp, sp::closeContainer);
                } else if (OwnerMenuRules.allowed(OwnerMenuRules.Action.REMOVE, ShopEdits.who(sp, shop))) {
                    removeAskedUntil = now + Confirmations.WINDOW_MS;
                } else {
                    sp.sendSystemMessage(MessageUtil.component(SHOP + "menu_not_allowed"));
                }
            }
            case BUY -> ask(sp, shop, OwnerMenuRules.Action.PRICES, ShopPrompts.Kind.BUY);
            case SELL -> ask(sp, shop, OwnerMenuRules.Action.PRICES, ShopPrompts.Kind.SELL);
            case QUANTITY -> ask(sp, shop, OwnerMenuRules.Action.QUANTITY, ShopPrompts.Kind.QUANTITY);
            case ITEM -> {
                ItemStack carried = getCarried();
                if (carried.isEmpty()) sp.sendSystemMessage(MessageUtil.component(SHOP + "menu_item_hint"));
                else ShopEdits.item(sp, key, carried);
            }
            default -> {
                int n = slot - FIRST_NEIGHBOUR;
                if (n >= 0 && n < shownNeighbours.size() && shop.chest() != null) {
                    ShopBlocks.level(sp.level().getServer(), shop.chest().dimension())
                        .ifPresent(level -> ShopLinks.toggle(sp, level, shownNeighbours.get(n).pos()));
                }
            }
        }
        if (sp.containerMenu == this) {
            fill(sp);
            // The client guessed the click moved an item; send the real state, cursor included.
            sendAllDataToRemote();
        }
    }

    private void ask(ServerPlayer player, SignShop shop, OwnerMenuRules.Action action, ShopPrompts.Kind kind) {
        if (!OwnerMenuRules.allowed(action, ShopEdits.who(player, shop))) {
            player.sendSystemMessage(MessageUtil.component(SHOP + "menu_not_allowed"));
            return;
        }
        later(player, () -> ShopPrompts.ask(player, shop, kind));
    }

    /**
     * After the click is done: closing this window or opening another one in the middle of the
     * click would leave the client and server disagreeing about the new window's slots.
     */
    private static void later(ServerPlayer player, Runnable work) {
        MinecraftServer server = player.level().getServer();
        if (server != null) server.schedule(new TickTask(server.getTickCount(), work));
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        Optional<SignShop> shop = shop();
        if (shop.isEmpty()) return false;
        if (!shop.get().sign().dimension().equals(player.level().dimension().identifier().toString())) return false;
        BlockPos sign = ShopBlocks.pos(shop.get().sign());
        return player.distanceToSqr(sign.getX() + 0.5, sign.getY() + 0.5, sign.getZ() + 0.5) <= REACH * REACH
            || player.distanceToSqr(openedAt) <= REACH * REACH;
    }

    /** Draws the window from the shop as it is now. */
    private void fill(ServerPlayer player) {
        display.clearContent();
        for (int i = 0; i < SLOTS; i++) display.setItem(i, AuctionGuiHelper.fillerItem());
        Optional<SignShop> found = shop();
        if (found.isEmpty()) {
            broadcastChanges();
            return;
        }
        SignShop shop = found.get();
        OwnerMenuRules.Who who = ShopEdits.who(player, shop);
        String symbol = Economy.symbol();

        display.setItem(SUMMARY, summary(player, shop, symbol));
        display.setItem(INFO, button(net.minecraft.world.item.Items.BOOK, "menu_info", List.of(line("menu_info_lore"))));
        if (!shop.admin()) {
            display.setItem(STORAGE, button(net.minecraft.world.item.Items.CHEST, "menu_storage",
                List.of(line(allowed(OwnerMenuRules.Action.OPEN_STORAGE, who) ? "menu_storage_lore" : "menu_not_allowed_lore"))));
        }
        display.setItem(HOLOGRAM, button(net.minecraft.world.item.Items.END_ROD, "menu_hologram", List.of(
            line(shop.hologram().enabled() ? "menu_on" : "menu_off"),
            line(allowed(OwnerMenuRules.Action.HOLOGRAM, who) ? "menu_click_toggle" : "menu_not_allowed_lore"))));
        boolean asking = System.currentTimeMillis() <= removeAskedUntil;
        display.setItem(REMOVE, button(asking ? net.minecraft.world.item.Items.TNT : net.minecraft.world.item.Items.BARRIER,
            asking ? "menu_remove_confirm" : "menu_remove",
            List.of(line(allowed(OwnerMenuRules.Action.REMOVE, who) ? (asking ? "menu_remove_confirm_lore" : "menu_remove_lore") : "menu_not_allowed_lore"))));

        boolean prices = allowed(OwnerMenuRules.Action.PRICES, who);
        display.setItem(BUY, button(net.minecraft.world.item.Items.EMERALD, "menu_buy", List.of(
            line("menu_current", shop.buy() == null ? MessageUtil.localize(SHOP + "menu_not_selling") : symbol + shop.buy().toPlainString()),
            line(prices ? "menu_click_type" : "menu_not_allowed_lore"))));
        if (!shop.commandShop()) {
            display.setItem(SELL, button(net.minecraft.world.item.Items.GOLD_INGOT, "menu_sell", List.of(
                line("menu_current", shop.sell() == null ? MessageUtil.localize(SHOP + "menu_not_buying") : symbol + shop.sell().toPlainString()),
                line(prices ? "menu_click_type" : "menu_not_allowed_lore"))));
            display.setItem(QUANTITY, button(net.minecraft.world.item.Items.PAPER, "menu_quantity", List.of(
                line("menu_current", String.valueOf(shop.quantity())),
                line(allowed(OwnerMenuRules.Action.QUANTITY, who) ? "menu_click_type" : "menu_not_allowed_lore"))));
            display.setItem(ITEM, button(net.minecraft.world.item.Items.ITEM_FRAME, "menu_item", List.of(
                line("menu_current", shop.pending() ? "?" : Items.name(shop.item(), shop.components())),
                line(allowed(OwnerMenuRules.Action.ITEM, who) ? "menu_item_lore" : "menu_not_allowed_lore"))));
        }

        shownNeighbours = List.of();
        if (!shop.admin() && shop.chest() != null) {
            Optional<ServerLevel> level = ShopBlocks.level(player.level().getServer(), shop.chest().dimension());
            if (level.isPresent()) {
                List<ShopLinks.Candidate> all = ShopLinks.candidates(level.get(), shop);
                shownNeighbours = all.subList(0, Math.min(all.size(), SLOTS - FIRST_NEIGHBOUR));
                for (int i = 0; i < shownNeighbours.size(); i++) display.setItem(FIRST_NEIGHBOUR + i, neighbour(shownNeighbours.get(i)));
                if (all.isEmpty()) {
                    display.setItem(FIRST_NEIGHBOUR + 4, button(net.minecraft.world.item.Items.HOPPER, "menu_links_none",
                        List.of(line("menu_links_none_lore"), line("menu_links_none_lore2"))));
                }
            }
        }
        broadcastChanges();
    }

    private static boolean allowed(OwnerMenuRules.Action action, OwnerMenuRules.Who who) {
        return OwnerMenuRules.allowed(action, who);
    }

    private ItemStack summary(ServerPlayer player, SignShop shop, String symbol) {
        ItemStack icon = shop.commandShop() ? new ItemStack(net.minecraft.world.item.Items.COMMAND_BLOCK)
            : shop.pending() ? new ItemStack(net.minecraft.world.item.Items.BARRIER) : Items.stack(shop);
        if (icon.isEmpty()) icon = new ItemStack(net.minecraft.world.item.Items.BARRIER);
        String what = shop.commandShop() ? "[Command] " + shop.commands().label()
            : shop.pending() ? "?" : Items.name(shop.item(), shop.components());
        icon.set(DataComponents.CUSTOM_NAME, Component.literal(what).withStyle(ChatFormatting.GOLD));
        List<Component> lore = new ArrayList<>();
        lore.add(line("menu_sum_quantity", shop.quantity()));
        lore.add(line("menu_sum_buy", shop.buy() == null ? "-" : symbol + shop.buy().toPlainString()));
        lore.add(line("menu_sum_sell", shop.sell() == null ? "-" : symbol + shop.sell().toPlainString()));
        lore.add(line("menu_sum_owner", shop.ownerName()));
        lore.add(line("menu_sum_sales", shop.sales().count()));
        if (!shop.admin()) {
            ItemStack target = Items.stack(shop);
            Optional<ShopStorage> storage = ShopBlocks.chest(player.level().getServer(), shop.chest());
            if (storage.isEmpty()) {
                lore.add(line("menu_sum_no_storage"));
            } else if (!target.isEmpty()) {
                lore.add(line("menu_sum_stock", storage.get().count(target)));
                lore.add(line("menu_sum_room", storage.get().room(target, 100_000)));
            }
            lore.add(line("menu_sum_storage", shop.chest().x(), shop.chest().y(), shop.chest().z()));
        }
        icon.set(DataComponents.LORE, new ItemLore(lore));
        return icon;
    }

    private static ItemStack neighbour(ShopLinks.Candidate c) {
        Item item = c.block().getBlock().asItem();
        ItemStack icon = new ItemStack(item == net.minecraft.world.item.Items.AIR ? net.minecraft.world.item.Items.STRUCTURE_VOID : item);
        icon.set(DataComponents.CUSTOM_NAME, Component.literal(ShopLinks.blockName(c.block())).withStyle(ChatFormatting.AQUA));
        String state = switch (c.state()) {
            case LINKED -> "menu_link_linked";
            case LINKABLE -> "menu_link_linkable";
            case CHANGED -> "menu_link_changed";
            case NOT_PLACED_BY_OWNER -> "menu_link_not_placed";
        };
        icon.set(DataComponents.LORE, new ItemLore(List.of(
            line("menu_link_pos", c.pos().getX(), c.pos().getY(), c.pos().getZ()), line(state))));
        if (c.state() == ShopLinks.State.LINKED) icon.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return icon;
    }

    private static ItemStack button(Item item, String nameKey, List<Component> lore) {
        ItemStack stack = AuctionGuiHelper.named(new ItemStack(item),
            Component.literal(MessageUtil.localize(SHOP + nameKey)).withStyle(ChatFormatting.YELLOW));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        return stack;
    }

    private static Component line(String key, Object... args) {
        return Component.literal(MessageUtil.localize(SHOP + key, args)).withStyle(s -> s.withItalic(false));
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
