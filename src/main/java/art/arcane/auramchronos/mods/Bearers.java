package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Who in a world has something rare, such as one effect or one piece of gear, listed once a turn when somebody first
 * asks. For mods where every mob checks everyone around it for that, every turn. Whoever gets it later in the same turn
 * is on the next turn's list.
 */
public final class Bearers {
    private static final Map<ServerLevel, Map<Object, Bearers>> WORLDS = new IdentityHashMap<>();
    static { Patch.whenStopped(WORLDS::clear); }
    private final Predicate<LivingEntity> has;
    private int turn = Integer.MIN_VALUE;
    private List<LivingEntity> found = List.of();

    private Bearers(Predicate<LivingEntity> has) { this.has = has; }

    /** The mark is any object that stands for what is asked, always the same one. */
    public static Bearers of(ServerLevel world, Object mark, Predicate<LivingEntity> has) {
        var bearers = WORLDS.computeIfAbsent(world, ignored -> new IdentityHashMap<>()).computeIfAbsent(mark, ignored -> new Bearers(has));
        int now = world.getServer().getTickCount();
        if (bearers.turn != now) {
            bearers.turn = now;
            bearers.list(world);
        }
        return bearers;
    }

    /** Lists them again, for a check that wants to know whether an answer was only a turn old. */
    void list(ServerLevel world) {
        List<LivingEntity> now = List.of();
        for (var entity : world.getAllEntities()) if (entity instanceof LivingEntity living && has.test(living)) {
            if (now.isEmpty()) now = new ArrayList<>(2);
            now.add(living);
        }
        found = now;
    }

    public boolean nobody(Entity asker, double range) {
        for (var bearer : found) if (bearer != asker && bearer.distanceToSqr(asker) <= range * range) return false;
        return true;
    }
}
