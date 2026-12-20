package art.arcane.auramchronos;

import art.arcane.auramchronos.api.DeadlineQueue;
import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.PredictionLane;
import net.minecraft.world.entity.npc.Villager;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Map;

import static art.arcane.auramchronos.api.DistanceOrder.*;
import static art.arcane.auramchronos.api.PredictionLane.*;

final class ForageOrders {
    private static final int PERIOD = 20, MAX_OBSERVERS = 96, MAX_POINTS = 131072;
    private final DeadlineQueue<Long, Scan> scans = new DeadlineQueue<>(MAX_OBSERVERS);
    private final PredictionLane lane;
    private final Operations.Bound<SensorBinding.View, Input, Order> items;
    private final Source source;
    private record Reservation(Source source, long observer) {}
    private WeakReference<Cloud> recent = new WeakReference<>(null);
    private int points;
    private long prepared, shared, captureNanos, dispatchNanos, validationNanos, inlineNanos, installNanos;

    record Result(boolean applied, String reason, Timing timing) {}

    static final class Cloud {
        private Input latest;

        Cloud(Input initial) { latest = initial; }

        boolean refresh(Input fresh) {
            if (fresh.candidates().size() != latest.candidates().size()) return false;
            for (int index = 0; index < fresh.candidates().size(); index++) {
                if (fresh.candidates().get(index).lifetime() != latest.candidates().get(index).lifetime()) return false;
            }
            latest = fresh;
            return true;
        }

        Input forObserver(Point point) { return new Input(point, latest.candidates()); }
    }

    private static final class Scan {
        final WeakReference<Villager> owner;
        final String dimension;
        final Input input;
        final Cloud cloud;
        final Order order;
        final int due;
        Forecast<Input, Order> forecast;
        boolean declined;

        Ticket<Input, Order> ticket() { return forecast == null ? null : forecast.ticket(); }

        Scan(Villager observer, Input input, Cloud cloud, Order order, int due) {
            owner = new WeakReference<>(observer);
            dimension = observer.level().dimension().location().toString();
            this.input = input;
            this.cloud = cloud;
            this.order = order;
            this.due = due;
        }
    }

    ForageOrders(PredictionLane lane, Operations.Bound<SensorBinding.View, Input, Order> items, Chronos.Site site, boolean shadow) {
        this.lane = lane;
        this.items = items;
        source = new Source(site.name(), shadow ? Purpose.SHADOW : Purpose.LIVE);
    }

    private static Area area(Villager observer) {
        var pos = observer.blockPosition();
        return new Area(observer.level().dimension().location().toString(), pos.getX() >> 4, pos.getZ() >> 4);
    }

    void prepare(int now) {
        if (scans.size() == 0) return;
        long start = System.nanoTime();
        var due = scans.endTick(now, this::release);
        if (lane.limits().workers() > 0 && !due.isEmpty()) lane.collectDue(due, this::rank, this::submit);
        dispatchNanos += System.nanoTime() - start;
    }

    private Priority rank(Scan scan) {
        Villager observer = scan.owner.get();
        if (observer == null || observer.isRemoved() || !scan.dimension.equals(observer.level().dimension().location().toString())) return null;
        if (scan.input.candidates() == scan.cloud.latest.candidates() && SensorBinding.matches(observer, scan.input.observer())) return null;
        return new Priority(area(observer), scan.due, 0, Chronos.distance(observer.level(), observer.blockPosition()), source);
    }

    private Forecast<Input, Order> submit(Scan scan, Priority priority) {
        Villager observer = scan.owner.get();
        if (observer == null) return null;
        scan.forecast = lane.offerForecast(new Reservation(source, scan.input.observer().lifetime()), scan.due - 1, priority, 1024 + scan.input.candidates().size() * 96,
                items.family().behavior(), () -> scan.cloud.forObserver(SensorBinding.point(observer)));
        scan.declined = scan.forecast == null;
        if (!scan.declined) prepared++;
        return scan.forecast;
    }

    private void release(Scan scan) {
        var ticket = scan.ticket();
        if (ticket != null) lane.retire(new Reservation(source, scan.input.observer().lifetime()), ticket);
        points -= scan.input.candidates().size();
    }

    void clear() {
        scans.clear(this::release);
        recent.clear();
    }

    static String miss(Ticket<Input, Order> job, Answer<Order> answer, int tick, Area area, Point observer, boolean same) {
        if (job.deadline() != tick) return "unexpected-slot";
        if (!area.equals(job.priority().area()) || !observer.equals(job.input().observer())) return "moved";
        if (!same) return "stale";
        if (answer == null) return "late";
        return answer.failure();
    }

    Result sort(SensorBinding.View view, int tick,
                com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> nativeSort) {
        int count = view.candidates().size();
        Villager observer = view.observer();
        long key = SensorBinding.id(observer);
        Scan previous = scans.remove(key);
        try {
            String rejection = count < (MachineEngine.INSTALLED ? 8 : 256) ? "small" : count > 2048 ? "large" : items.inspect(view);
            if (rejection != null) return new Result(false, rejection, null);
            long start = System.nanoTime();
            Point point = SensorBinding.point(observer);
            boolean due = previous != null && previous.owner.get() == observer && previous.due == tick
                    && previous.dimension.equals(observer.level().dimension().location().toString());
            Cloud cloud = due ? previous.cloud : recent.get();
            Input input;
            if (cloud != null && SensorBinding.sameCandidates(view, cloud.latest)) {
                input = cloud.forObserver(point);
                if (!due || previous.input.candidates() != input.candidates()) shared++;
            } else {
                input = items.binding().capture(view);
                if (cloud == null || !cloud.refresh(input)) cloud = new Cloud(input);
            }
            boolean same = due && previous.input.candidates() == input.candidates();
            captureNanos += System.nanoTime() - start;
            String reason = previous == null ? "cold" : previous.due != tick ? "unexpected-slot"
                    : !same ? "stale" : previous.declined ? "budget" : "sync";
            Order order = null;
            Timing timing = null;
            var job = previous == null ? null : previous.ticket();
            if (same && point.equals(previous.input.observer())) {
                order = previous.order;
                reason = "cached";
            } else if (job != null) {
                var answer = job.ready();
                reason = miss(job, answer, tick, area(observer), point,
                        due && job.input().candidates() == input.candidates());
                if (reason == null) {
                    order = answer.value();
                    timing = answer.timing();
                    reason = "accepted";
                }
            }
            if (order == null) {
                start = System.nanoTime();
                order = items.compute(input);
                inlineNanos += System.nanoTime() - start;
            }
            start = System.nanoTime();
            boolean valid = SensorBinding.ordered(view, order);
            validationNanos += System.nanoTime() - start;
            if (!valid) return new Result(false, "comparator", null);
            start = System.nanoTime();
            if (source.purpose() == Purpose.SHADOW) {
                var copy = new ArrayList<>(view.candidates());
                nativeSort.call(view.candidates(), view.comparator());
                for (int rank = 0; rank < count; rank++) {
                    if (view.candidates().get(rank) != copy.get(order.index(rank))) return new Result(true, "mismatch", timing);
                }
                reason = timing == null ? "matched" : "worker-matched";
            } else {
                if (timing != null && !lane.consume(new Reservation(source, key), job)) return new Result(false, "retired", null);
                items.binding().apply(view, order);
            }
            installNanos += System.nanoTime() - start;
            int retained = points - (previous == null ? 0 : previous.input.candidates().size());
            if (retained + count <= MAX_POINTS && scans.schedule(key, tick + PERIOD,
                    new Scan(observer, input, cloud, order, tick + PERIOD))) {
                if (recent.get() != cloud) recent = new WeakReference<>(cloud);
                points += count;
            }
            return new Result(true, reason, timing);
        } finally {
            if (previous != null) release(previous);
        }
    }

    Map<String, Object> snapshot() {
        return Map.of("observers", scans.size(), "points", points, "prepared", prepared, "batches", lane.batches(source), "shared", shared, "captureNanos", captureNanos,
                "dispatchNanos", dispatchNanos, "validationNanos", validationNanos, "inlineNanos", inlineNanos, "installNanos", installNanos);
    }
}
