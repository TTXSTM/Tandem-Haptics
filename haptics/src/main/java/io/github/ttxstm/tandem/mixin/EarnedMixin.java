package io.github.ttxstm.tandem.mixin;

import io.github.ttxstm.tandem.EarnedState;
import io.github.ttxstm.tandem.Haptics;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.AdvancementUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ExperienceBarUpdateS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 1.21.4 Yarn and intermediary method names are paired explicitly for builds without an AP. */
@Mixin(ClientPlayNetworkHandler.class)
abstract class EarnedMixin {
    @Unique private final EarnedState tandem$earned = new EarnedState();

    // Both handlers reschedule on the game thread. Only that invocation reaches TAIL.
    @Inject(method = {"onExperienceBarUpdate", "method_11101"}, at = @At("TAIL"), remap = false)
    private void tandem$experience(ExperienceBarUpdateS2CPacket packet, CallbackInfo ci) {
        var client = MinecraftClient.getInstance();
        if (client.getNetworkHandler() != (Object) this) return;
        // Read vanilla's applied fields. The two integer getters on this packet have
        // misleading Yarn names in 1.21.4 (getExperienceLevel actually returns total XP).
        var player = client.player;
        if (player != null && tandem$earned.experience(player, player.totalExperience,
                player.experienceLevel, player.experienceProgress)) Haptics.vanilla(true);
    }

    @Inject(method = {"onAdvancements", "method_11130"}, at = @At("TAIL"), remap = false)
    private void tandem$advancements(AdvancementUpdateS2CPacket packet, CallbackInfo ci) {
        var handler = (ClientPlayNetworkHandler) (Object) this;
        if (MinecraftClient.getInstance().getNetworkHandler() != handler) return;
        var manager = handler.getAdvancementHandler();
        boolean snapshot = packet.shouldClearCurrent();
        tandem$earned.beginUpdate(snapshot, packet.getAdvancementIdsToRemove());
        boolean earned = false;
        // Vanilla has now initialized each progress record with its requirements. A newly
        // visible definition alone is not evidence that the player earned an advancement.
        for (var update : packet.getAdvancementsToProgress().entrySet()) {
            var id = update.getKey();
            if (id.getPath().startsWith("recipes/")) continue;
            var entry = manager.get(id);
            if (entry == null || entry.value().display().isEmpty()) continue;
            if (tandem$earned.completion(id.toString(), update.getValue().isDone())) earned = true;
        }
        if (earned && !snapshot) Haptics.vanilla(false);
    }
}
