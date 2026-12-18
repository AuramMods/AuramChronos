package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.PredictionLane;

import java.util.ArrayList;
import java.util.List;

import static art.arcane.auramchronos.ExplorerCorners.*;
import static art.arcane.auramchronos.api.PredictionLane.*;

final class ExplorerBands {
    record Selection(Corners corners, String reason, Timing timing) {}

    static final class Cache {
        private final PredictionLane lane;
        private final int workers;
        private Band origin;
        private Corners[] last;

        Cache(PredictionLane lane, int workers) {
            this.lane = lane;
            this.workers = workers;
        }
    }

    private final Cache cache;
    private final Band origin;
    private final Corners[] results;
    private final List<Ticket<Band, Corners>> jobs = new ArrayList<>(BANDS);
    private Scratch scratch;
    private int next;

    ExplorerBands(Cache cache, Band origin, Priority priority, Operations.Kernel<Band, Corners> kernel) {
        this.cache = cache;
        this.origin = origin;
        boolean reused = origin.equals(cache.origin);
        results = reused ? cache.last : new Corners[BANDS];
        if (reused || cache.workers == 0) return;
        jobs.add(null);
        for (int index = 1; index < BANDS; index++) {
            Band input = band(index);
            jobs.add(cache.lane.offer(input, priority.deadline(), priority, RESERVATION, kernel, () -> input));
        }
        cache.lane.dispatch(kernel);
    }

    private Band band(int index) {
        return new Band(origin.seed(), origin.quartX(), origin.quartZ() + ROWS * index);
    }

    Selection select() {
        int index = next++;
        String reason = "reused";
        Timing timing = null;
        if (results[index] == null) {
            reason = cache.workers == 0 || index == 0 ? "inline" : "declined";
            var job = jobs.isEmpty() ? null : jobs.get(index);
            Band input = band(index);
            if (job != null) {
                var answer = job.ready();
                if (answer == null) reason = "late";
                else if (answer.failure() != null) reason = answer.failure();
                else if (input.equals(job.input()) && cache.lane.consume(input, job)) {
                    results[index] = answer.value();
                    timing = answer.timing();
                    reason = "accepted";
                } else reason = "stale";
                cache.lane.retire(input, job);
            }
            if (results[index] == null) {
                if (scratch == null) scratch = new Scratch();
                results[index] = scratch.compute(input);
            }
        }
        if (next == BANDS) {
            cache.origin = origin;
            cache.last = results;
        }
        return new Selection(results[index], reason, timing);
    }

    void abandon() {
        for (int index = next; index < jobs.size(); index++) {
            var job = jobs.get(index);
            if (job != null) cache.lane.retire(job.input(), job);
        }
    }
}
