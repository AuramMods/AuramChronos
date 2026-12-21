package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.level.ServerLevel$EntityCallbacks")
abstract class ChronosTracking {
    @Inject(method = "onTrackingStart(Lnet/minecraft/world/entity/Entity;)V", at = @At("RETURN"))
    private void auramchronos$enter(Entity entity, CallbackInfo info) {
        MachineEngine.entered(entity);
        if (entity instanceof ServerPlayer player) MachineEngine.playerChanged(player, false);
    }

    @Inject(method = "onTrackingEnd(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"))
    private void auramchronos$leave(Entity entity, CallbackInfo info) {
        if (entity instanceof ServerPlayer player) MachineEngine.playerChanged(player, true);
        ((Inputs.PositionSource) entity).auramchronos$positionChanged();
    }
}
