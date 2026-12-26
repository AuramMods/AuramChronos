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
 * Who in a world has something rare, such as one effect or one piece of gear, listed once a turn. For mods where every
 * mob checks everyone around it for that, every turn. Whoever gets it later in the same turn is on the next turn's list.
 *
 * <p>A list costs one look at everybody. It is only made after a turn in which enough mobs asked to pay for it.
 */
public final class Bearers {
    private static final Map<ServerLevel, Map<Object, Bearers>> WORLDS = new IdentityHashMap<>();
    static { Patch.whenStopped(WORLDS::clear); }
    static final int ENOUGH = 4;

    private final Predicate<LivingEntity> has;
    private int turn = Integer.MIN_VALUE, asked, askedBefore;
    private List<LivingEntity> found;

    Bearers(Predicate<LivingEntity> has) { this.has = has; }

    /** The mark is any object that stands for what is asked, always the same one. */
    static Bearers of(ServerLevel world, Object mark, Predicate<LivingEntity> has) {
        return WORLDS.computeIfAbsent(world, ignored -> new IdentityHashMap<>()).computeIfAbsent(mark, ignored -> new Bearers(has));
    }

    /** Whether it is certain that nobody in range has it. False when it is not, or when a list is not worth making. */
    boolean nobody(int now, Iterable<? extends Entity> everybody, Entity asker, double range) {
        if (turn != now) {
            askedBefore = turn == now - 1 ? asked : 0;
            turn = now;
            asked = 0;
            found = null;
        }
        asked++;
        if (askedBefore < ENOUGH) return false;
        if (found == null) list(everybody);
        for (var bearer : found) if (bearer != asker && bearer.distanceToSqr(asker) <= range * range) return false;
        return true;
    }

    /** Lists them now. A check uses it to see whether an answer was only a turn old. */
    void list(Iterable<? extends Entity> everybody) {
        found = List.of();
        for (var entity : everybody) if (entity instanceof LivingEntity living && has.test(living)) {
            if (found.isEmpty()) found = new ArrayList<>(2);
            found.add(living);
        }
    }
}
