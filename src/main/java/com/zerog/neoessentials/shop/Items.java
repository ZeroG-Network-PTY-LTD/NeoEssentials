package com.zerog.neoessentials.shop;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.zerog.neoessentials.util.ItemNames;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * The item side of shops: turning a stored id and components into a stack, and counting,
 * taking and giving items. Call on the server thread.
 *
 * <p>Components are stored as the JSON of the item's whole component map, the format the old
 * shops wrote, so old records keep working.
 */
final class Items {
    private static final Logger LOGGER = LoggerFactory.getLogger(Items.class);

    private Items() {}

    /** A stack of one, or empty if the item doesn't exist (any more). */
    static ItemStack stack(String id, String components) {
        if (id == null || id.isBlank()) return ItemStack.EMPTY;
        ItemStack stack = ItemNames.resolve(id);
        if (stack == null) return ItemStack.EMPTY;
        if (components == null || components.isBlank()) return stack;
        try {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
            DataComponentMap map = DataComponentMap.CODEC.parse(ops, JsonParser.parseString(components)).getOrThrow();
            stack.applyComponents(map);
        } catch (RuntimeException e) {
            // Trading a plain lookalike could hand out or take the wrong thing.
            LOGGER.error("The stored data of shop item {} can't be read, so the shop won't trade it: {}", id, e.getMessage());
            return ItemStack.EMPTY;
        }
        return stack;
    }

    static ItemStack stack(SignShop shop) { return stack(shop.item(), shop.components()); }
    static ItemStack stack(NpcShop.Listing listing) { return stack(listing.itemId(), listing.components()); }

    /** The components of a held item as JSON, or null when it has nothing beyond its defaults. */
    static String components(ItemStack held) {
        if (held.isEmpty() || held.getComponents().equals(new ItemStack(held.getItem()).getComponents())) return null;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        return DataComponentMap.CODEC.encodeStart(ops, held.getComponents()).getOrThrow().toString();
    }

    static String id(ItemStack stack) { return ItemNames.id(stack); }

    /** The item's own name, custom names included; the id when it doesn't resolve. */
    static String name(String id, String components) {
        ItemStack stack = stack(id, components);
        return stack.isEmpty() ? SignText.idName(id) : stack.getHoverName().getString();
    }

    /**
     * Whether a stack counts as the shop's item. An item with its own data (a name, enchantments,
     * modded data) must match exactly; a plain item matches any stack of that item, so worn tools
     * still count, as before.
     */
    static boolean matches(ItemStack slot, ItemStack target) {
        if (slot.isEmpty()) return false;
        boolean plain = target.getComponents().equals(new ItemStack(target.getItem()).getComponents());
        return plain ? ItemStack.isSameItem(slot, target) : ItemStack.isSameItemSameComponents(slot, target);
    }

    static int count(Container container, ItemStack target) {
        int count = 0;
        for (int i = 0; i < slots(container); i++) {
            ItemStack slot = container.getItem(i);
            if (matches(slot, target)) count += slot.getCount();
        }
        return count;
    }

    /** How many more of the item fit, counting up to {@code enough}. */
    static int room(Container container, ItemStack target, int enough) {
        int room = 0;
        for (int i = 0; i < slots(container) && room < enough; i++) {
            ItemStack slot = container.getItem(i);
            if (slot.isEmpty()) {
                if (container.canPlaceItem(i, target)) room += Math.min(target.getMaxStackSize(), container.getMaxStackSize());
            } else if (ItemStack.isSameItemSameComponents(slot, target)) {
                room += Math.max(0, Math.min(slot.getMaxStackSize(), container.getMaxStackSize()) - slot.getCount());
            }
        }
        return room;
    }

    /**
     * Takes up to {@code amount} matching items and returns the stacks as they were, so worn or
     * named items move on unchanged instead of being swapped for new ones.
     */
    static List<ItemStack> take(Container container, ItemStack target, int amount) {
        List<ItemStack> taken = new ArrayList<>();
        int left = amount;
        for (int i = 0; i < slots(container) && left > 0; i++) {
            ItemStack slot = container.getItem(i);
            if (!matches(slot, target)) continue;
            ItemStack took = container.removeItem(i, Math.min(slot.getCount(), left));
            left -= took.getCount();
            if (!took.isEmpty()) taken.add(took);
        }
        changed(container);
        return taken;
    }

    static int total(List<ItemStack> stacks) {
        return stacks.stream().mapToInt(ItemStack::getCount).sum();
    }

    /** New stacks of the item, for admin shops, which create what they sell. */
    static List<ItemStack> fresh(ItemStack target, int amount) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int left = amount; left > 0; ) {
            int part = Math.min(left, target.getMaxStackSize());
            stacks.add(target.copyWithCount(part));
            left -= part;
        }
        return stacks;
    }

    /** Puts stacks into a container, filling matching stacks first. Returns what did not fit. */
    static List<ItemStack> put(Container container, List<ItemStack> stacks) {
        List<ItemStack> left = new ArrayList<>();
        for (ItemStack original : stacks) {
            ItemStack stack = original.copy();
            int limit = Math.min(stack.getMaxStackSize(), container.getMaxStackSize());
            for (int i = 0; i < slots(container) && !stack.isEmpty(); i++) {
                ItemStack slot = container.getItem(i);
                if (ItemStack.isSameItemSameComponents(slot, stack) && slot.getCount() < limit) {
                    int add = Math.min(limit - slot.getCount(), stack.getCount());
                    slot.grow(add);
                    container.setItem(i, slot);
                    stack.shrink(add);
                }
            }
            for (int i = 0; i < slots(container) && !stack.isEmpty(); i++) {
                if (container.getItem(i).isEmpty() && container.canPlaceItem(i, stack)) {
                    container.setItem(i, stack.split(limit));
                }
            }
            if (!stack.isEmpty()) left.add(stack);
        }
        changed(container);
        return left;
    }

    /** Gives stacks to a player; whatever does not fit is dropped at their feet, never lost. */
    static void give(ServerPlayer player, List<ItemStack> stacks) {
        for (ItemStack original : stacks) {
            ItemStack stack = original.copy();
            player.getInventory().add(stack);
            if (!stack.isEmpty()) player.drop(stack, false);
        }
        player.inventoryMenu.broadcastChanges();
    }

    /** For a player, the main inventory and hotbar only: a trade never takes worn armor or the offhand item. */
    private static int slots(Container container) {
        return container instanceof Inventory inv ? inv.items.size() : container.getContainerSize();
    }

    private static void changed(Container container) {
        if (container instanceof BlockEntity be) be.setChanged();
        else container.setChanged();
    }
}
