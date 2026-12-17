package io.github.ttxstm.tandem.neomixin;

import io.github.ttxstm.tandem.NeoClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MultiPlayerGameMode.class, remap = false)
abstract class MiningMixin {
    @Unique private boolean tandem$ore;

    @Inject(method = "destroyBlock", at = @At("HEAD"), remap = false)
    private void tandem$before(BlockPos pos, CallbackInfoReturnable<Boolean> ci) {
        var level = Minecraft.getInstance().level;
        tandem$ore = level != null && BuiltInRegistries.BLOCK.getKey(
                level.getBlockState(pos).getBlock()).getPath().endsWith("_ore");
    }

    @Inject(method = "destroyBlock", at = @At("RETURN"), remap = false)
    private void tandem$after(BlockPos pos, CallbackInfoReturnable<Boolean> ci) {
        if (ci.getReturnValueZ()) NeoClient.mined(tandem$ore);
    }
}
