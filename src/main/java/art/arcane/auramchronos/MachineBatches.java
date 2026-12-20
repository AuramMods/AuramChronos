package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Evolution;
import art.arcane.auramchronos.api.PredictionLane;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

import static art.arcane.auramchronos.api.PredictionLane.*;

final class MachineBatches {
    private static final Source SOURCE = new Source("PRODUCTION", Purpose.LIVE);
    private static final int MEMBERS = 64, MAX_BYTES = 256 << 10;
    private final PredictionLane lane;
    private final Map<Area, Batch> tails = new LinkedHashMap<>();
    private final List<Batch> pending = new ArrayList<>();
    private final Map<String, Long> outcomes = new HashMap<>();
    private int stagedBytes;

    MachineBatches(PredictionLane lane) { this.lane = lane; }

    boolean parallel() { return lane.limits().workers() > 0; }

    Map<String, Long> counts() { return Map.copyOf(outcomes); }

    private static Object[] compute(List<Evolution.Work<?, ?>> jobs) {
        var results = new Object[jobs.size()];
        for (int index = 0; index < jobs.size(); index++) {
            try {
                results[index] = jobs.get(index).compute();
            } catch (RuntimeException failed) {
                results[index] = null;
            }
        }
        return results;
    }

    private final class Batch {
        final List<Member> members = new ArrayList<>();
        Priority priority;
        int bytes = 256, remaining;
        Forecast<List<Evolution.Work<?, ?>>, Object[]> forecast;

        Forecast<?, ?> offer(int now) {
            if (remaining > 0) {
                forecast = lane.offerForecast(this, now, priority, bytes, MachineBatches::compute, () -> {
                    var jobs = new ArrayList<Evolution.Work<?, ?>>(remaining);
                    for (var member : members) if (!member.finished) {
                        member.index = jobs.size();
                        jobs.add(member.work);
                    }
                    return List.copyOf(jobs);
                });
                if (forecast != null) outcomes.merge("batches", 1L, Long::sum);
            }
            members.clear();
            return forecast;
        }
    }

    private final class Member implements EventOrder.Attempt {
        final Batch batch;
        final Evolution.Work<?, ?> work;
        final BooleanSupplier valid;
        final BiConsumer<String, Timing> trace;
        int index;
        boolean finished;

        Member(Batch batch, Evolution.Work<?, ?> work, BooleanSupplier valid, BiConsumer<String, Timing> trace) {
            this.batch = batch;
            this.work = work;
            this.valid = valid;
            this.trace = trace;
        }

        @Override public Object take() { return finish(true); }
        @Override public void cancel() { finish(false); }

        private Object finish(boolean needed) {
            if (finished) return null;
            finished = true;
            var ticket = batch.forecast == null ? null : batch.forecast.ticket();
            var answer = ticket == null ? null : ticket.ready();
            String outcome;
            Object result = null;
            if (!needed) outcome = "interrupted";
            else if (!valid.getAsBoolean()) outcome = "stale";
            else if (batch.forecast == null) outcome = "inline";
            else if (answer == null) outcome = "late";
            else if (answer.failure() != null || answer.value()[index] == null) outcome = "failed";
            else if (!lane.consume(batch, ticket)) outcome = "retired";
            else {
                result = answer.value()[index];
                outcome = "accepted";
            }
            if (--batch.remaining == 0 && ticket != null) lane.retire(batch, ticket);
            outcomes.merge(outcome, 1L, Long::sum);
            trace.accept(outcome, answer == null ? null : answer.timing());
            return result;
        }
    }

    EventOrder.Attempt stage(Area area, int deadline, int inherited, double distance, Evolution<?, ?> model,
                             int from, int through, BooleanSupplier valid, BiConsumer<String, Timing> trace) {
        if (model.bytes() > MAX_BYTES - 512 || model.bytes() > lane.limits().bytes() - stagedBytes - 512) {
            outcomes.merge("byte-limit", 1L, Long::sum);
            return null;
        }
        int bytes = model.bytes() + 256;
        var batch = tails.get(area);
        if (batch == null || batch.members.size() >= MEMBERS || batch.bytes + bytes > MAX_BYTES) {
            if (pending.size() >= Math.min(256, lane.limits().batch() * 4)) {
                outcomes.merge("batch-limit", 1L, Long::sum);
                return null;
            }
            batch = new Batch();
            tails.put(area, batch);
            pending.add(batch);
            stagedBytes += batch.bytes;
        }
        var previous = batch.priority;
        if (previous == null || previous.inherited() < inherited || previous.distance() > distance) {
            batch.priority = new Priority(area, deadline, previous == null ? inherited : Math.max(previous.inherited(), inherited),
                    previous == null ? distance : Math.min(previous.distance(), distance), SOURCE);
        }
        var member = new Member(batch, model.detach(from, through), valid, trace);
        batch.members.add(member);
        batch.remaining++;
        batch.bytes += bytes;
        stagedBytes += bytes;
        return member;
    }

    void prepare(int now) {
        if (pending.isEmpty()) return;
        lane.collectDue(pending, batch -> batch.remaining == 0 ? null : batch.priority, (batch, priority) -> batch.offer(now));
        pending.clear();
        tails.clear();
        stagedBytes = 0;
    }
}
