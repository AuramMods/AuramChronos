package art.arcane.auramchronos;

import art.arcane.auramchronos.api.PredictionLane;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static art.arcane.auramchronos.SurfaceCorners.*;
import static art.arcane.auramchronos.api.PredictionLane.*;
import static org.junit.Assert.*;

public class SurfacePlanTest {
    private static final Priority DUE = new Priority(new Area("world", 24, 0), 20, 0, 0);
    private static final Strip ORIGIN = new Strip(104729, 320, -61, -64);

    private static SurfacePlan fresh(SurfacePlan.Cache cache) {
        var plan = new SurfacePlan(cache, ORIGIN.seed(), ORIGIN.minX(), ORIGIN.minZ());
        for (int row = 0; row < SIZE; row++) assertEquals(row == SIZE - 1, plan.eligible(0, ORIGIN.height(), row));
        return plan;
    }

    private static void verify(SurfacePlan plan, int index, Priority priority, String expected) {
        var result = plan.select(index, priority);
        assertEquals(expected, result.reason());
        if (expected.equals("accepted")) assertTrue(result.timing().worker().startsWith("Chronos-"));
        else assertNull(result.timing());
        var input = new Strip(ORIGIN.seed(), ORIGIN.minX() + index * WIDTH, ORIGIN.height(), ORIGIN.minZ());
        var reference = new SurfaceCorners().compute(input);
        for (int column = 0; column < WIDTH; column++) {
            for (int row = 0; row < SIZE; row++) assertEquals(reference.at(column, row), result.corners().at(column, row));
        }
        assertSame(result.corners(), plan.ready(index));
    }

    @Test public void sparseMixedAndOutOfRangeDemandStayNative() {
        try (var lane = new PredictionLane(Limits.defaults(1))) {
            var cache = new SurfacePlan.Cache(lane, 1, new SurfaceCorners());
            try (var sparse = new SurfacePlan(cache, 1, 0, 0);
                 var uneven = new SurfacePlan(cache, 1, 0, 0);
                 var late = new SurfacePlan(cache, 1, 0, 0)) {
                for (int row = 0; row < SIZE * 3; row++) {
                    assertFalse(sparse.eligible(1, 10, row % 32));
                    assertFalse(uneven.eligible(1, row == 3 ? 12 : 10, row % SIZE));
                    assertFalse(late.eligible(WIDTH, 10, row % SIZE));
                }
            }
            assertEquals(0, lane.status().submitted());
        }
    }

    @Test public void onlyExactInputsReuseThePreviousSheet() {
        try (var lane = new PredictionLane(Limits.defaults(0))) {
            var cache = new SurfacePlan.Cache(lane, 0, new SurfaceCorners());
            try (var plan = fresh(cache)) {
                for (int index = 0; index < STRIPS; index++) verify(plan, index, DUE, "inline");
            }
            try (var next = new SurfacePlan(cache, ORIGIN.seed(), ORIGIN.minX(), ORIGIN.minZ())) {
                assertFalse(next.eligible(-1, ORIGIN.height(), 0));
                assertFalse(next.eligible(SIZE, ORIGIN.height(), 0));
                assertFalse(next.eligible(0, ORIGIN.height(), SIZE));
                assertFalse(next.eligible(0, ORIGIN.height() + 1, 0));
                assertTrue(next.eligible(0, ORIGIN.height(), 0));
                for (int index = 0; index < STRIPS; index++) verify(next, index, DUE, "reused");
            }
            for (var changed : new Strip[]{new Strip(4, 320, -61, -64), new Strip(104729, 319, -61, -64),
                    new Strip(104729, 320, -61, -65)}) {
                try (var next = new SurfacePlan(cache, changed.seed(), changed.minX(), changed.minZ())) {
                    assertFalse(next.eligible(0, changed.height(), 0));
                }
            }
            assertEquals(0, lane.status().submitted());
        }
    }

    @Test(timeout = 10000) public void blockedWorkerNeverDelaysOwnerOrStealsNestedDemand() throws Exception {
        for (int workers : new int[]{1, 2, 4}) {
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            int jobs = workers == 1 ? 1 : STRIPS;
            try (var lane = new PredictionLane(new Limits(workers, jobs, RESERVATION * jobs, 16, 16, Long.MAX_VALUE))) {
                var cache = new SurfacePlan.Cache(lane, workers, input -> {
                    if (input.minX() == ORIGIN.minX() + WIDTH) {
                        entered.countDown();
                        try {
                            if (!release.await(6, TimeUnit.SECONDS)) throw new IllegalStateException();
                        } catch (InterruptedException exception) {
                            throw new IllegalStateException(exception);
                        }
                    }
                    return new SurfaceCorners().compute(input);
                });
                try (var plan = fresh(cache)) {
                    verify(plan, 0, DUE, "inline");
                    assertTrue(entered.await(3, TimeUnit.SECONDS));
                    if (workers > 1) while (lane.status().completed() < STRIPS - 2 || lane.status().running() != 1) Thread.yield();
                    try (var nested = fresh(cache)) {
                        verify(nested, 0, DUE, "inline");
                        verify(nested, 1, DUE, "declined");
                    }
                    verify(plan, 1, DUE, "late");
                    for (int index = 2; index < STRIPS; index++) verify(plan, index, DUE, workers == 1 ? "declined" : "accepted");
                    assertEquals(RESERVATION, lane.status().bytes());
                    assertEquals(1, release.getCount());
                }
                release.countDown();
                while (lane.status().held() != 0) Thread.yield();
                assertEquals(0, lane.status().bytes());
            } finally { release.countDown(); }
        }
    }

    @Test(timeout = 10000) public void failedStaleExpiredAndUnusedAnswersReleaseCapacity() {
        try (var lane = new PredictionLane(new Limits(2, 12, RESERVATION * 12, 12, 12, Long.MAX_VALUE))) {
            var cache = new SurfacePlan.Cache(lane, 2, input -> {
                if (input.minX() == ORIGIN.minX() + WIDTH) throw new IllegalStateException();
                return new SurfaceCorners().compute(input);
            });
            try (var plan = fresh(cache)) {
                verify(plan, 0, DUE, "inline");
                while (lane.status().completed() < STRIPS - 1 || lane.status().running() != 0) Thread.yield();
                verify(plan, 1, DUE, "kernel-failed");
                verify(plan, 2, new Priority(DUE.area(), 21, 0, 0), "stale");
                verify(plan, 3, new Priority(new Area("other", 24, 0), 20, 0, 0), "stale");
            }
            for (int attempt = 0; attempt < 3; attempt++) {
                try (var next = fresh(new SurfacePlan.Cache(lane, 2, new SurfaceCorners()))) {
                    verify(next, 0, DUE, "inline");
                    if (attempt == 0) continue;
                    if (attempt == 1) lane.expire(21);
                    else lane.close();
                    verify(next, 1, DUE, "late");
                }
            }
            while (lane.status().held() != 0) Thread.yield();
            assertEquals(0, lane.status().bytes());
            assertEquals(0, lane.status().queue());
        }
    }
}
