package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.NavigationCensus;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WalkNodeEvaluator.class)
abstract class ChronosWalk {
    @Inject(method = "getCachedBlockType", at = @At("HEAD"))
    private void auramchronos$lookup(CallbackInfoReturnable<BlockPathTypes> callback) {
        var request = NavigationCensus.profiling();
        if (request != null) request.lookup();
    }

    @Inject(method = "getBlockPathType(Lnet/minecraft/world/level/BlockGetter;III)Lnet/minecraft/world/level/pathfinder/BlockPathTypes;", at = @At("HEAD"))
    private void auramchronos$cell(BlockGetter region, int east, int height, int south, CallbackInfoReturnable<BlockPathTypes> callback) {
        var request = NavigationCensus.profiling();
        if (request != null) request.cell(east, height, south);
    }

    @WrapMethod(method = "hasCollisions")
    private boolean auramchronos$collision(AABB box, Operation<Boolean> original) {
        var request = NavigationCensus.profiling();
        if (request == null) return original.call(box);
        long start = System.nanoTime();
        try { return original.call(box); }
        finally { request.collision(System.nanoTime() - start); }
    }

    @Inject(method = "getBlockPathType(Lnet/minecraft/world/level/BlockGetter;IIILnet/minecraft/world/entity/Mob;)Lnet/minecraft/world/level/pathfinder/BlockPathTypes;", at = @At("HEAD"))
    private void auramchronos$startType(CallbackInfoReturnable<BlockPathTypes> callback) {
        var request = NavigationCensus.profiling();
        if (request != null) request.beginType();
    }

    @Inject(method = "getBlockPathType(Lnet/minecraft/world/level/BlockGetter;IIILnet/minecraft/world/entity/Mob;)Lnet/minecraft/world/level/pathfinder/BlockPathTypes;", at = @At("RETURN"))
    private void auramchronos$endType(CallbackInfoReturnable<BlockPathTypes> callback) {
        var request = NavigationCensus.profiling();
        if (request != null) request.endType();
    }

    @Inject(method = "getFloorLevel(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)D", at = @At("HEAD"))
    private static void auramchronos$startFloor(CallbackInfoReturnable<Double> callback) {
        var request = NavigationCensus.profiling();
        if (request != null) request.beginFloor();
    }

    @Inject(method = "getFloorLevel(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)D", at = @At("RETURN"))
    private static void auramchronos$endFloor(CallbackInfoReturnable<Double> callback) {
        var request = NavigationCensus.profiling();
        if (request != null) request.endFloor();
    }

    @WrapOperation(method = "getBlockPathTypeStatic", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/pathfinder/WalkNodeEvaluator;checkNeighbourBlocks(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos$MutableBlockPos;Lnet/minecraft/world/level/pathfinder/BlockPathTypes;)Lnet/minecraft/world/level/pathfinder/BlockPathTypes;"))
    private static BlockPathTypes auramchronos$hazard(BlockGetter region, BlockPos.MutableBlockPos cursor, BlockPathTypes initial,
                                               Operation<BlockPathTypes> original) {
        var request = NavigationCensus.active();
        return request == null ? original.call(region, cursor, initial) : request.hazard(region, cursor, initial, original);
    }
}
