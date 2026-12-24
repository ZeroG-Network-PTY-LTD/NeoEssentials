package com.zerog.neoessentials.mixin;

import com.zerog.neoessentials.shop.ShopChestGuard;
import net.minecraft.world.entity.ai.behavior.TransportItemsBetweenContainers;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The second half of {@link CopperGolemTargetGuard}. A copper golem keeps the container it picked
 * and checks every tick, before it walks on or touches the items, that the block there has not
 * changed. If a sign shop was made on that block in the meantime, this answers that it has
 * changed, so the golem drops the target and looks for another one, which can't be the shop's
 * storage any more.
 */
@Mixin(TransportItemsBetweenContainers.class)
public abstract class CopperGolemTransportGuard {
    @Inject(method = "targetHasNotChanged", at = @At("HEAD"), cancellable = true)
    private void neoessentials$dropShopStorage(Level level, TransportItemsBetweenContainers.TransportItemTarget target,
                                               CallbackInfoReturnable<Boolean> cir) {
        if (ShopChestGuard.locked(level, target.pos(), target.blockEntity().getBlockState())) cir.setReturnValue(false);
    }
}
