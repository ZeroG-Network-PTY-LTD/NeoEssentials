package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.util.Place;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The blocks of sign shops: positions, signs, their storage blocks. Server thread only. */
final class ShopBlocks {
    private ShopBlocks() {}

    static Place place(ServerLevel level, BlockPos pos) {
        return new Place(level.dimension().identifier().toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    static BlockPos pos(Place place) { return new BlockPos(place.x(), place.y(), place.z()); }

    static Optional<ServerLevel> level(MinecraftServer server, String dimension) {
        Identifier id = Identifier.tryParse(dimension);
        if (id == null) return Optional.empty();
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().identifier().equals(id)) return Optional.of(level);
        }
        return Optional.empty();
    }

    /**
     * The storage block of a player shop, if its chunk is loaded and a block that holds items is
     * still there. A double chest is the whole double chest. Unloaded chunks are not loaded for a trade.
     */
    static Optional<ShopStorage> chest(MinecraftServer server, Place chest) {
        if (chest == null) return Optional.empty();
        Optional<ServerLevel> level = level(server, chest.dimension());
        if (level.isEmpty()) return Optional.empty();
        BlockPos pos = pos(chest);
        if (!level.get().isLoaded(pos)) return Optional.empty();
        return ShopStorage.at(level.get(), pos);
    }

    /** The blocks a new sign looks at for its storage, in this order. */
    private static final Direction[] AROUND = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};

    /**
     * What is next to a new sign: the storage block it would use, and otherwise the first block
     * that holds items in a way a shop can't use, for the message. {@code passedOver} is the block
     * holding the sign up when it can't stock a shop and another block was picked instead (a sign
     * on a hopper with a chest beside it), so the player can be told.
     */
    record NextTo(Optional<BlockPos> storage, Optional<BlockPos> unsupported, Optional<BlockPos> passedOver) {}

    /**
     * The storage a new player shop sign uses: the block the sign hangs on or stands on, if it holds
     * items, otherwise a vanilla chest first, then any other block that holds items, each looked for
     * below, above, then north, south, east, west. See {@link StorageRules#pick}.
     */
    static NextTo storageNextTo(ServerLevel level, BlockPos sign) {
        StorageRules.Kind[] kinds = new StorageRules.Kind[AROUND.length];
        boolean[] holdsSign = new boolean[AROUND.length];
        List<BlockPos> holders = holdsUp(level.getBlockState(sign), sign);
        for (int i = 0; i < AROUND.length; i++) {
            BlockPos at = sign.relative(AROUND[i]);
            kinds[i] = level.isLoaded(at) ? ShopStorage.kind(level, at) : StorageRules.Kind.NONE;
            holdsSign[i] = holders.contains(at);
        }
        int picked = StorageRules.pick(kinds, holdsSign);
        if (picked >= 0) {
            int passed = StorageRules.passedOver(kinds, holdsSign, picked);
            return new NextTo(Optional.of(sign.relative(AROUND[picked])), Optional.empty(),
                passed < 0 ? Optional.empty() : Optional.of(sign.relative(AROUND[passed])));
        }
        int odd = StorageRules.firstUnsupported(kinds);
        return new NextTo(Optional.empty(), odd < 0 ? Optional.empty() : Optional.of(sign.relative(AROUND[odd])), Optional.empty());
    }

    /**
     * The blocks that hold a sign up, so breaking or moving one breaks the sign: the block behind a
     * wall sign, under a standing sign, above a ceiling hanging sign, or either side of a wall
     * hanging sign. Empty for anything that is not a sign.
     */
    static List<BlockPos> holdsUp(BlockState state, BlockPos sign) {
        if (state.getBlock() instanceof WallSignBlock) return List.of(sign.relative(state.getValue(WallSignBlock.FACING).getOpposite()));
        if (state.getBlock() instanceof StandingSignBlock) return List.of(sign.below());
        if (state.getBlock() instanceof CeilingHangingSignBlock) return List.of(sign.above());
        if (state.getBlock() instanceof WallHangingSignBlock) {
            Direction facing = state.getValue(WallHangingSignBlock.FACING);
            return List.of(sign.relative(facing.getClockWise()), sign.relative(facing.getCounterClockWise()));
        }
        return List.of();
    }

    /**
     * The block and, for a double chest, its other half. Works for vanilla chests and for other
     * mods' chests that pair up the same way (with the vanilla chest's {@code type} and
     * {@code facing} states), such as Sophisticated Storage's.
     */
    static List<BlockPos> chestHalves(ServerLevel level, BlockPos pos) {
        List<BlockPos> halves = new ArrayList<>(List.of(pos));
        BlockState state = level.getBlockState(pos);
        BlockPos other = otherHalf(state, pos);
        if (other != null && level.isLoaded(other) && level.getBlockState(other).is(state.getBlock())) halves.add(other);
        return halves;
    }

    /** Where the other half of a double chest would be, from the block's own state; null for a single block. */
    static BlockPos otherHalf(BlockState state, BlockPos pos) {
        if (!state.hasProperty(BlockStateProperties.CHEST_TYPE) || !state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return null;
        if (state.getValue(BlockStateProperties.CHEST_TYPE) == ChestType.SINGLE) return null;
        // Reads only those two states, so it is right for any block that has them.
        return pos.relative(ChestBlock.getConnectedDirection(state));
    }

    /** The sign shops that use the storage block at this block, either half of a double chest. */
    static List<SignShop> shopsAtChest(Shops shops, ServerLevel level, BlockPos pos) {
        List<SignShop> found = new ArrayList<>();
        for (BlockPos half : chestHalves(level, pos)) found.addAll(shops.atChest(place(level, half)));
        return found;
    }

    static String[] readSign(SignBlockEntity sign) {
        String[] lines = new String[4];
        var messages = sign.getText(net.minecraft.world.level.block.entity.SignTextSlot.FRONT).getMessages(false);
        for (int i = 0; i < 4; i++) lines[i] = messages.get(i).getString();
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
            var changed = text.asMutable();
            for (int i = 0; i < 4; i++) changed = changed.setLine(i, Component.literal(lines[i]));
            return changed.asImmutable();
        }, net.minecraft.world.level.block.entity.SignTextSlot.FRONT);
        sign.setChanged();
        BlockState state = level.get().getBlockState(pos);
        level.get().sendBlockUpdated(pos, state, state, 3);
    }
}
