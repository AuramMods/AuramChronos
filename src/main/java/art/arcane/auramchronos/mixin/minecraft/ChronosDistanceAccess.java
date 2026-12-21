package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.ChunkReadiness;
import art.arcane.auramchronos.MachineEngine;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.TickingTracker;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DistanceManager.class)
public interface ChronosDistanceAccess {
    @Accessor("tickingTicketsTracker") TickingTracker auramchronos$tracker();
}

@Mixin(TickingTracker.class)
abstract class ChronosTickingTickets implements ChunkReadiness.Source {
    @Unique private final ChunkReadiness auramchronos$readiness = new ChunkReadiness();
    public ChunkReadiness auramchronos$readiness() { return auramchronos$readiness; }

    @Inject(method = "setLevel", at = @At("RETURN"))
    private void auramchronos$ticket(long chunk, int level, CallbackInfo info) {
        if (MachineEngine.INSTALLED) auramchronos$readiness.changed(chunk);
    }
}

@Mixin(ChunkMap.class)
abstract class ChronosChunkStatus {
    @Inject(method = "onFullChunkStatusChange", at = @At("RETURN"))
    private void auramchronos$status(ChunkPos pos, FullChunkStatus status, CallbackInfo info) {
        if (MachineEngine.INSTALLED) ChunkReadiness.of((ChunkMap) (Object) this).changed(pos.toLong());
    }
}
