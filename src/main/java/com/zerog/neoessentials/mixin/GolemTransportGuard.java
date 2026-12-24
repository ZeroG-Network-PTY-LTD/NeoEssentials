package com.zerog.neoessentials.mixin;

import com.zerog.neoessentials.shop.ShopChestGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.behavior.TransportItemsBetweenContainers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/**
 * Keeps copper golems away from the storage of player sign shops (26.2).
 *
 * <p>A copper golem carries items from copper chests to plain and trapped chests. It reaches a
 * chest's vanilla container directly: it never asks for the item capability that
 * {@link ShopChestGuard} locks, and it never goes through the hopper code that
 * {@link HopperContainerGuard} covers. Without this, anyone could build a copper golem and a chest
 * of their own near a shop whose storage is a copper chest, and the golem would carry the shop's
 * stock away. It would also drop any item into a shop whose storage is a plain chest.
 *
 * <p>A protected shop's storage (or a double chest with a shop on either half) is never picked as
 * a target, and a golem that already walks to a chest drops it as soon as the chest becomes a
 * shop's storage. Other chests are not touched. {@code shop.protectChestsFromAutomation} set to
 * false turns this off, the same as for hoppers.
 */
@Mixin(TransportItemsBetweenContainers.class)
public abstract class GolemTransportGuard {
    @Shadow private TransportItemsBetweenContainers.TransportItemTarget target;

    /** A shop's storage is never chosen as a place to take items from or put items in. */
    @Inject(method = "isTargetValidToPick", at = @At("HEAD"), cancellable = true)
    private void neoessentials$skipShopStorage(PathfinderMob body, Level level, BlockEntity blockEntity,
                                               Set<GlobalPos> visitedPositions, Set<GlobalPos> unreachablePositions,
                                               AABB targetBlockSearchArea,
                                               CallbackInfoReturnable<TransportItemsBetweenContainers.TransportItemTarget> cir) {
        if (ShopChestGuard.locked(level, blockEntity.getBlockPos(), blockEntity.getBlockState())) cir.setReturnValue(null);
    }

    /** A chest that became a shop's storage after the golem chose it is no longer a valid target. */
    @Inject(method = "hasValidTarget", at = @At("HEAD"), cancellable = true)
    private void neoessentials$dropShopStorage(Level level, PathfinderMob body, CallbackInfoReturnable<Boolean> cir) {
        TransportItemsBetweenContainers.TransportItemTarget current = this.target;
        if (current == null) return;
        BlockPos pos = current.pos();
        if (ShopChestGuard.locked(level, pos, current.state())) cir.setReturnValue(false);
    }
}
