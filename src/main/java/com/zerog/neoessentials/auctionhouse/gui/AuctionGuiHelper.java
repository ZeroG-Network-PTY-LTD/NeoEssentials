package com.zerog.neoessentials.auctionhouse.gui;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
/** Buttons shared by the auction house menus and other paged menus (crates, leaderboards, random teleport). */
public final class AuctionGuiHelper {
    private AuctionGuiHelper() {}
    public static ItemStack prevPageItem() {
        return named(headWithTexture(HeadTextures.GUI_PREVIOUS_PAGE),
                Component.translatable("spectatorMenu.previous_page").withStyle(ChatFormatting.WHITE));
    }
    public static ItemStack prevPageBlockedItem() {
        return named(headWithTexture(HeadTextures.GUI_PREVIOUS_PAGE_BLOCKED),
                Component.translatable("spectatorMenu.previous_page").withStyle(ChatFormatting.DARK_GRAY));
    }
    public static ItemStack nextPageItem() {
        return named(headWithTexture(HeadTextures.GUI_NEXT_PAGE),
                Component.translatable("spectatorMenu.next_page").withStyle(ChatFormatting.WHITE));
    }
    public static ItemStack nextPageBlockedItem() {
        return named(headWithTexture(HeadTextures.GUI_NEXT_PAGE_BLOCKED),
                Component.translatable("spectatorMenu.next_page").withStyle(ChatFormatting.DARK_GRAY));
    }
    public static ItemStack closeItem() {
        return named(new ItemStack(Items.BARRIER),
                Component.translatable("spectatorMenu.close").withStyle(ChatFormatting.RED));
    }
    public static ItemStack fillerItem() {
        return named(new ItemStack(Items.LIGHT_GRAY_STAINED_GLASS_PANE), Component.literal(" "));
    }
    public static ItemStack backItem(String label) {
        return named(new ItemStack(Items.RED_CONCRETE), Component.literal(label).withStyle(ChatFormatting.RED));
    }
    public static ItemStack myListingsItem() {
        return named(new ItemStack(Items.CHEST), Component.literal(MessageUtil.localize("commands.neoessentials.ah.gui.my_listings")).withStyle(ChatFormatting.GREEN));
    }
    public static ItemStack expiredItemsButton() {
        return named(new ItemStack(Items.HOPPER), Component.literal(MessageUtil.localize("commands.neoessentials.ah.gui.expired_items_button")).withStyle(ChatFormatting.RED));
    }
    public static ItemStack named(ItemStack stack, Component name) {
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, name);
        return stack;
    }
    private static ItemStack headWithTexture(String texture) {
        ItemStack head = new ItemStack(Items.PLAYER_HEAD);
        com.mojang.authlib.properties.PropertyMap map = new com.mojang.authlib.properties.PropertyMap();
        map.put("textures", new com.mojang.authlib.properties.Property("textures", texture));
        head.set(net.minecraft.core.component.DataComponents.PROFILE,
                new net.minecraft.world.item.component.ResolvableProfile(
                        java.util.Optional.empty(), java.util.Optional.empty(), map));
        return head;
    }
}