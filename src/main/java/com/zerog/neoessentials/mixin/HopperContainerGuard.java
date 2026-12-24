package com.zerog.neoessentials.mixin;

import com.zerog.neoessentials.shop.ShopChestGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hides the vanilla container of a shop's storage block from hoppers. A vanilla hopper on 26.x
 * tries the vanilla container first and the item handler only when the block has no container.
 * This makes that vanilla look-up find no container at a protected shop's storage, so the hopper
 * goes on to the item handler and gets {@link ShopChestGuard}'s stock-only view (or, for a linked
 * hopper, the real one). Hopper minecarts, droppers and other mods that use vanilla's look-up are
 * sent the same way.
 */
@Mixin(HopperBlockEntity.class)
public abstract class HopperContainerGuard {
    @Inject(method = "getBlockContainer", at = @At("HEAD"), cancellable = true)
    private static void neoessentials$guardShopStorage(Level level, BlockPos pos, BlockState state, CallbackInfoReturnable<Container> cir) {
        if (ShopChestGuard.locked(level, pos, state)) cir.setReturnValue(null);
    }
}
