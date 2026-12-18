package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.DistanceDemand;
import net.minecraft.server.level.ChunkTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkTracker.class)
abstract class ChronosSourceProbe {
    @Inject(method = "update", at = @At("RETURN"))
    private void chronosSmoke$source(long chunk, int level, boolean adding, CallbackInfo callback) {
        if (DistanceDemand.FLIGHT && this instanceof DistanceDemand.Source source && source.chronosSmoke$playerRange())
            DistanceDemand.source((ChunkTracker) (Object) this, chunk, level, adding);
    }
}
