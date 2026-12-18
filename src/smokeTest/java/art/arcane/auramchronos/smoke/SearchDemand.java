package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.pathfinder.Path;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class SearchDemand {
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
