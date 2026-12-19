package art.arcane.auramchronos;

import art.arcane.auramchronos.api.DeadlineQueue;
import art.arcane.auramchronos.api.PredictionLane;
import art.arcane.auramchronos.api.WalkSearch;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.Target;
import org.apache.commons.lang3.mutable.MutableLong;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static art.arcane.auramchronos.api.PredictionLane.*;
import static art.arcane.auramchronos.api.WalkSearch.*;

public final class RouteTrials {
    private static final WalkSearch KERNEL = new WalkSearch();
    private static final Source SOURCE = new Source("ROUTES", Purpose.SHADOW);
    private static final int MAX_BYTES = 512 * 1024;
    private final DeadlineQueue<Key, Notice> notices = new DeadlineQueue<>(256);
    private final Chronos runtime;
    private final PredictionLane lane;
    private final Map<String, Long> workers = new HashMap<>();
    private long scheduled, declined, expired, invalidated, forecastNanos, prepareNanos, checkNanos, matchedNanos;
    private Scan active;

    private record Key(long lifetime, int behavior) {}
    private record Request(Point origin, float range, int tolerance, float multiplier, int limit) {}
    private static final class Notice {
        final WeakReference<Villager> owner;
        final WeakReference<Long2ObjectMap<?>> behavior;
        final int due;
        final long gameTime;
        final Request request;
        final List<Point> targets;
        Forecast<Input, Result> forecast;

        Ticket<Input, Result> ticket() { return forecast == null ? null : forecast.ticket(); }

        Notice(Villager mob, Long2ObjectMap<?> retries, int due, long gameTime, Request request, List<Point> targets) {
            owner = new WeakReference<>(mob);
            behavior = new WeakReference<>(retries);
            this.due = due;
            this.gameTime = gameTime;
            this.request = request;
            this.targets = targets;
        }
    }

    private static final class Scan {
        final Villager mob;
        final Notice previous;
        Request request;
        boolean searched, invalid;

        Scan(Villager mob, Notice previous) {
            this.mob = mob;
            this.previous = previous;
        }
    }

    RouteTrials(Chronos runtime, PredictionLane lane) {
        this.runtime = runtime;
        this.lane = lane;
    }

    private static Point point(BlockPos pos) { return new Point(pos.getX(), pos.getY(), pos.getZ()); }

    public boolean scan(ServerLevel world, Villager mob, Long2ObjectMap<?> retries, MutableLong next, long time,
                        BooleanSupplier original) {
        if (active != null) {
            active.invalid = true;
            return original.getAsBoolean();
        }
        if (world.dimension() != Level.OVERWORLD || world.isDebug() || mob.isBaby() || mob.isPassenger()
                || mob.getNavigation().getClass() != GroundPathNavigation.class) return original.getAsBoolean();
        var candidates = PoiRetryScan.observe(retries);
        if (candidates == null) return original.getAsBoolean();
        var key = new Key(SensorBinding.id(mob), System.identityHashCode(retries));
        Notice previous = notices.remove(key);
        int now = world.getServer().getTickCount();
        var scan = new Scan(mob, previous != null && previous.behavior.get() == retries && previous.owner.get() == mob
                && previous.gameTime == time && previous.due == now ? previous : null);
        active = scan;
        try {
            boolean result = candidates.run(original);
            long due = next.longValue();
            if (result && !scan.invalid && scan.request != null && due > time && due - time <= 40
                    && Chronos.current(world, Chronos.Site.ROUTES) == runtime) {
                long start = System.nanoTime();
                var targets = candidates.forecast(mob.blockPosition(), due).stream().map(RouteTrials::point).toList();
                if (targets.size() == 5 && targets.stream().allMatch(target ->
                        target.height() > scan.request.origin.height() + 1 + scan.request.tolerance
                                || target.height() < scan.request.origin.height() - scan.request.tolerance)) {
                    int deadline = now + (int) (due - time);
                    if (notices.schedule(key, deadline, new Notice(mob, retries, deadline, due, scan.request, targets))) scheduled++;
                    else declined++;
                }
                forecastNanos += System.nanoTime() - start;
            }
            return result;
        } finally {
            active = null;
            if (previous != null) release(previous);
        }
    }

    private Priority rank(Notice notice) {
        Villager mob = notice.owner.get();
        if (mob == null || mob.isRemoved() || !(mob.level() instanceof ServerLevel world) || world.dimension() != Level.OVERWORLD
                || notice.behavior.get() == null || !point(mob.blockPosition()).equals(notice.request.origin)) return null;
        var pos = mob.blockPosition();
        return new Priority(new Area(world.dimension().location().toString(), pos.getX() >> 4, pos.getZ() >> 4),
                notice.due, 0, Chronos.distance(world, pos), SOURCE);
    }

    private Forecast<Input, Result> submit(Notice notice, Priority priority) {
        Villager mob = notice.owner.get();
        if (mob == null || !(mob.level() instanceof ServerLevel world)) return null;
        notice.forecast = lane.offerForecast(notice, notice.due - 1, priority, MAX_BYTES, KERNEL, () -> {
            Request request = notice.request;
            var terrain = new WalkTerrain(world, request.origin, null);
            return new Input(terrain.copy(), request.origin, notice.targets, request.range, request.tolerance, request.limit);
        });
        if (notice.forecast == null) declined++;
        return notice.forecast;
    }

    void prepare(int now) {
        if (notices.size() == 0) return;
        long start = System.nanoTime();
        var due = notices.endTick(now, notice -> {
            expired++;
            release(notice);
        });
        if (!due.isEmpty()) lane.collectDue(due, this::rank, this::submit);
        prepareNanos += System.nanoTime() - start;
    }

    private void release(Notice notice) {
        var ticket = notice.ticket();
        if (ticket != null) lane.retire(notice, ticket);
    }

    void clear() {
        if (active != null) active.invalid = true;
        invalidated += notices.size();
        notices.clear(this::release);
    }

    public Path check(Mob mob, PathNavigationRegion region, Node origin, Map<Target, BlockPos> goals,
                      float range, int tolerance, float multiplier, int limit, Supplier<Path> original) {
        Scan scan = active;
        if (scan == null || scan.mob != mob) return original.get();
        if (scan.searched) scan.invalid = true;
        scan.searched = true;
        if (scan.invalid || goals.size() != 5 || !mob.onGround() || region.getClass() != PathNavigationRegion.class
                || origin.type != BlockPathTypes.WALKABLE || origin.costMalus != 0 || tolerance != 1
                || multiplier != 1 || limit <= 1 || limit > 1024 || !(range > 0 && range <= 64)) return original.get();
        long start = System.nanoTime();
        var request = new Request(new Point(origin.x, origin.y, origin.z), range, tolerance, multiplier, limit);
        Notice previous = scan.previous;
        var ticket = previous == null ? null : previous.ticket();
        var answer = ticket == null ? null : ticket.ready();
        String reason = previous == null ? "cold" : previous.forecast == null ? "not-submitted"
                : ticket == null ? "yielded" : answer == null ? "late"
                : answer.failure() != null ? answer.failure() : !request.equals(previous.request) ? "request"
                : answer.value().winners().isEmpty() ? "unsupported" : null;
        Route winner = null;
        if (reason == null) {
            for (var goal : goals.entrySet()) {
                var target = goal.getKey();
                var position = point(goal.getValue());
                if (target.x != position.east() || target.y != position.height() || target.z != position.south()
                        || !previous.targets.contains(position)) {
                    reason = "targets";
                    break;
                }
                if (winner == null) winner = answer.value().forTarget(position);
            }
            if (reason == null && (winner == null || !new WalkTerrain((ServerLevel) mob.level(), request.origin, region)
                    .matches(ticket.input().terrain())))
                reason = "terrain";
        }
        long beforeNative = System.nanoTime();
        Path path = original.get();
        long elapsed = System.nanoTime() - beforeNative;
        if (!scan.invalid && path != null && !path.canReach()) scan.request = request;
        if (reason == null) {
            reason = scan.invalid ? "reentrant" : compare(winner, path);
            if (reason.equals("matched")) {
                matchedNanos += elapsed;
                workers.merge(answer.timing().worker(), 1L, Long::sum);
            }
        }
        long duration = System.nanoTime() - start - elapsed;
        checkNanos += duration;
        runtime.record(mob.level(), mob.blockPosition(), mob, Chronos.Site.ROUTES, start, start + duration,
                answer == null || answer.value() == null ? 0 : answer.value().visited(), "walk", "shadow", reason,
                answer == null ? null : answer.timing());
        return path;
    }

    private static String compare(Route expected, Path actual) {
        if (actual == null || actual.canReach() || !expected.target().equals(point(actual.getTarget()))
                || actual.getDistToTarget() != expected.gap() || actual.getNodeCount() != expected.nodes().size()) return "mismatch-path";
        Node previous = null;
        for (int index = 0; index < actual.getNodeCount(); index++) {
            Node node = actual.getNode(index);
            Step step = expected.nodes().get(index);
            if (node.x != step.point().east() || node.y != step.point().height() || node.z != step.point().south()
                    || node.cameFrom != previous) return "mismatch-node";
            if (node.type != BlockPathTypes.WALKABLE || node.costMalus != 0) return "mismatch-type";
            if (node.g != step.cost() || node.h != step.heuristic() || node.f != step.score()
                    || node.walkedDistance != step.walked()) return "mismatch-cost";
            if (node.heapIdx != step.heapIndex() || node.closed != step.closed()) return "mismatch-heap";
            previous = node;
        }
        return "matched";
    }

    Map<String, Object> snapshot() {
        return Map.of("scheduled", scheduled, "declined", declined, "expired", expired, "pending", notices.size(),
                "invalidated", invalidated, "batches", lane.batches(SOURCE), "workers", Map.copyOf(workers), "forecastNanos", forecastNanos,
                "prepareNanos", prepareNanos, "matchedNativeNanos", matchedNanos);
    }
}
