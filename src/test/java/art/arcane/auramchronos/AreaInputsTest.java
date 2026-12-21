package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.PredictionLane;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Random;

import static org.junit.Assert.*;

public class AreaInputsTest {
    @Test public void masksNeverPruneAnIntersectionOrReorderListeners() {
        var random = new Random(314159);
        var input = new SectionMask.Bounds(SectionPos.asLong(-2, 0, 1), 193);
        var boxes = new ArrayList<AABB>();
        for (int index = 0; index < 193; index++) {
            var box = new AABB(-32 + random.nextDouble(16), random.nextDouble(16), 16 + random.nextDouble(16),
                    -32 + random.nextDouble(16), random.nextDouble(16), 16 + random.nextDouble(16)).inflate(.2);
            input.set(index, box);
            boxes.add(box);
        }
        var index = new SectionMask(input);
        for (int sample = 0; sample < 256; sample++) {
            var query = new AABB(-32, 0, 16, -31, 1, 17).move(random.nextInt(19) - 2, random.nextInt(19) - 2, random.nextInt(19) - 2)
                    .inflate(sample == 0 ? 500 : random.nextDouble(2));
            var expected = boxes.stream().filter(query::intersects).toList();
            var actual = new ArrayList<AABB>();
            index.candidates(query, candidate -> {
                var box = boxes.get(candidate);
                if (query.intersects(box)) actual.add(box);
            });
            assertEquals(expected, actual);
        }
    }

    @Test public void onlyDemandBuildsMasksAndMutationsRetireEvenReadyAnswers() {
        var areas = new AreaInputs();
        var order = new EventOrder<Integer>();
        for (int index = 0; index < 65; index++) order.add(index);
        var cursor = order.dispatch(chunk -> true, 1);
        var handles = new ArrayList<Interval.Handle>();
        while (cursor.hasNext()) {
            int index = cursor.next();
            var handle = order.schedule(1, Interval.Rest.UNTIL_INPUT);
            handles.add(handle);
            areas.watch(new AABB(0, 0, 0, .5, 1, .5).move(index % 8, 0, index / 8), Number.class, handle);
        }
        var query = new AABB(.1, .2, 8, .3, .4, 8.25);
        var rank = new PredictionLane.Priority(new PredictionLane.Area("test", 0, 0), 5, 0, 0);
        try (var lane = new PredictionLane(PredictionLane.Limits.defaults(0))) {
            areas.prepare(lane, 1, ignored -> rank, null);
            lane.dispatch();
            assertEquals(0, lane.status().submitted());
            for (int turn = 2; turn <= 4; turn++) {
                for (int visit = 0; visit < 20; visit++) areas.entered("miss", query);
                areas.prepare(lane, turn, ignored -> rank, null);
                lane.dispatch();
                if (turn == 2) {
                    handles.get(0).invalidate();
                    assertEquals(0, lane.status().held());
                } else if (turn == 3) lane.expire(6);
            }
            areas.entered(1, query);
            assertFalse(handles.get(64).pending());
            assertTrue(handles.get(63).pending());
            assertEquals(0, lane.status().held());
            var stats = new HashMap<String, Long>();
            areas.counts(stats);
            assertEquals(1L, (long) stats.get("area.maskInterrupted"));
            assertEquals(1L, (long) stats.get("area.maskMissed"));
            assertEquals(1L, (long) stats.get("area.maskConsumed"));
            assertEquals(63L, (long) stats.get("area.maskPruned"));
            order.reset();
            areas.counts(stats);
            assertEquals(0L, (long) stats.get("area.sections"));
        }
    }

    @Test public void overlapsWakeOnceAcrossSectionsAndClearEveryIndex() {
        var areas = new AreaInputs();
        var order = new EventOrder<String>();
        order.addAll(List.of("first", "second", "other"));
        var cursor = order.dispatch(chunk -> true, 1);
        var bounds = new AABB(-1, 15, 31, 1, 17, 33);
        while (cursor.hasNext()) {
            var target = cursor.next();
            areas.watch(bounds, target.equals("other") ? Number.class : CharSequence.class,
                    order.schedule(1, Interval.Rest.UNTIL_INPUT));
        }
        areas.entered("touch", bounds.move(2, 0, 0));
        areas.entered(true, bounds);
        areas.entered("cross", bounds);
        var ready = new java.util.ArrayList<String>();
        order.dispatch(chunk -> true, 2).forEachRemaining(ready::add);
        assertEquals(List.of("first", "second"), ready);
        var stats = new HashMap<String, Long>();
        areas.counts(stats);
        assertEquals(8L, stats.get("area.sections").longValue());
        assertEquals(2L, stats.get("area.wakes").longValue());
        areas.entered(42, bounds.inflate(500));
        areas.counts(stats);
        assertEquals(0L, stats.get("area.sections").longValue());
        assertEquals(3L, stats.get("area.wakes").longValue());
        assertEquals(24L, stats.get("area.indexed").longValue());
    }
}
