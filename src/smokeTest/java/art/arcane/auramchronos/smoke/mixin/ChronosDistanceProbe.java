package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.DistanceDemand;
import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import net.minecraft.server.level.ChunkTracker;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.level.DistanceManager$FixedPlayerDistanceChunkTracker")
abstract class ChronosDistanceProbe extends ChunkTracker implements DistanceDemand.Source {
    @Shadow @Final protected int maxDistance;
    @Shadow @Final protected Long2ByteMap chunks;
    @Unique private DistanceDemand.Pending chronosSmoke$wave;

    protected ChronosDistanceProbe(int levels, int queue, int expected) { super(levels, queue, expected); }

    @Override public boolean chronosSmoke$playerRange() { return maxDistance == 32; }

    @Inject(method = "runAllUpdates", at = @At("HEAD"))
    private void chronosSmoke$before(CallbackInfo callback) {
        if (DistanceDemand.FLIGHT && maxDistance == 32) chronosSmoke$wave = DistanceDemand.start(this, chunks);
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void chronosSmoke$write(long chunk, int level, CallbackInfo callback) {
        if (DistanceDemand.ORDER && chronosSmoke$wave != null) chronosSmoke$wave.write(chunk, level);
    }

    @Inject(method = "runAllUpdates", at = @At("RETURN"))
    private void chronosSmoke$after(CallbackInfo callback) {
        if (chronosSmoke$wave != null) {
            chronosSmoke$wave.finish(this, chunks);
            chronosSmoke$wave = null;
        }
    }
}
