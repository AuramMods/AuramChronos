package art.arcane.auramchronos.mixin.compat;

import art.arcane.auramchronos.Roads;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.StreamTagVisitor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.ChunkScanAccess;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import net.oxcodsnet.roadarchitect.handlers.PipelineRunner;
import net.oxcodsnet.roadarchitect.storage.EdgeStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@Pseudo
@Mixin(targets = "net.oxcodsnet.roadarchitect.handlers.PipelineRunner", remap = false)
abstract class ChronosRoads {
    @WrapMethod(method = "runPipeline")
    private static void auramchronos$round(ServerLevel world, BlockPos center, PipelineRunner.PipelineMode mode, Operation<Void> original) {
        Roads.round(world, mode == PipelineRunner.PipelineMode.INIT, () -> original.call(world, center, mode));
    }
}

@Pseudo
@Mixin(targets = "net.oxcodsnet.roadarchitect.handlers.PathFinderManager", remap = false)
abstract class ChronosRoadSearch {
    @WrapMethod(method = "computePaths(Lnet/minecraft/server/level/ServerLevel;II)V")
    private static void auramchronos$search(ServerLevel world, int zone, int steps, Operation<Void> original) {
        Roads.search(world, () -> original.call(world, zone, steps));
    }

    @WrapOperation(method = "computePaths(Lnet/minecraft/server/level/ServerLevel;II)V", at = @At(value = "INVOKE",
            target = "Lnet/oxcodsnet/roadarchitect/storage/EdgeStorage;allWithStatus()Ljava/util/Map;"))
    private static Map<String, EdgeStorage.Status> auramchronos$edges(EdgeStorage edges, Operation<Map<String, EdgeStorage.Status>> original, @Local(argsOnly = true) ServerLevel world) {
        return Roads.finishing(world) ? Map.of() : original.call(edges);
    }

    // Right before the section that waits. Nothing is open yet, so leaving here skips only the wait and what follows it.
    @Inject(method = "computePaths(Lnet/minecraft/server/level/ServerLevel;II)V", cancellable = true, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/oxcodsnet/roadarchitect/util/profiler/PipelineProfiler;openSection(Ljava/lang/String;)Lnet/oxcodsnet/roadarchitect/util/profiler/PipelineProfiler$Section;"))
    private static void auramchronos$leave(ServerLevel world, int zone, int steps, CallbackInfo info, @Local(ordinal = 0) List<?> paths) {
        if (Roads.leaves(world, paths)) info.cancel();
    }
}

@Pseudo
@Mixin(targets = "net.oxcodsnet.roadarchitect.util.StructureLocator", remap = false)
abstract class ChronosRoadScan {
    @Inject(method = "resolveCandidatesOnMainThread", at = @At("HEAD"))
    private static void auramchronos$look(CallbackInfoReturnable<List<?>> info, @Local(argsOnly = true) ServerLevel world, @Local(argsOnly = true) List<?> spots) {
        Roads.look(world, spots);
    }
}

@Pseudo
@Mixin(targets = "net.oxcodsnet.roadarchitect.util.StructureLocator$Candidate", remap = false)
abstract class ChronosRoadSpot implements Roads.Spot {
    @Shadow @Final private ChunkPos pos;
    @Override public ChunkPos auramchronos$pos() { return pos; }
}

@Mixin(StructureCheck.class)
abstract class ChronosSavedStarts {
    @WrapOperation(method = "tryLoadFromStorage", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/storage/ChunkScanAccess;scanChunk(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/nbt/StreamTagVisitor;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Void> auramchronos$read(ChunkScanAccess disk, ChunkPos pos, StreamTagVisitor reader, Operation<CompletableFuture<Void>> original) {
        var saved = Roads.saved(pos, reader);
        return saved != null ? saved : original.call(disk, pos, reader);
    }
}
