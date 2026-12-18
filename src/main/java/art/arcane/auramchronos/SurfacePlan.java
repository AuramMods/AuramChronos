package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.PredictionLane;

import java.util.ArrayList;
import java.util.List;

import static art.arcane.auramchronos.SurfaceCorners.*;
import static art.arcane.auramchronos.api.PredictionLane.*;

final class SurfacePlan implements AutoCloseable {
    private static final SurfaceCorners INLINE = new SurfaceCorners();
    record Selection(Corners corners, String reason, Timing timing) {}

    static final class Cache {
        private final PredictionLane lane;
        private final int workers;
        private final Operations.Kernel<Strip, Corners> kernel;
        private Sheet last;

        Cache(PredictionLane lane, int workers, Operations.Kernel<Strip, Corners> kernel) {
            this.lane = lane;
            this.workers = workers;
            this.kernel = kernel;
        }
    }

    static final class Sheet {
        final Strip origin;
        final Corners[] results = new Corners[STRIPS];

        Sheet(Strip origin) { this.origin = origin; }

        Strip strip(int index) {
            return new Strip(origin.seed(), origin.minX() + WIDTH * index, origin.height(), origin.minZ());
        }
    }

    private final Cache cache;
    private List<Ticket<Strip, Corners>> jobs = List.of();
    private final long seed;
    private final int minX, minZ;
    private int reads, height, lowest, highest;
    private boolean bypass;
    private Sheet sheet;

    SurfacePlan(Cache cache, long seed, int minX, int minZ) {
        this.cache = cache;
        this.seed = seed;
        this.minX = minX;
        this.minZ = minZ;
        if (cache.last != null) {
            var origin = cache.last.origin;
            if (origin.seed() == seed && origin.minX() == minX && origin.minZ() == minZ) sheet = cache.last;
        }
    }

    boolean eligible(int column, int elevation, int row) {
        if (bypass || column < 0 || column >= SIZE || row < 0 || row >= SIZE) return false;
        if (sheet != null) return sheet.origin.height() == elevation;
        if (reads == 0) {
            height = elevation;
            lowest = highest = row;
        }
        if (height != elevation || column >= 6) {
            bypass = true;
            return false;
        }
        lowest = Math.min(lowest, row);
        highest = Math.max(highest, row);
        if (++reads < SIZE) return false;
        if (highest - lowest < SIZE - 8) {
            bypass = true;
            return false;
        }
        sheet = new Sheet(new Strip(seed, minX, height, minZ));
        return true;
    }

    Corners ready(int index) { return sheet.results[index]; }

    Selection select(int index, Priority priority) {
        if (ready(index) != null) return new Selection(ready(index), "reused", null);
        if (cache.workers > 0 && index == 0) {
            jobs = new ArrayList<>(STRIPS);
            jobs.add(null);
            for (int later = 1; later < STRIPS; later++) {
                var input = sheet.strip(later);
                jobs.add(cache.lane.offer(input, priority.deadline(), priority, RESERVATION, cache.kernel, () -> input));
            }
            cache.lane.dispatch(cache.kernel);
        }
        Strip input = sheet.strip(index);
        var ticket = jobs.isEmpty() ? null : jobs.set(index, null);
        String reason = index == 0 || jobs.isEmpty() ? "inline" : "declined";
        Timing timing = null;
        if (ticket != null) {
            var answer = ticket.ready();
            if (answer == null) reason = "late";
            else if (answer.failure() != null) reason = answer.failure();
            else if (ticket.deadline() != priority.deadline() || !ticket.priority().area().equals(priority.area())
                    || !ticket.input().equals(input) || !cache.lane.consume(input, ticket)) reason = "stale";
            else {
                sheet.results[index] = answer.value();
                timing = answer.timing();
                reason = "accepted";
            }
            cache.lane.retire(ticket.input(), ticket);
        }
        if (sheet.results[index] == null) sheet.results[index] = INLINE.compute(input);
        return new Selection(sheet.results[index], reason, timing);
    }

    @Override public void close() {
        if (sheet != null) cache.last = sheet;
        for (var ticket : jobs) if (ticket != null) cache.lane.retire(ticket.input(), ticket);
        jobs = List.of();
    }
}
