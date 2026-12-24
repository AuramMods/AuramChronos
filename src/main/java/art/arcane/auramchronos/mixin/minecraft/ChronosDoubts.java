package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Routes;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.LongJumpToRandomPos;
import net.minecraft.world.entity.ai.behavior.YieldJobSite;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

/** Decisions that ask whether something can be reached. While a worker is looking, the honest answer is "not known yet". */
@Mixin(TargetGoal.class)
abstract class ChronosDoubts {
    @Shadow private int reachCacheTime;
    @Unique private boolean auramchronos$unknown;

    @ModifyExpressionValue(method = "canReach", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/navigation/PathNavigation;createPath(Lnet/minecraft/world/entity/Entity;I)Lnet/minecraft/world/level/pathfinder/Path;"))
    private Path auramchronos$look(Path path) {
        auramchronos$unknown = Routes.pending(path);
        return auramchronos$unknown ? null : path;
    }

    @WrapOperation(method = "canAttack(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/goal/target/TargetGoal;canReach(Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private boolean auramchronos$again(TargetGoal goal, LivingEntity target, Operation<Boolean> original) {
        boolean reach = original.call(goal, target);
        // Ask again next time instead of remembering a guess.
        if (auramchronos$unknown) reachCacheTime = 0;
        return reach;
    }
}

@Mixin(YieldJobSite.class)
abstract class ChronosJobDoubt {
    @ModifyExpressionValue(method = "canReachPos", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/navigation/PathNavigation;createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;"))
    private static Path auramchronos$look(Path path) { return Routes.pending(path) ? null : path; }
}

/** A jumper only leaps where it cannot walk. It keeps the spot it picked and decides once the route is known. */
@Mixin(LongJumpToRandomPos.class)
abstract class ChronosJumpDoubt {
    @Unique private LongJumpToRandomPos.PossibleJump auramchronos$held;

    @WrapOperation(method = "pickCandidate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/behavior/LongJumpToRandomPos;getJumpCandidate(Lnet/minecraft/server/level/ServerLevel;)Ljava/util/Optional;"))
    private Optional<LongJumpToRandomPos.PossibleJump> auramchronos$candidate(LongJumpToRandomPos<?> jump, ServerLevel world,
                                                                             Operation<Optional<LongJumpToRandomPos.PossibleJump>> original) {
        var held = auramchronos$held;
        auramchronos$held = null;
        return held != null ? Optional.of(held) : original.call(jump, world);
    }

    @Inject(method = "pickCandidate", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/pathfinder/Path;canReach()Z"))
    private void auramchronos$wait(CallbackInfo info, @Local Path path, @Local LongJumpToRandomPos.PossibleJump candidate) {
        if (!Routes.pending(path)) return;
        auramchronos$held = candidate;
        info.cancel();
    }
}
