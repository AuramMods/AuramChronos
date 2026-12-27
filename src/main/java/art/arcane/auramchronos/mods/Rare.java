package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

import java.util.function.Predicate;
import java.util.function.Supplier;

/** Answers a mob's search for someone rare with nobody when the turn's list has nobody near it. */
final class Rare {
    private Rare() {}

    /** The original answer, or null without asking when nobody within range has it. */
    static <Found extends LivingEntity> Found find(Patch patch, Mob mob, double range, Object mark, Predicate<LivingEntity> has, Supplier<Found> original) {
        return find(patch, mob, range, (asker, bearer, reach) -> bearer.distanceToSqr(asker) <= reach * reach, mark, has, original);
    }

    static <Found extends LivingEntity> Found find(Patch patch, Mob mob, double range, Bearers.Range within, Object mark,
                                                   Predicate<LivingEntity> has, Supplier<Found> original) {
        if (!patch.on() || !(mob.level() instanceof ServerLevel world) || !world.getServer().isSameThread()) return original.get();
        int now = world.getServer().getTickCount();
        var bearers = Bearers.of(patch, world, mark, has);
        if (!patch.checking()) return bearers.nobody(now, world.getAllEntities(), mob, range, within) ? null : original.get();
        long start = System.nanoTime();
        boolean nobody = bearers.nobody(now, world.getAllEntities(), mob, range, within);
        long middle = System.nanoTime();
        var found = original.get();
        patch.compare(middle - start, nobody ? System.nanoTime() - middle : 0);
        if (nobody && found != null) {
            bearers.list(world.getAllEntities());
            if (bearers.nobody(now, world.getAllEntities(), mob, range, within)) patch.wrong(() -> mob + " would have found " + found);
        }
        return found;
    }
}
