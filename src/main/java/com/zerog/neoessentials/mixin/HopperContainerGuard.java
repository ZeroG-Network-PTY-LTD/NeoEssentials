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
 * Closes the second way a hopper reaches a shop's storage block. A hopper first asks for the
 * block's item handler, which {@link ShopChestGuard} locks. When that handler has no room, NeoForge
 * lets the hopper go on to vanilla's own code, which puts items straight into a vanilla container
 * (a chest, a barrel, or a mod's block that is a vanilla container). This makes that vanilla code
 * find no container at a protected shop's storage, so a hopper can't feed it either. Droppers and
 * other mods that use vanilla's look-up are kept out the same way.
 */
@Mixin(HopperBlockEntity.class)
public abstract class HopperContainerGuard {
    @Inject(method = "getBlockContainer", at = @At("HEAD"), cancellable = true)
    private static void neoessentials$guardShopStorage(Level level, BlockPos pos, BlockState state, CallbackInfoReturnable<Container> cir) {
        if (ShopChestGuard.locked(level, pos, state)) cir.setReturnValue(null);
    }
}
