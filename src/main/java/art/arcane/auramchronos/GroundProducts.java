package art.arcane.auramchronos;

import art.arcane.auramchronos.api.GroundHazards.Patch;
import art.arcane.auramchronos.api.GroundHazards.Table;
import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.PredictionLane;
import art.arcane.auramchronos.api.PredictionLane.Area;
import art.arcane.auramchronos.api.PredictionLane.Ticket;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

final class GroundProducts {
    static final int RESERVATION = 3072;
    private static final int CAPACITY = 96, HORIZON = 320, PER_TICK = 16, PER_AREA = 4;
    record Tile(Area area, int height) {}
    record Revision(long chunk, long lower, long upper, long resources) {}
    record Job(long job, Tile tile, Revision source, int tick, long request, PredictionLane.Timing timing,
               int uses, int requests, int retired, long retiredAt, String reason) {}

    static final class Product {
        final Tile tile;
        final Revision source;
        final Ticket<Patch, Table> ticket;
        final long job, submittedBy;
        long lastRequest;
        int uses, requests;

        Product(Tile tile, Revision source, Ticket<Patch, Table> ticket, long job, long submittedBy) {
            this.tile = tile;
            this.source = source;
            this.ticket = ticket;
            this.job = job;
            this.submittedBy = submittedBy;
        }

        Job snapshot(int tick, String reason) {
            var answer = ticket.ready();
            return new Job(job, tile, source, ticket.tick(), submittedBy, answer == null ? null : answer.timing(),
                    uses, requests, tick, tick < 0 ? -1 : System.nanoTime(), reason);
        }
    }

    private final PredictionLane lane;
    private final Operations.Behavior<Patch, Table> kernel;
    private final Map<Tile, Product> cache = new LinkedHashMap<>();
    private final Map<Area, Integer> shares = new HashMap<>();
    private final Set<Tile> attempted = new HashSet<>();
    private final Map<Tile, Integer> demand = new HashMap<>();
    private int demandTick;
    private final List<Job> history = new ArrayList<>();
    private final Map<String, Long> retired = new HashMap<>();
    private final int limit;
    private int frame, peak;
    private long sequence, distinct, reused, dropped;

    GroundProducts(PredictionLane lane, Operations.Behavior<Patch, Table> kernel, int limit) {
        this.lane = lane;
        this.kernel = kernel;
        this.limit = limit;
    }

    Product get(Tile tile) { return cache.get(tile); }
    long consumed() { return distinct; }

    boolean hot(Tile tile, int tick) {
        if (tick != demandTick) {
            demand.clear();
            demandTick = tick;
        }
        if (demand.size() >= PER_TICK && !demand.containsKey(tile)) return false;
        return demand.merge(tile, 1, Integer::sum) == 8;
    }

    void dispatch() { lane.dispatch(kernel); }

    boolean attempted(Tile tile, int tick) { return tick == frame && attempted.contains(tile); }

    boolean exhausted(Tile tile, int tick) {
        return tick == frame && (attempted.size() >= PER_TICK || attempted.contains(tile))
                || shares.getOrDefault(tile.area, 0) >= PER_AREA;
    }

    Product offer(Tile tile, Revision source, int tick, long request, double distance, Supplier<Patch> capture) {
        if (tick != frame) {
            attempted.clear();
            frame = tick;
        }
        if (attempted.size() >= PER_TICK || !attempted.add(tile) || cache.containsKey(tile)
                || shares.getOrDefault(tile.area, 0) >= PER_AREA) return null;
        if (cache.size() == CAPACITY) retire(cache.values().iterator().next(), tick, "capacity");
        var priority = new PredictionLane.Priority(tile.area, tick + HORIZON, 0, distance);
        var ticket = lane.offer(tile, tick, priority, RESERVATION, kernel, capture);
        if (ticket == null) return null;
        var product = new Product(tile, source, ticket, ++sequence, request);
        cache.put(tile, product);
        shares.merge(tile.area, 1, Integer::sum);
        peak = Math.max(peak, cache.size());
        return product;
    }

    boolean use(Product product, long request, int tick) {
        if (cache.get(product.tile) != product || tick > product.ticket.deadline() || product.ticket.ready() == null
                || product.uses == 0 && !lane.consume(product.tile, product.ticket)) return false;
        if (product.uses++ == 0) distinct++;
        if (product.lastRequest != request) {
            product.lastRequest = request;
            if (++product.requests == 2) reused++;
        }
        return true;
    }

    void retire(Product product, int tick, String reason) {
        if (!cache.remove(product.tile, product)) return;
        if (limit > 0) {
            if (history.size() < limit) history.add(product.snapshot(tick, reason)); else dropped++;
        }
        retired.merge(reason, 1L, Long::sum);
        shares.compute(product.tile.area, (area, count) -> count == 1 ? null : count - 1);
        lane.retire(product.tile, product.ticket);
    }

    void edit(Area area, int height, int tick) {
        if (!shares.containsKey(area)) return;
        for (int layer = height - 1; layer <= height + 1; layer++) {
            var product = cache.get(new Tile(area, layer));
            if (product != null) retire(product, tick, "edit");
        }
    }

    void invalidate(Area area, int tick) {
        if (area != null && !shares.containsKey(area)) return;
        for (var product : List.copyOf(cache.values())) {
            if (area == null || area.equals(product.tile.area)) retire(product, tick, area == null ? "reload" : "unload");
        }
    }

    void expire(int tick) {
        while (!cache.isEmpty()) {
            var first = cache.values().iterator().next();
            if (first.ticket.deadline() >= tick) break;
            retire(first, tick, "expired");
        }
    }

    Map<String, Object> snapshot() {
        var jobs = new ArrayList<>(history);
        for (var product : cache.values()) if (jobs.size() < limit) jobs.add(product.snapshot(-1, "held"));
        return Map.of("jobs", List.copyOf(jobs), "retired", Map.copyOf(retired), "distinct", distinct,
                "reused", reused, "submitted", sequence, "heldBytes", cache.size() * RESERVATION,
                "peakBytes", peak * RESERVATION, "droppedJobs", limit == 0 ? 0 : dropped + history.size() + cache.size() - jobs.size());
    }
}
