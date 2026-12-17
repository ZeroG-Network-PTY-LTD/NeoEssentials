package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.util.Place;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The blocks of sign shops: positions, signs, their chests. Server thread only. */
final class ShopBlocks {
    private ShopBlocks() {}

    static Place place(ServerLevel level, BlockPos pos) {
        return new Place(level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    static BlockPos pos(Place place) { return new BlockPos(place.x(), place.y(), place.z()); }

    static Optional<ServerLevel> level(MinecraftServer server, String dimension) {
        ResourceLocation id = ResourceLocation.tryParse(dimension);
        if (id == null) return Optional.empty();
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().equals(id)) return Optional.of(level);
        }
        return Optional.empty();
    }

    /**
     * The chest of a player shop, if its chunk is loaded and a container is still there. A
     * double chest is the whole double chest. Unloaded chunks are not loaded for a trade.
     */
    static Optional<Container> chest(MinecraftServer server, Place chest) {
        if (chest == null) return Optional.empty();
        Optional<ServerLevel> level = level(server, chest.dimension());
        if (level.isEmpty()) return Optional.empty();
        BlockPos pos = pos(chest);
        if (!level.get().isLoaded(pos)) return Optional.empty();
        return Optional.ofNullable(HopperBlockEntity.getContainerAt(level.get(), pos));
    }

    /** The chest a new player shop sign uses: below, above, then north, south, east, west. */
    static Optional<BlockPos> chestNextTo(ServerLevel level, BlockPos sign) {
        for (Direction d : new Direction[] {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            BlockPos at = sign.relative(d);
            if (level.getBlockEntity(at) instanceof ChestBlockEntity) return Optional.of(at);
        }
        return Optional.empty();
    }

    /** The block and, for a double chest, its other half. */
    static List<BlockPos> chestHalves(ServerLevel level, BlockPos pos) {
        List<BlockPos> halves = new ArrayList<>(List.of(pos));
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            halves.add(pos.relative(ChestBlock.getConnectedDirection(state)));
        }
        return halves;
    }

    /** The sign shops that use the chest at this block, either half of a double chest. */
    static List<SignShop> shopsAtChest(Shops shops, ServerLevel level, BlockPos pos) {
        List<SignShop> found = new ArrayList<>();
        for (BlockPos half : chestHalves(level, pos)) found.addAll(shops.atChest(place(level, half)));
        return found;
    }

    static String[] readSign(SignBlockEntity sign) {
        String[] lines = new String[4];
        for (int i = 0; i < 4; i++) lines[i] = sign.getFrontText().getMessage(i, false).getString();
        return lines;
    }

    /** Writes a shop's lines on its sign, if the sign is loaded. */
    static void writeSign(MinecraftServer server, SignShop shop) {
        Optional<ServerLevel> level = level(server, shop.sign().dimension());
        if (level.isEmpty()) return;
        BlockPos pos = pos(shop.sign());
        if (!level.get().isLoaded(pos)) return;
        BlockEntity be = level.get().getBlockEntity(pos);
        if (!(be instanceof SignBlockEntity sign)) return;
        String[] lines = SignText.format(shop, shop.item() == null ? "" : Items.name(shop.item(), shop.components()));
        sign.updateText(text -> {
            var changed = text;
            for (int i = 0; i < 4; i++) changed = changed.setMessage(i, Component.literal(lines[i]));
            return changed;
        }, true);
        sign.setChanged();
        BlockState state = level.get().getBlockState(pos);
        level.get().sendBlockUpdated(pos, state, state, 3);
    }
}
