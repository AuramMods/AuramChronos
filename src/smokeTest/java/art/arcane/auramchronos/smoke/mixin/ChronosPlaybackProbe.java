package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(JukeboxBlockEntity.class)
abstract class ChronosPlaybackProbe {
    @Inject(method = "tick", at = @At("HEAD"))
    private void chronosSmoke$body(CallbackInfo info) { EngineReplay.visit((BlockEntity) (Object) this, true); }

    @Inject(method = "spawnMusicParticles", at = @At("HEAD"))
    private void chronosSmoke$pulse(CallbackInfo info) { EngineReplay.music((BlockEntity) (Object) this, true); }

    @Inject(method = "stopPlaying", at = @At("HEAD"))
    private void chronosSmoke$stop(CallbackInfo info) { EngineReplay.music((BlockEntity) (Object) this, false); }
}
