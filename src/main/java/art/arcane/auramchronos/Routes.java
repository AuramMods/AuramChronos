package art.arcane.auramchronos;

import art.arcane.auramchronos.api.PredictionLane;
import art.arcane.auramchronos.api.PredictionLane.Purpose;
import art.arcane.auramchronos.api.PredictionLane.Source;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.AmphibiousNodeEvaluator;
import net.minecraft.world.level.pathfinder.FlyNodeEvaluator;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.SwimNodeEvaluator;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Sends path searches to workers. Any mob that navigates the vanilla way takes part, whatever mod it comes from. */
public final class Routes {
    /** The private parts of a navigation that a finished search has to touch. */
    public interface Navigator {
        Desk auramchronos$desk();
        Path auramchronos$path();
        PathFinder auramchronos$finder();
        float auramchronos$depth();
        void auramchronos$target(BlockPos target, int reach);
        BlockPos auramchronos$target();
        void auramchronos$resume();
    }
    public interface Finder { int auramchronos$limit(); }
    public interface Breacher { boolean auramchronos$breaches(); }
    public interface Wader { boolean auramchronos$shallow(); }

    private static final Source NEAR = new Source("route", Purpose.PLAY), FAR = new Source("route-far", Purpose.LIVE);
    private static final int NEARBY = 64, REMEMBERED = 4, FRESH = 20, TRIES = 3, FAILURE_LIMIT = 3;
    private static final String SMOOTH = "net.tslat.smartbrainlib.api.core.navigation.SmoothGroundNavigation$1";

    private record Goal(Set<BlockPos> targets, int reach, boolean above, float range, float depth, int options) {}
    /** One answer, and the ground it was worked out on. Nobody gets to share it once that ground has changed. */
    private static final class Ask {
        final Goal goal;
        final DeferredPath path;
        final BlockPos from;
        final int tick;
        Terrain.Region ground;

        Ask(Goal goal, DeferredPath path, BlockPos from, int tick) {
            this.goal = goal;
            this.path = path;
            this.from = from;
            this.tick = tick;
        }
    }

    /** What one mob has asked lately. Callers that repeat a question get the answer to the first one. */
    public static final class Desk {
        private final List<Ask> recent = new ArrayList<>(REMEMBERED);
        /** Point-of-interest searches waiting for a route, by the behavior that asked. */
        public final Map<Object, Scout> scouts = new IdentityHashMap<>(2);
        /** The same behaviors, waiting to hear which places there are. */
        public final Map<Object, Places.Search> searches = new IdentityHashMap<>(2);
    }

    public record Scout(DeferredPath path, Set<?> places) {}

    private record Question(Terrain.Region region, Mob likeness, NodeEvaluator evaluator, int limit, Goal goal) {}
    private record Found(Path path) {}

    private final Chronos runtime;
    private final Terrain terrain = new Terrain();
    private final Map<ServerLevel, Likeness.Pool> pools = new IdentityHashMap<>();
    private final Map<String, Integer> kept = new TreeMap<>(), failures = new HashMap<>();
    private long asked, landed, stale, shared;

    Routes(Chronos runtime) { this.runtime = runtime; }

    Terrain terrain() { return terrain; }
    void sweep(int now) { terrain.sweep(now); }
    void close() {
        terrain.clear();
        pools.clear();
    }

    Map<String, Object> snapshot() {
        return Map.of("asked", asked, "landed", landed, "stale", stale, "shared", shared, "sections", terrain.copied(), "native", new TreeMap<>(kept));
    }

    Map<String, Integer> refusals() { return kept; }

    public static boolean pending(Path path) { return path instanceof DeferredPath deferred && deferred.pending(); }

    /** Returns the path a worker will fill in, or null to let the game search now. */
    public static DeferredPath ask(PathNavigation navigation, Mob mob, Set<BlockPos> targets, int padding, boolean above, int reach, float range) {
        if (!(mob.level() instanceof ServerLevel world) || !world.getServer().isSameThread()) return null;
        var runtime = Chronos.owner(world.getServer());
        return runtime == null || runtime.workers() == 0 || !MachineEngine.allows(world.getServer(), "route") ? null
                : runtime.routes().ask(world, navigation, mob, targets, padding, above, reach, range);
    }

    private DeferredPath ask(ServerLevel world, PathNavigation navigation, Mob mob, Set<BlockPos> targets, int padding, boolean above, int reach, float range) {
        var navigator = (Navigator) navigation;
        var evaluator = navigation.getNodeEvaluator();
        var refusal = refusal(world, mob, navigator.auramchronos$finder(), evaluator, (int) (range + padding));
        if (refusal != null) {
            kept.merge(refusal, 1, Integer::sum);
            return null;
        }
        int now = world.getServer().getTickCount();
        int options = (evaluator.canPassDoors() ? 1 : 0) | (evaluator.canOpenDoors() ? 2 : 0) | (evaluator.canFloat() ? 4 : 0) | (evaluator.canWalkOverFences() ? 8 : 0);
        var goal = new Goal(Set.copyOf(targets), reach, above, range, navigator.auramchronos$depth(), options);
        var desk = navigator.auramchronos$desk();
        desk.recent.removeIf(ask -> !ask.path.pending() && now - ask.tick > FRESH);
        for (var ask : desk.recent) {
            if (!ask.goal.equals(goal) || ask.ground != null && !ask.ground.fresh(world)) continue;
            // An answer someone already walks belongs to them. Its index has moved on.
            if (ask.path.pending() || navigator.auramchronos$path() != ask.path && ask.from.distManhattan(mob.blockPosition()) <= 1) {
                shared++;
                return ask.path;
            }
        }
        var path = new DeferredPath(placeholder(navigator.auramchronos$path(), mob), closest(goal.targets, mob.blockPosition()), PLACEMENTS.get(navigation.getClass()), () -> mob.tickCount);
        if (desk.recent.size() == REMEMBERED) desk.recent.remove(0);
        var asking = new Ask(goal, path, mob.blockPosition(), now);
        desk.recent.add(asking);
        asked++;
        var brain = mob.getBrain();
        var since = brain.checkMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE, net.minecraft.world.entity.ai.memory.MemoryStatus.VALUE_PRESENT)
                ? brain.getMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE).orElse(null) : null;
        send(world, navigation, mob, asking, path, (int) (range + padding), since == null ? world.getGameTime() : since, 1);
        return path;
    }

    private static List<Node> placeholder(Path current, Mob mob) {
        var nodes = new ArrayList<Node>();
        if (current != null && !current.isDone())
            for (int index = current.getNextNodeIndex(); index < current.getNodeCount(); index++) nodes.add(current.getNode(index));
        if (nodes.isEmpty()) nodes.add(new Node(mob.getBlockX(), mob.getBlockY(), mob.getBlockZ()));
        return nodes;
    }

    private static BlockPos closest(Set<BlockPos> targets, BlockPos from) {
        BlockPos best = null;
        for (var target : targets) if (best == null || target.distSqr(from) < best.distSqr(from)) best = target;
        return best;
    }

    private void send(ServerLevel world, PathNavigation navigation, Mob mob, Ask asking, DeferredPath path, int radius, long since, int attempt) {
        var goal = asking.goal;
        var pos = mob.blockPosition();
        double distance = Chronos.distance(world, pos);
        var area = Chronos.area(world, pos);
        int now = world.getServer().getTickCount();
        var likeness = new Mob[1];
        var region = new Terrain.Region[1];
        var pool = pools.computeIfAbsent(world, Likeness.Pool::new);
        runtime.lane().<Question, Found>request(new PredictionLane.Priority(area, now, 0, distance, distance <= NEARBY ? NEAR : FAR), now, Routes::search, () -> {
            asking.ground = region[0] = terrain.region(world, goal.above ? mob.blockPosition().above() : mob.blockPosition(), radius, world.getServer().getTickCount());
            likeness[0] = pool.borrow(mob);
            var evaluator = copy(navigation.getNodeEvaluator());
            return new Question(region[0], likeness[0], evaluator, ((Finder) ((Navigator) navigation).auramchronos$finder()).auramchronos$limit(), goal);
        }, answer -> {
            boolean closed = "closed".equals(answer.failure());
            if (likeness[0] != null && !closed) pool.give(likeness[0]);
            var found = answer.value() == null ? null : answer.value().path;
            if (answer.failure() != null && !closed) failures.merge(navigation.getNodeEvaluator().getClass().getName(), 1, Integer::sum);
            if (mob.isRemoved() || mob.level() != world || mob.getNavigation() != navigation) found = null;
            else if (found != null && !usable(world, region[0], found, mob.position())) {
                stale++;
                if (attempt < TRIES) {
                    send(world, navigation, mob, asking, path, radius, since, attempt + 1);
                    return;
                }
                found = null;
            }
            land(navigation, mob, goal, path, found, since);
        });
    }

    // The ground along the route is unchanged and the mob is still next to it.
    private static boolean usable(ServerLevel world, Terrain.Region region, Path found, Vec3 position) {
        if (found.getNodeCount() == 0) return true;
        var nodes = new ArrayList<Node>();
        for (int index = 0; index < found.getNodeCount(); index++) {
            nodes.add(found.getNode(index));
            if (!region.current(world, found.getNodePos(index))) return false;
        }
        var start = nodes.get(DeferredPath.nearest(nodes, position));
        return position.distanceToSqr(start.x + .5, start.y, start.z + .5) <= 16;
    }

    private void land(PathNavigation navigation, Mob mob, Goal goal, DeferredPath path, Path found, long since) {
        landed++;
        var navigator = (Navigator) navigation;
        var provisional = path.getTarget();
        path.land(found, mob.position());
        if (found != null && provisional.equals(navigator.auramchronos$target())) navigator.auramchronos$target(path.getTarget(), goal.reach);
        if (navigator.auramchronos$path() == path) navigator.auramchronos$resume();
        // Brains give up on a target they could not reach for a while. That clock keeps running across the wait.
        var brain = mob.getBrain();
        if (!brain.checkMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE, net.minecraft.world.entity.ai.memory.MemoryStatus.REGISTERED)) return;
        var walk = brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null);
        if (walk == null || !goal.targets.contains(walk.getTarget().currentBlockPosition())) return;
        if (path.canReach()) brain.eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
        else brain.setMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE, since);
    }

    private static Found search(Question question) {
        var goal = question.goal;
        return new Found(new PathFinder(question.evaluator, question.limit)
                .findPath(question.region, question.likeness, goal.targets, goal.range, goal.reach, goal.depth));
    }

    private static NodeEvaluator copy(NodeEvaluator live) {
        try {
            var copy = COPIES.get(live.getClass()).make(live);
            copy.setCanPassDoors(live.canPassDoors());
            copy.setCanOpenDoors(live.canOpenDoors());
            copy.setCanFloat(live.canFloat());
            copy.setCanWalkOverFences(live.canWalkOverFences());
            return copy;
        } catch (Throwable problem) {
            throw new IllegalStateException(problem);
        }
    }

    private interface Copier { NodeEvaluator make(NodeEvaluator live) throws Throwable; }

    // The four game evaluators, and any subclass whose own fields its constructor fills in. Those start fresh in the copy.
    private static final ClassValue<Copier> COPIES = new ClassValue<>() {
        @Override protected Copier computeValue(Class<?> type) {
            var base = type;
            while (base != WalkNodeEvaluator.class && base != FlyNodeEvaluator.class && base != SwimNodeEvaluator.class && base != AmphibiousNodeEvaluator.class) {
                if (base == null || base == NodeEvaluator.class) return null;
                for (var field : base.getDeclaredFields())
                    if ((field.getModifiers() & (java.lang.reflect.Modifier.STATIC | java.lang.reflect.Modifier.FINAL)) == 0) return null;
                base = base.getSuperclass();
            }
            try {
                boolean flagged = base == SwimNodeEvaluator.class || base == AmphibiousNodeEvaluator.class;
                var plain = java.util.Arrays.stream(type.getDeclaredConstructors()).filter(maker -> maker.getParameterCount() == 0).findFirst().orElse(null);
                if (plain != null && !flagged) {
                    plain.setAccessible(true);
                    return live -> (NodeEvaluator) plain.newInstance();
                }
                var maker = type.getDeclaredConstructor(boolean.class);
                if (!flagged) return null;
                maker.setAccessible(true);
                return live -> (NodeEvaluator) maker.newInstance(live instanceof Wader wader ? wader.auramchronos$shallow() : ((Breacher) live).auramchronos$breaches());
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                return null;
            }
        }
    };

    // A search we cannot repeat faithfully on a worker stays with the game, and is listed by name.
    private String refusal(ServerLevel world, Mob mob, PathFinder finder, NodeEvaluator evaluator, int radius) {
        var type = evaluator.getClass();
        if (COPIES.get(type) == null) return type.getName();
        if (finder.getClass() != PathFinder.class && !finder.getClass().getName().equals(SMOOTH)) return finder.getClass().getName();
        if (failures.getOrDefault(type.getName(), 0) >= FAILURE_LIMIT) return "failed " + type.getName();
        if (Compat.climbs(mob)) return "climbing";
        return Compat.folded(world, mob.blockPosition(), radius) ? "folded planet edge" : null;
    }

    // SmartBrainLib places a mob on its path differently from the game. Its navigation carries that rule.
    private static final ClassValue<DeferredPath.Placement> PLACEMENTS = new ClassValue<>() {
        @Override protected DeferredPath.Placement computeValue(Class<?> type) {
            for (Class<?> owner = type; owner != null; owner = owner.getSuperclass())
                if (owner.getName().equals("net.tslat.smartbrainlib.api.core.navigation.SmoothGroundNavigation")) {
                    try {
                        MethodHandle place = MethodHandles.publicLookup().findVirtual(owner, "getEntityPosAtNode", MethodType.methodType(Vec3.class, int.class));
                        return (path, entity, node) -> {
                            try {
                                var navigation = ((Mob) entity).getNavigation();
                                return navigation.getPath() == path ? (Vec3) place.invoke(navigation, node)
                                        : new Vec3(path.getNode(node).x + .5, path.getNode(node).y, path.getNode(node).z + .5);
                            } catch (Throwable problem) {
                                throw new IllegalStateException(problem);
                            }
                        };
                    } catch (ReflectiveOperationException missing) {
                        return null;
                    }
                }
            return null;
        }
    };
}
