package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.Routes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.AmphibiousNodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.SwimNodeEvaluator;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(PathNavigation.class)
abstract class ChronosNavigator implements Routes.Navigator {
    @Shadow @Final protected Mob mob;
    @Shadow @Final protected Level level;
    @Shadow protected Path path;
    @Shadow protected int tick;
    @Shadow protected int lastStuckCheck;
    @Shadow protected Vec3 lastStuckCheckPos;
    @Shadow private BlockPos targetPos;
    @Shadow private int reachRange;
    @Shadow private float maxVisitedNodesMultiplier;
    @Shadow @Final private PathFinder pathFinder;
    @Shadow protected abstract void trimPath();
    @Shadow protected abstract Vec3 getTempMobPos();
    @Shadow private void resetStuckTimeout() { throw new AssertionError(); }
    @Unique private Routes.Desk auramchronos$desk;

    @Override public Routes.Desk auramchronos$desk() {
        if (auramchronos$desk == null) auramchronos$desk = new Routes.Desk();
        return auramchronos$desk;
    }
    @Override public Path auramchronos$path() { return path; }
    @Override public PathFinder auramchronos$finder() { return pathFinder; }
    @Override public float auramchronos$depth() { return maxVisitedNodesMultiplier; }
    @Override public BlockPos auramchronos$target() { return targetPos; }
    @Override public void auramchronos$target(BlockPos target, int reach) {
        targetPos = target;
        reachRange = reach;
        resetStuckTimeout();
    }
    @Override public void auramchronos$resume() {
        trimPath();
        lastStuckCheck = tick;
        lastStuckCheckPos = getTempMobPos();
        resetStuckTimeout();
    }

    // Every check and event that can veto a search has run by now. Only the search itself is left.
    @Inject(method = "createPath(Ljava/util/Set;IZIF)Lnet/minecraft/world/level/pathfinder/Path;", cancellable = true, at = @At(value = "NEW",
            target = "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/PathNavigationRegion;"))
    private void auramchronos$ask(Set<BlockPos> targets, int padding, boolean above, int reach, float range, CallbackInfoReturnable<Path> info) {
        if (!MachineEngine.INSTALLED) return;
        var route = Routes.ask((PathNavigation) (Object) this, mob, targets, padding, above, reach, range);
        if (route == null) return;
        level.getProfiler().pop();
        auramchronos$target(route.getTarget(), reach);
        info.setReturnValue(route);
    }
}

@Mixin(PathFinder.class)
abstract class ChronosFinder implements Routes.Finder {
    @Shadow @Final private int maxVisitedNodes;
    @Override public int auramchronos$limit() { return maxVisitedNodes; }
}

@Mixin(SwimNodeEvaluator.class)
abstract class ChronosBreacher implements Routes.Breacher {
    @Shadow @Final private boolean allowBreaching;
    @Override public boolean auramchronos$breaches() { return allowBreaching; }
}

@Mixin(AmphibiousNodeEvaluator.class)
abstract class ChronosWader implements Routes.Wader {
    @Shadow @Final private boolean prefersShallowSwimming;
    @Override public boolean auramchronos$shallow() { return prefersShallowSwimming; }
}
