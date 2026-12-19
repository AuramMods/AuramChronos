package art.arcane.auramchronos;

import art.arcane.auramchronos.api.DistanceOrder;
import art.arcane.auramchronos.api.GroundHazards;
import art.arcane.auramchronos.api.PredictionLane;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static art.arcane.auramchronos.GroundProducts.*;
import static art.arcane.auramchronos.api.PredictionLane.*;
import static org.junit.Assert.*;

public class GroundProductsTest {
    private static final Revision SOURCE = new Revision(1, 2, 3, 4);
    private static final Tile HOME = new Tile(new Area("test", -1, 3), 96);
    private static final Tile AWAY = new Tile(new Area("test", 1, 3), 96);

    private static GroundHazards.Patch patch() { return new GroundHazards.Patch(address -> GroundHazards.AIR); }

    @Test public void poolSizeAloneNeverReservesTerrainTickets() {
        for (int workers : new int[]{0, 1, 2, 4}) {
            assertFalse(Chronos.groundTables(false, false, workers, Chronos.Mode.OFF));
            assertTrue(Chronos.groundTables(true, false, workers, Chronos.Mode.OFF));
            assertEquals(workers > 0, Chronos.groundTables(false, true, workers, Chronos.Mode.OFF));
            assertFalse(Chronos.groundTables(false, true, workers, Chronos.Mode.SHADOW));
        }
    }

    @Test(timeout = 5000) public void demandDispatchDoesNotStartOtherSites() {
        try (var lane = new PredictionLane(Limits.defaults(1))) {
            var cache = new GroundProducts(lane, new GroundHazards(), 0);
            var other = lane.offer("other", 1, new Priority(AWAY.area(), 2, 0, 0), 100, input -> input, () -> 1);
            var terrain = cache.offer(HOME, SOURCE, 1, 1, 0, GroundProductsTest::patch);
            cache.dispatch();
            while (terrain.ticket.ready() == null) Thread.yield();
            assertTrue(cache.use(terrain, 2, 1));
            assertNull(other.ready());
            assertEquals(1, lane.status().queue());
            lane.dispatch();
            while (other.ready() == null) Thread.yield();
            assertTrue(lane.consume("other", other));
        }
    }

    @Test public void burstAdmissionIsBoundedAndForgetsColdDemand() {
        try (var lane = new PredictionLane(Limits.defaults(0))) {
            var cache = new GroundProducts(lane, new GroundHazards(), 0);
            for (int tick = 1; tick <= 10; tick++) assertFalse(cache.hot(HOME, tick));
            for (int index = 0; index < 17; index++) {
                var tile = new Tile(new Area("test", index, 0), 96);
                for (int demand = 1; demand <= 12; demand++) {
                    assertEquals(index < 16 && demand == 8, cache.hot(tile, 11));
                }
            }
            assertEquals(0, lane.status().submitted());
        }
    }

    @Test public void sensorAndTerrainSharePressureButNotInvalidation() {
        try (var lane = new PredictionLane(new Limits(0, 2, 2 * RESERVATION, 8, 2, Long.MAX_VALUE))) {
            var cache = new GroundProducts(lane, new GroundHazards(), 0);
            var observer = new DistanceOrder.Point(1, 0, 0, 0);
            var input = new DistanceOrder.Input(observer, List.of(new DistanceOrder.Point(2, 1, 0, 0), observer));
            var order = lane.offer("items", 1, new Priority(HOME.area(), 21, 0, 0), RESERVATION,
                    new DistanceOrder(), () -> input);
            var tile = cache.offer(HOME, SOURCE, 1, 1, 0, GroundProductsTest::patch);
            assertTrue(cache.use(tile, 2, 2));
            assertNull(cache.offer(AWAY, SOURCE, 2, 3, 0, () -> { throw new AssertionError(); }));
            cache.invalidate(null, 2);
            assertTrue(lane.consume("items", order));
            assertEquals(1, order.ready().value().index(0));
            assertNotNull(cache.offer(AWAY, SOURCE, 3, 4, 0, GroundProductsTest::patch));
            lane.retire("items", order);
            cache.invalidate(null, 3);
            assertEquals(0, lane.status().bytes());
        }
    }

    @Test public void editRetiresHaloButNotIndependentTile() {
        try (var lane = new PredictionLane(Limits.defaults(0))) {
            var cache = new GroundProducts(lane, new GroundHazards(), 4);
            var home = cache.offer(HOME, SOURCE, 1, 1, 0, GroundProductsTest::patch);
            var away = cache.offer(AWAY, SOURCE, 2, 2, 0, GroundProductsTest::patch);
            assertTrue(cache.use(home, 1, 2));
            assertTrue(cache.use(home, 1, 2));
            assertTrue(cache.use(home, 2, 2));
            assertEquals(1L, cache.snapshot().get("reused"));
            cache.edit(HOME.area(), 95, 2);
            assertFalse(cache.use(home, 3, 2));
            assertTrue(cache.use(away, 3, 2));
            assertTrue(cache.exhausted(AWAY, 2));
            assertFalse(cache.exhausted(AWAY, 3));
            assertTrue(cache.use(away, 4, 322));
            assertFalse(cache.use(away, 5, 323));
            cache.expire(323);
            assertEquals(0, lane.status().bytes());
        }
    }

    @Test(timeout = 5000) public void lateCompletionCannotPublishIntoReplacement() throws InterruptedException {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var old = patch();
        var kernel = new GroundHazards();
        try (var lane = new PredictionLane(new Limits(2, 2, RESERVATION * 2, 8, 2, Long.MAX_VALUE))) {
            var cache = new GroundProducts(lane, input -> {
                if (input == old) {
                    started.countDown();
                    try { release.await(); } catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
                }
                return kernel.compute(input);
            }, 2);
            var first = cache.offer(HOME, SOURCE, 1, 1, 0, () -> old);
            lane.dispatch();
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertFalse(cache.use(first, 2, 2));
            cache.invalidate(HOME.area(), 2);
            var fresh = cache.offer(HOME, new Revision(5, 6, 7, 8), 2, 2, 0, GroundProductsTest::patch);
            lane.dispatch();
            while (fresh.ticket.ready() == null) Thread.yield();
            assertTrue(cache.use(fresh, 3, 3));
            assertNull(cache.offer(AWAY, SOURCE, 3, 3, 0, () -> { throw new AssertionError(); }));
            release.countDown();
            while (lane.status().held() != 1) Thread.yield();
            assertFalse(cache.use(first, 4, 4));
            assertSame(fresh, cache.get(HOME));
            cache.invalidate(null, 4);
            assertEquals(0, lane.status().held());
        } finally { release.countDown(); }
    }

    @Test public void boundedAttemptsFailureAndChurn() {
        try (var lane = new PredictionLane(new Limits(0, 256, 1 << 20, 64, 64, Long.MAX_VALUE))) {
            var cache = new GroundProducts(lane, input -> { throw new IllegalArgumentException(); }, 4);
            for (int tick = 1; tick <= 20; tick++) {
                for (int index = 0; index < 100; index++) {
                    var tile = new Tile(new Area("test", tick, index), 96);
                    var job = cache.offer(tile, SOURCE, tick, tick, 0, GroundProductsTest::patch);
                    if (index < 16) assertFalse(cache.use(job, tick, tick)); else assertNull(job);
                    assertNull(cache.offer(tile, SOURCE, tick, tick, 0, () -> { throw new AssertionError(); }));
                }
            }
            assertEquals(96, lane.status().held());
            assertEquals(316L, cache.snapshot().get("droppedJobs"));
            cache.invalidate(null, 21);
            assertEquals(0, lane.status().bytes());
        }
    }
}
