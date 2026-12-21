package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class ChronosPlayerDemand {
    @Inject(method = "setHealth", at = @At("RETURN"))
    private void auramchronos$health(CallbackInfo info) {
        if (MachineEngine.INSTALLED && (Object) this instanceof ServerPlayer player && player.isAddedToWorld())
            MachineEngine.playerChanged(player, false);
    }
}

@Mixin(ServerPlayerGameMode.class)
abstract class ChronosPlayerMode {
    @Shadow @Final protected ServerPlayer player;
    @Inject(method = "setGameModeForPlayer", at = @At("RETURN"))
    private void auramchronos$mode(CallbackInfo info) {
        if (MachineEngine.INSTALLED && player.isAddedToWorld()) MachineEngine.playerChanged(player, false);
    }
}
