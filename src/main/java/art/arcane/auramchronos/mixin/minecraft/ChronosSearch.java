package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.NavigationCensus;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.Target;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.Set;

@Mixin(PathFinder.class)
abstract class ChronosSearch {
    @Shadow @Final private NodeEvaluator nodeEvaluator;
    @Shadow @Final private int maxVisitedNodes;

    @WrapOperation(method = "findPath(Lnet/minecraft/world/level/PathNavigationRegion;Lnet/minecraft/world/entity/Mob;Ljava/util/Set;FIF)Lnet/minecraft/world/level/pathfinder/Path;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/pathfinder/PathFinder;findPath(Lnet/minecraft/util/profiling/ProfilerFiller;Lnet/minecraft/world/level/pathfinder/Node;Ljava/util/Map;FIF)Lnet/minecraft/world/level/pathfinder/Path;"))
    private Path auramchronos$route(PathFinder finder, ProfilerFiller profiler, Node start, Map<Target, BlockPos> targets,
                                    float range, int tolerance, float multiplier, Operation<Path> original,
                                    @Local(argsOnly = true) PathNavigationRegion region, @Local(argsOnly = true) Mob mob) {
        var runtime = Chronos.current(mob.level(), Chronos.Site.ROUTES);
        if (runtime == null || nodeEvaluator.getClass() != WalkNodeEvaluator.class || finder.getClass() != PathFinder.class)
            return original.call(finder, profiler, start, targets, range, tolerance, multiplier);
        return runtime.routes().check(mob, region, start, targets, range, tolerance, multiplier, maxVisitedNodes,
                () -> original.call(finder, profiler, start, targets, range, tolerance, multiplier));
    }

    @WrapMethod(method = "findPath(Lnet/minecraft/world/level/PathNavigationRegion;Lnet/minecraft/world/entity/Mob;Ljava/util/Set;FIF)Lnet/minecraft/world/level/pathfinder/Path;")
    private Path auramchronos$search(PathNavigationRegion region, Mob mob, Set<BlockPos> targets, float range, int tolerance,
                              float multiplier, Operation<Path> original) {
        var request = NavigationCensus.active();
        if (request == null) return original.call(region, mob, targets, range, tolerance, multiplier);
        request.beginSearch(nodeEvaluator, region, mob);
        long start = System.nanoTime();
        try { return original.call(region, mob, targets, range, tolerance, multiplier); }
        finally { request.search(nodeEvaluator, System.nanoTime() - start); }
    }

    @Inject(method = "findPath(Lnet/minecraft/util/profiling/ProfilerFiller;Lnet/minecraft/world/level/pathfinder/Node;Ljava/util/Map;FIF)Lnet/minecraft/world/level/pathfinder/Path;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/pathfinder/BinaryHeap;pop()Lnet/minecraft/world/level/pathfinder/Node;"))
    private void auramchronos$visit(CallbackInfoReturnable<Path> callback) {
        var request = NavigationCensus.active();
        if (request != null) request.visit();
    }

    @WrapOperation(method = "findPath(Lnet/minecraft/util/profiling/ProfilerFiller;Lnet/minecraft/world/level/pathfinder/Node;Ljava/util/Map;FIF)Lnet/minecraft/world/level/pathfinder/Path;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/pathfinder/NodeEvaluator;getNeighbors([Lnet/minecraft/world/level/pathfinder/Node;Lnet/minecraft/world/level/pathfinder/Node;)I"))
    private int auramchronos$expand(NodeEvaluator evaluator, Node[] neighbors, Node node, Operation<Integer> original) {
        var request = NavigationCensus.active();
        if (request == null) return original.call(evaluator, neighbors, node);
        long start = System.nanoTime();
        try { return original.call(evaluator, neighbors, node); }
        finally { request.neighbors(System.nanoTime() - start); }
    }
}
