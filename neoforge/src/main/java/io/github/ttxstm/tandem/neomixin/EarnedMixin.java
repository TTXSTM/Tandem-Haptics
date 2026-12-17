package io.github.ttxstm.tandem.neomixin;

import io.github.ttxstm.tandem.EarnedState;
import io.github.ttxstm.tandem.NeoClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientPacketListener.class, remap = false)
abstract class EarnedMixin {
    @Unique private final EarnedState tandem$earned = new EarnedState();

    @Inject(method = "handleSetExperience", at = @At("TAIL"), remap = false)
    private void tandem$experience(ClientboundSetExperiencePacket packet, CallbackInfo ci) {
        var client = Minecraft.getInstance();
        if (client.getConnection() != (Object) this) return;
        var player = client.player;
        if (player != null && tandem$earned.experience(player, player.totalExperience,
                player.experienceLevel, player.experienceProgress)) NeoClient.earned(true);
    }

    @Inject(method = "handleUpdateAdvancementsPacket", at = @At("TAIL"), remap = false)
    private void tandem$advancements(ClientboundUpdateAdvancementsPacket packet, CallbackInfo ci) {
        var handler = (ClientPacketListener) (Object) this;
        if (Minecraft.getInstance().getConnection() != handler) return;
        boolean snapshot = packet.shouldReset();
        tandem$earned.beginUpdate(snapshot, packet.getRemoved());
        boolean earned = false;
        for (var update : packet.getProgress().entrySet()) {
            var id = update.getKey();
            if (id.getPath().startsWith("recipes/")) continue;
            var holder = handler.getAdvancements().get(id);
            if (holder == null || holder.value().display().isEmpty()) continue;
            if (tandem$earned.completion(id.toString(), update.getValue().isDone())) earned = true;
        }
        if (earned && !snapshot) NeoClient.earned(false);
    }
}
