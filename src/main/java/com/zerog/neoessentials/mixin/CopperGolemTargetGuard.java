package com.zerog.neoessentials.mixin;

import com.zerog.neoessentials.shop.ShopChestGuard;
import net.minecraft.world.entity.ai.behavior.TransportItemsBetweenContainers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps copper golems away from a shop's storage. On Minecraft 26.1 a copper golem
 * ({@link TransportItemsBetweenContainers}) carries items from copper chests to chests. It finds
 * them through {@code TransportItemTarget.tryCreatePossibleTarget} and then moves items straight in
 * and out of the vanilla container, without the hopper look-up ({@code HopperContainerGuard}) or the
 * item handler ({@link ShopChestGuard}). Without this, anyone could build a golem next to a shop
 * that is stocked from a copper chest and let it carry the owner's stock away, or let it fill a
 * shop's chest with other items.
 *
 * <p>This makes a protected shop's storage (either half of a double chest included) no target for
 * a golem, neither to take from nor to put into. The other overload, by position, calls this one.
 * {@link CopperGolemTransportGuard} drops a target a golem picked before the block became a shop's
 * storage. Neither exists on 1.21.x, which has no copper golems.
 */
@Mixin(TransportItemsBetweenContainers.TransportItemTarget.class)
public abstract class CopperGolemTargetGuard {
    @Inject(method = "tryCreatePossibleTarget(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/level/Level;)Lnet/minecraft/world/entity/ai/behavior/TransportItemsBetweenContainers$TransportItemTarget;",
        at = @At("HEAD"), cancellable = true)
    private static void neoessentials$skipShopStorage(BlockEntity blockEntity, Level level,
                                                      CallbackInfoReturnable<TransportItemsBetweenContainers.TransportItemTarget> cir) {
        if (ShopChestGuard.locked(level, blockEntity.getBlockPos(), blockEntity.getBlockState())) cir.setReturnValue(null);
    }
}
