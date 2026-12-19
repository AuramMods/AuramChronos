package art.arcane.auramchronos;

import art.arcane.auramchronos.api.PredictionLane;
import art.arcane.auramchronos.api.Quiet;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;

import java.util.HashMap;
import java.util.Map;

import static art.arcane.auramchronos.api.PredictionLane.*;

final class CookingForecast {
    private static final Source SOURCE = new Source("COOKING", Purpose.SHADOW);
    private record Sample(Quiet.Recipe counters, int input, int fuel, int output) {}
    private record Batch(Area area, Map<Long, Sample> samples, double distance) {}
    private record Result(Map<Long, Quiet.Delta> spans) {}
    private final Map<Area, Batch> collecting = new HashMap<>();
    private final Map<Area, Ticket<Batch, Result>> submitted = new HashMap<>();
    private long batches, samples, verified, rejected, computeNanos;

    private static Result predict(Batch batch) {
        var spans = new HashMap<Long, Quiet.Delta>();
        batch.samples.forEach((key, sample) -> spans.put(key, Quiet.advance(sample.counters)));
        return new Result(Map.copyOf(spans));
    }

    boolean sample(AbstractFurnaceBlockEntity machine, int tick, Quiet.Recipe before, Quiet.Delta after) {
        var pos = machine.getBlockPos();
        var level = machine.getLevel();
        var area = new Area(level.dimension().location().toString(), pos.getX() >> 4, pos.getZ() >> 4);
        if (!collecting.containsKey(area) && collecting.size() >= 32) return true;
        var group = collecting.computeIfAbsent(area, key -> new Batch(key, new HashMap<>(), Chronos.distance(level, pos)));
        if (group.samples.size() >= 64) return true;
        long key = ((Lifetime) machine).auramchronos$chronosLifetime();
        var next = new Quiet.Recipe(after.burn(), after.progress(), before.duration(), 100, 100, true);
        var snapshot = new Sample(next, machine.getItem(0).getCount(), machine.getItem(1).getCount(), machine.getItem(2).getCount());
        if (group.samples.put(key, snapshot) != null) return true;
        var job = submitted.get(area);
        if (job == null || job.deadline() != tick) return true;
        var prior = job.input().samples.get(key);
        var answer = job.ready();
        if (prior == null || answer == null || answer.failure() != null || prior.input != snapshot.input
                || prior.fuel != snapshot.fuel || prior.output != snapshot.output || prior.counters.burn() != before.burn()
                || prior.counters.progress() != before.progress() || prior.counters.duration() != before.duration()) return true;
        if (!Quiet.advance(prior.counters).equals(answer.value().spans.get(key))) return false;
        verified++;
        return true;
    }

    void prepare(PredictionLane lane, int tick) {
        submitted.forEach((area, job) -> {
            var answer = job.ready();
            if (answer != null) computeNanos += answer.timing().end() - answer.timing().start();
            lane.retire(area, job);
        });
        submitted.clear();
        if (collecting.isEmpty()) return;
        lane.collectDue(collecting.values(), group -> group.samples.size() < 2 ? null
                : new Priority(group.area, tick + 1, 0, group.distance, SOURCE), (group, priority) -> {
            var area = group.area;
            int count = group.samples.size();
            var job = lane.offer(area, tick, priority, 1024 + count * 384,
                    CookingForecast::predict, () -> new Batch(area, Map.copyOf(group.samples), group.distance));
            if (job == null) rejected += count;
            else {
                batches++;
                samples += count;
                submitted.put(area, job);
            }
            return job;
        });
        collecting.clear();
    }

    Map<String, Long> status() {
        return Map.of("batches", batches, "submitted", samples, "verified", verified, "declined", rejected,
                "unverifiedOrPending", samples - verified, "kernelNanos", computeNanos);
    }
}
