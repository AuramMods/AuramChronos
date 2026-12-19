package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.PoiRetryScan;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.apache.commons.lang3.mutable.MutableLong;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

public final class SearchDemand {
    public static final boolean DEADLINES = Boolean.getBoolean("lab.poiDeadlines");
    private record Notice(int source, int due, long captured, List<Long> targets) {}
    private record Use(int notice, int search) {}
    private static final class Deadlines {
        final List<Notice> notices = new ArrayList<>();
        final List<Use> uses = new ArrayList<>();
        final transient Map<Long2ObjectMap<?>, Integer> pending = new IdentityHashMap<>();
        int scans, overflow;
    }

    private final Deadlines deadlines = DEADLINES ? new Deadlines() : null;

    public boolean scan(Mob mob, Long2ObjectMap<?> retries, MutableLong next, long time, BooleanSupplier original) {
        var scan = PoiRetryScan.observe(retries);
        if (scan == null) return original.getAsBoolean();
        int index = searches.size();
        if (!scan.run(original)) return false;
        deadlines.scans++;
        Integer previous = deadlines.pending.remove(retries);
        if (searches.size() != index + 1) return true;
        var search = searches.get(index);
        if (search.subject != mob.getId()) return true;
        if (previous != null) deadlines.uses.add(new Use(previous, index));
        if (!search.outcome.equals("partial") || search.targets.size() != 5) return true;
        if (scan.overflow()) {
            deadlines.overflow++;
            return true;
        }
        long due = next.longValue();
        if (due <= time || due - time > 40) return true;
        var origin = BlockPos.of(search.origin);
        var targets = scan.forecast(origin, due).stream().map(BlockPos::asLong).toList();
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
                          long elapsed, long cpu, String outcome, List<Long> nodes, Signal previous, Signal current,
                          FloorProbe floor) {}

    private final transient Map<Mob, Signal> previous = new IdentityHashMap<>(), current = new IdentityHashMap<>();
    private final List<Search> searches = new ArrayList<>();
    private int endSignals, startSignals;
    private transient int tick, revision;
    private transient NodeEvaluator active;
    private transient FloorProbe floor;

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

    public boolean enter(NodeEvaluator evaluator, int targets) {
        if (active != null) return false;
        active = evaluator;
        if (FloorProbe.ENABLED && targets == 5 && evaluator.getClass() == WalkNodeEvaluator.class)
            floor = new FloorProbe();
        return true;
    }

    public FloorProbe floor(NodeEvaluator evaluator) { return evaluator == active ? floor : null; }

    public void leave() {
        active = null;
        floor = null;
    }

    public void record(Mob mob, long origin, List<Long> targets, float range, int tolerance, float multiplier,
                       int limit, boolean ground, boolean onGround, long started, long elapsed, long cpu, Path path) {
        var nodes = new ArrayList<Long>();
        if (path != null) for (int index = 0; index < path.getNodeCount(); index++) nodes.add(path.getNodePos(index).asLong());
        searches.add(new Search(tick, revision, mob.getId(), origin, targets, range, tolerance, multiplier, limit, ground, onGround,
                started, elapsed, cpu, path == null ? "missing" : path.canReach() ? "reached" : "partial", nodes,
                previous.get(mob), current.get(mob), floor));
    }
}
