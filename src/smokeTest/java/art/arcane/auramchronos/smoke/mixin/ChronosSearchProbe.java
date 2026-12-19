package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosLab;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Set;

@Mixin(value = PathFinder.class, priority = 800)
abstract class ChronosSearchProbe {
    @Shadow @Final private int maxVisitedNodes;
    @Shadow @Final private NodeEvaluator nodeEvaluator;

    @WrapMethod(method = "findPath(Lnet/minecraft/world/level/PathNavigationRegion;Lnet/minecraft/world/entity/Mob;Ljava/util/Set;FIF)Lnet/minecraft/world/level/pathfinder/Path;")
    private Path chronosSmoke$search(PathNavigationRegion region, Mob mob, Set<BlockPos> targets, float range,
                                    int tolerance, float multiplier, Operation<Path> original) {
        var sample = ChronosLab.observer(mob);
        var demand = sample == null ? null : sample.searchDemand();
        if (demand == null || !demand.enter(nodeEvaluator, targets.size()))
            return original.call(region, mob, targets, range, tolerance, multiplier);
        try {
            long origin = mob.blockPosition().asLong();
            boolean onGround = mob.onGround();
            var goals = targets.stream().map(BlockPos::asLong).toList();
            long cpu = sample.clock();
            long start = System.nanoTime();
            Path path = original.call(region, mob, targets, range, tolerance, multiplier);
            demand.record(mob, origin, goals, range, tolerance, multiplier, maxVisitedNodes,
                    nodeEvaluator.getClass() == WalkNodeEvaluator.class, onGround, start, System.nanoTime() - start,
                    sample.clock() - cpu, path);
            return path;
        } finally {
            demand.leave();
        }
    }
}
