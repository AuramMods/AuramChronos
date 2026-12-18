package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.smoke.mixin.ChronosRetryAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.pathfinder.Path;
import org.apache.commons.lang3.mutable.MutableLong;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

public final class SearchDemand {
    public static final boolean DEADLINES = Boolean.getBoolean("lab.poiDeadlines");
    private static final int MAX_CANDIDATES = 512;
    private record Scan(Long2ObjectMap<?> retries, List<BlockPos> positions) {}
    private static final ThreadLocal<Scan> SCAN = new ThreadLocal<>();
    private record Notice(int source, int due, long captured, List<Long> targets) {}
    private record Use(int notice, int search) {}
    private static final class Deadlines {
        final List<Notice> notices = new ArrayList<>();
        final List<Use> uses = new ArrayList<>();
        final transient Map<Long2ObjectMap<?>, Integer> pending = new IdentityHashMap<>();
        int scans, overflow;
    }

    private final Deadlines deadlines = DEADLINES ? new Deadlines() : null;

    public static void visit(Long2ObjectMap<?> retries, BlockPos position) {
        var scan = SCAN.get();
        if (scan != null && scan.retries == retries && scan.positions.size() <= MAX_CANDIDATES)
            scan.positions.add(position.immutable());
    }

    public boolean scan(Mob mob, Long2ObjectMap<?> retries, MutableLong next, long time, BooleanSupplier original) {
        if (SCAN.get() != null) return original.getAsBoolean();
        var scan = new Scan(retries, new ArrayList<>());
        int index = searches.size();
        SCAN.set(scan);
        try {
            if (!original.getAsBoolean()) return false;
        } finally {
            SCAN.remove();
        }
        deadlines.scans++;
        Integer previous = deadlines.pending.remove(retries);
        if (searches.size() != index + 1) return true;
        var search = searches.get(index);
        if (search.subject != mob.getId()) return true;
        if (previous != null) deadlines.uses.add(new Use(previous, index));
        if (!search.outcome.equals("partial") || search.targets.size() != 5) return true;
        if (scan.positions.size() > MAX_CANDIDATES) {
            deadlines.overflow++;
            return true;
        }
        long due = next.longValue();
        if (due <= time || due - time > 40) return true;
        var origin = BlockPos.of(search.origin);
        var targets = scan.positions.stream().filter(position -> {
            var retry = (ChronosRetryAccess) retries.get(position.asLong());
            return retry == null || !retry.chronosSmoke$valid(due) || retry.chronosSmoke$due(due);
        }).sorted(Comparator.comparingDouble(origin::distSqr)).limit(5).map(BlockPos::asLong).toList();
        if (targets.size() == 5) {
            deadlines.pending.put(retries, deadlines.notices.size());
            deadlines.notices.add(new Notice(index, tick + (int) (due - time), System.nanoTime(), targets));
        }
        return true;
    }

    private record Signal(long origin, Long walk, Long navigation, int revision, long captured) {
        static Signal read(Villager mob, int revision) {
            var target = mob.getBrain().getMemory(MemoryModuleType.WALK_TARGET)
                    .map(memory -> memory.getTarget()).filter(tracker -> tracker.getClass() == BlockPosTracker.class)
                    .map(tracker -> tracker.currentBlockPosition().asLong()).orElse(null);
            BlockPos navigation = mob.getNavigation().getTargetPos();
            return new Signal(mob.blockPosition().asLong(), target, navigation == null ? null : navigation.asLong(), revision, System.nanoTime());
        }
    }

    private record Search(int tick, int revision, int subject, long origin, List<Long> targets, float range, int tolerance,
                          float multiplier, int limit, boolean ground, boolean onGround, long started,
                          long elapsed, long cpu, String outcome, List<Long> nodes, Signal previous, Signal current) {}

    private final transient Map<Mob, Signal> previous = new IdentityHashMap<>(), current = new IdentityHashMap<>();
    private final List<Search> searches = new ArrayList<>();
    private int endSignals, startSignals;
    private transient int tick, revision;
    private transient boolean active;

    void begin(int tick) { this.tick = tick; }
    void edit() { revision++; }

    void start(Set<Villager> villagers) {
        for (var mob : villagers) {
            var signal = Signal.read(mob, revision);
            current.put(mob, signal);
            if (signal.walk != null) startSignals++;
        }
    }

    void end(Set<Villager> villagers) {
        current.clear();
        previous.clear();
        for (var mob : villagers) {
            var signal = Signal.read(mob, revision);
            previous.put(mob, signal);
            if (signal.walk != null) endSignals++;
        }
    }

    public boolean enter() {
        if (active) return false;
        active = true;
        return true;
    }

    public void leave() { active = false; }

    public void record(Mob mob, long origin, List<Long> targets, float range, int tolerance, float multiplier,
                       int limit, boolean ground, boolean onGround, long started, long elapsed, long cpu, Path path) {
        var nodes = new ArrayList<Long>();
        if (path != null) for (int index = 0; index < path.getNodeCount(); index++) nodes.add(path.getNodePos(index).asLong());
        searches.add(new Search(tick, revision, mob.getId(), origin, targets, range, tolerance, multiplier, limit, ground, onGround,
                started, elapsed, cpu, path == null ? "missing" : path.canReach() ? "reached" : "partial", nodes,
                previous.get(mob), current.get(mob)));
    }
}
