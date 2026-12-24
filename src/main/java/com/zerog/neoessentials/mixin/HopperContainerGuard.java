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
 * Closes the vanilla way a hopper reaches a shop's storage block. On Minecraft 26.1 a hopper first
 * looks for the block's vanilla container (a chest, a barrel, or a mod's block that is a vanilla
 * container) and moves items straight in and out of it; only when there is none does NeoForge let
 * it ask for the block's item handler. This makes that vanilla look-up find no container at a
 * protected shop's storage, so the hopper asks for the item handler instead, which
 * {@link ShopChestGuard} answers (stock-only, or the real handler for a linked side). Droppers and
 * other mods that use vanilla's look-up are kept out the same way.
 *
 * <p>26.1 port note: on 1.21.1 the order is the other way round (item handler first, vanilla
 * container second); the method and its arguments are the same, and so is the result.
 */
@Mixin(HopperBlockEntity.class)
public abstract class HopperContainerGuard {
    @Inject(method = "getBlockContainer", at = @At("HEAD"), cancellable = true)
    private static void neoessentials$guardShopStorage(Level level, BlockPos pos, BlockState state, CallbackInfoReturnable<Container> cir) {
        if (ShopChestGuard.locked(level, pos, state)) cir.setReturnValue(null);
    }
}
