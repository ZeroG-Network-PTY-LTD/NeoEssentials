package com.zerog.neoessentials.crates.gui;

import com.zerog.neoessentials.chat.RichTextFormatter;
import com.zerog.neoessentials.crates.CrateDefinition;
import com.zerog.neoessentials.crates.CrateDefinition.Reward;
import com.zerog.neoessentials.crates.CrateItems;
import com.zerog.neoessentials.crates.GhostSweeper;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.List;

/**
 * The rewards of a crate and their drop rates, 45 to a page. Costs nothing and gives nothing.
 * Rewards that can never be drawn (weight 0) are left out (#156).
 */
public final class PreviewMenu extends CrateScreen {
    private static final int PAGE = 45;

    private final CrateDefinition crate;
    private int page;

    private PreviewMenu(int id, ServerPlayer viewer, CrateDefinition crate) {
        super(id, viewer);
        this.crate = crate;
        draw();
    }

    public static void open(ServerPlayer player, CrateDefinition crate) {
        Component title = RichTextFormatter.processTablistText(MessageUtil.localize("commands.neoessentials.crate.gui.preview_title", crate.displayName()));
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new PreviewMenu(id, player, crate), title));
    }

    private int pages() { return Math.max(1, (crate.drawable().size() + PAGE - 1) / PAGE); }

    private void draw() {
        List<Reward> rewards = crate.drawable();
        for (int i = 0; i < 54; i++) display.forceSetItem(i, ItemStack.EMPTY);
        for (int i = 0; i < PAGE && page * PAGE + i < rewards.size(); i++) {
            Reward r = rewards.get(page * PAGE + i);
            ItemStack icon = RewardIcons.icon(r, viewer.level().getServer().registryAccess());
            if (icon.isEmpty()) continue;
            icon.set(DataComponents.LORE, new ItemLore(List.of(
                Component.literal(MessageUtil.localize("commands.neoessentials.crate.gui.drop_rate", CrateDefinition.rate(crate.chance(r))))
                    .withStyle(ChatFormatting.GRAY))));
            display.forceSetItem(i, icon);
        }
        ItemStack filler = button(Items.STAINED_GLASS_PANE.pick(net.minecraft.world.item.DyeColor.LIGHT_GRAY), Component.literal(" "));
        for (int slot = 45; slot < 54; slot++) display.forceSetItem(slot, filler);
        display.forceSetItem(48, button(page > 0 ? Items.ARROW : Items.DYE.pick(net.minecraft.world.item.DyeColor.GRAY),
            Component.translatable("spectatorMenu.previous_page").withStyle(page > 0 ? ChatFormatting.WHITE : ChatFormatting.DARK_GRAY)));
        display.forceSetItem(49, button(Items.BARRIER, Component.translatable("spectatorMenu.close").withStyle(ChatFormatting.RED)));
        display.forceSetItem(50, button(page + 1 < pages() ? Items.ARROW : Items.DYE.pick(net.minecraft.world.item.DyeColor.GRAY),
            Component.translatable("spectatorMenu.next_page").withStyle(page + 1 < pages() ? ChatFormatting.WHITE : ChatFormatting.DARK_GRAY)));
        broadcastChanges();
    }

    private static ItemStack button(net.minecraft.world.item.Item item, Component name) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, name);
        return CrateItems.ghost(stack);
    }

    @Override public void clicked(int slot, int button, ContainerInput type, Player player) {
        if (type == ContainerInput.THROW) return;
        switch (slot) {
            case 48 -> { if (page > 0) { page--; draw(); } }
            case 49 -> viewer.closeContainer();
            case 50 -> { if (page + 1 < pages()) { page++; draw(); } }
            default -> { }
        }
    }

    @Override public void removed(Player player) {
        super.removed(player);
        GhostSweeper.closed(viewer);
    }
}
