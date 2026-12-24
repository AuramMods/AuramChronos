package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.Perception;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import net.minecraft.world.entity.ai.sensing.NearestItemSensor;
import net.minecraft.world.entity.ai.sensing.NearestLivingEntitySensor;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Predicate;

@Mixin(NearestAttackableTargetGoal.class)
abstract class ChronosSight extends TargetGoal {
    @Shadow protected LivingEntity target;
    @Shadow protected TargetingConditions targetConditions;
    @Shadow protected abstract void findTarget();
    @Unique private final Perception.Watcher auramchronos$watcher = new Perception.Watcher();

    private ChronosSight(Mob mob, boolean sees) { super(mob, sees); }

    // The goal already rolled for this look. When the answer is in, it uses it without rolling again.
    @WrapMethod(method = "canUse")
    private boolean auramchronos$use(Operation<Boolean> original) {
        if (auramchronos$watcher.pending()) return false;
        if (!(mob.level() instanceof ServerLevel world) || !auramchronos$watcher.ready(world.getServer().getTickCount())) return original.call();
        findTarget();
        return target != null;
    }

    @WrapOperation(method = "findTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private <T extends LivingEntity> List<T> auramchronos$look(Level level, Class<T> type, AABB area, Predicate<? super T> filter, Operation<List<T>> original) {
        if (!MachineEngine.INSTALLED || !(level instanceof ServerLevel world)) return original.call(level, type, area, filter);
        if (auramchronos$watcher.ready(world.getServer().getTickCount())) {
            // Already nearest first, so the first one that passes is the one the game would pick.
            var nearest = auramchronos$watcher.nearest(world, mob, type, candidate -> targetConditions.test(mob, candidate));
            return nearest == null ? List.of() : List.of(nearest);
        }
        var found = Perception.look(world, auramchronos$watcher, mob, type, area, mob.getX(), mob.getEyeY(), mob.getZ(), null);
        return found == null ? original.call(level, type, area, filter) : found;
    }
}

@Mixin(NearestLivingEntitySensor.class)
abstract class ChronosCrowdSense {
    @Shadow protected abstract void doTick(ServerLevel world, LivingEntity observer);
    @Shadow protected abstract int radiusXZ();
    @Shadow protected abstract int radiusY();
    @Unique private final Perception.Watcher auramchronos$watcher = new Perception.Watcher();
    @Unique private List<LivingEntity> auramchronos$found;

    @WrapMethod(method = "doTick")
    private void auramchronos$sense(ServerLevel world, LivingEntity observer, Operation<Void> original) {
        if (MachineEngine.INSTALLED) {
            var area = observer.getBoundingBox().inflate(radiusXZ(), radiusY(), radiusXZ());
            boolean ready = auramchronos$watcher.ready(world.getServer().getTickCount());
            var found = Perception.look(world, auramchronos$watcher, observer, LivingEntity.class, area, observer.getX(), observer.getY(), observer.getZ(),
                    // The answer completes this same look, including whatever a subclass adds to it.
                    level -> { if (observer.isAlive()) doTick(level, observer); });
            // The memories keep their last contents until the answer is in.
            if (found != null && !ready) return;
            auramchronos$found = found;
        }
        try {
            original.call(world, observer);
        } finally {
            auramchronos$found = null;
        }
    }

    @WrapOperation(method = "doTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private List<LivingEntity> auramchronos$list(ServerLevel world, Class<LivingEntity> type, AABB area, Predicate<? super LivingEntity> filter,
                                                 Operation<List<LivingEntity>> original) {
        var found = auramchronos$found;
        if (found == null) return original.call(world, type, area, filter);
        found.removeIf(candidate -> !filter.test(candidate));
        return found;
    }
}

@Mixin(NearestItemSensor.class)
abstract class ChronosItemSense {
    @Shadow protected abstract void doTick(ServerLevel world, Mob observer);
    @Unique private final Perception.Watcher auramchronos$watcher = new Perception.Watcher();
    @Unique private List<ItemEntity> auramchronos$found;

    @WrapMethod(method = "doTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;)V")
    private void auramchronos$sense(ServerLevel world, Mob observer, Operation<Void> original) {
        if (MachineEngine.INSTALLED) {
            boolean ready = auramchronos$watcher.ready(world.getServer().getTickCount());
            var found = Perception.look(world, auramchronos$watcher, observer, ItemEntity.class, observer.getBoundingBox().inflate(32, 16, 32),
                    observer.getX(), observer.getY(), observer.getZ(), level -> { if (observer.isAlive()) doTick(level, observer); });
            if (found != null && !ready) return;
            auramchronos$found = found;
        }
        try {
            original.call(world, observer);
        } finally {
            auramchronos$found = null;
        }
    }

    @WrapOperation(method = "doTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private List<ItemEntity> auramchronos$list(ServerLevel world, Class<ItemEntity> type, AABB area, Predicate<? super ItemEntity> filter,
                                               Operation<List<ItemEntity>> original) {
        return auramchronos$found != null ? auramchronos$found : original.call(world, type, area, filter);
    }
}

/** A mob confirms its target ten times a second, and each time other mods may search everything around it. */
@Mixin(TargetGoal.class)
abstract class ChronosTargets implements Perception.Seeker {
    @Shadow @Final protected Mob mob;
    @Unique private final Perception.Scout auramchronos$scout = new Perception.Scout(true), auramchronos$reminder = new Perception.Scout(false);
    @Unique private int auramchronos$told;
    @Override public Perception.Scout auramchronos$scout() { return auramchronos$scout; }
    @Override public Mob auramchronos$seeker() { return mob; }

    @WrapOperation(method = "canContinueToUse", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"))
    private void auramchronos$confirm(Mob mob, LivingEntity target, Operation<Void> original) {
        if (!MachineEngine.INSTALLED || mob.getTarget() != target || !(mob.level() instanceof ServerLevel world)) {
            original.call(mob, target);
            return;
        }
        if (Perception.told(world, auramchronos$told)) return;
        auramchronos$told = world.getServer().getTickCount();
        Perception.seek(auramchronos$reminder, mob, () -> original.call(mob, target));
    }
}

@Mixin(AvoidEntityGoal.class)
abstract class ChronosFears implements Perception.Seeker {
    @Shadow @Final protected PathfinderMob mob;
    @Unique private final Perception.Scout auramchronos$scout = new Perception.Scout(true);
    @Override public Perception.Scout auramchronos$scout() { return auramchronos$scout; }
    @Override public Mob auramchronos$seeker() { return mob; }
}

/** Goals from any mod that look for someone to chase or avoid start here. */
@Mixin(WrappedGoal.class)
abstract class ChronosGoals {
    @Shadow @Final private Goal goal;

    @WrapMethod(method = "canUse")
    private boolean auramchronos$seek(Operation<Boolean> original) {
        if (!MachineEngine.INSTALLED || !(goal instanceof Perception.Seeker seeker) || seeker.auramchronos$seeker() == null) return original.call();
        boolean[] use = new boolean[1];
        Perception.seek(seeker.auramchronos$scout(), seeker.auramchronos$seeker(), () -> use[0] = original.call());
        return use[0];
    }
}

@Mixin(Level.class)
abstract class ChronosCrowds {
    @WrapMethod(method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;")
    private <T extends Entity> List<T> auramchronos$survey(EntityTypeTest<Entity, T> type, AABB area, Predicate<? super T> filter, Operation<List<T>> original) {
        if (MachineEngine.INSTALLED && (Object) this instanceof ServerLevel world && world.getServer().isSameThread()) {
            var found = Perception.survey(world, type.getBaseClass(), type::tryCast, area, filter);
            if (found != null) return found;
        }
        return original.call(type, area, filter);
    }
}
