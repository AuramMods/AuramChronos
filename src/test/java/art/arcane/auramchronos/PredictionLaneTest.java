package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.PredictionLane;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static art.arcane.auramchronos.api.PredictionLane.*;
import static org.junit.Assert.*;

public class PredictionLaneTest {
    private static final Source LIVE = new Source("FORAGE", Purpose.LIVE);
    private static final Source SHADOW = new Source("COOKING", Purpose.SHADOW);

    private static List<Integer> contest(PredictionLane lane, int tick, List<Integer> chunks) {
        var copies = new ArrayList<Integer>();
        var admitted = new ArrayList<Ticket<Integer, Integer>>();
        lane.collectDue(chunks, chunk -> new Priority(area(chunk).area(), tick + 1, 0, chunk, LIVE),
                (chunk, priority) -> {
                    int key = admitted.size();
                    var forecast = lane.offerForecast(key, tick, priority, 1, value -> value, () -> {
                        copies.add(chunk);
                        return chunk;
                    });
                    if (forecast != null) admitted.add(forecast.ticket());
                    return forecast;
                });
        lane.dispatch();
        for (int index = 0; index < admitted.size(); index++) assertTrue(lane.retire(index, admitted.get(index)));
        return copies;
    }

    @Test public void repeatedNearWinsCannotLockDistantChunksOutOfTheOnlySlot() {
        try (var lane = new PredictionLane(new Limits(0, 1, 100, 64, 1, Long.MAX_VALUE))) {
            var winners = new ArrayList<Integer>();
            for (int tick = 0; tick < 12; tick++) {
                winners.addAll(contest(lane, tick, List.of(200, 200, 200, 100, 2)));
            }
            assertEquals(List.of(2, 2, 2, 100, 200, 2, 2, 100, 200, 2, 2, 100), winners);
            assertEquals(12, lane.status().submitted());
            assertEquals(0, lane.status().held());
            assertEquals(Long.valueOf(48), lane.status().declined().get("jobs"));
        }
    }

    @Test public void soloWinsAndQuietIntervalsResetAreaPriority() {
        try (var lane = new PredictionLane(new Limits(0, 1, 100, 64, 1, Long.MAX_VALUE), 64)) {
            for (int tick = 1; tick <= 3; tick++) assertEquals(List.of(2), contest(lane, tick, List.of(2, 100, 200)));
            assertEquals(List.of(100), contest(lane, 4, List.of(100)));
            assertEquals(List.of(2), contest(lane, 5, List.of(100, 2)));
            assertEquals(List.of(2), contest(lane, 24, List.of(200, 2)));
            var log = lane.admissions();
            assertEquals(3, log.promoteAfter());
            assertEquals(3, log.groups().get(3).get(0).misses());
            assertEquals(0, log.groups().get(4).get(1).misses());
            assertEquals(0, log.groups().get(5).get(1).misses());
        }
    }

    @Test public void bytePressureRemembersOnlyTheLast256DeniedAreas() {
        try (var lane = new PredictionLane(new Limits(0, 8, 1, 64, 1, Long.MAX_VALUE), 512)) {
            var chunks = new ArrayList<Integer>();
            for (int chunk = 0; chunk <= 257; chunk++) chunks.add(chunk);
            assertEquals(List.of(0), contest(lane, 1, chunks));
            assertEquals(Long.valueOf(257), lane.status().declined().get("bytes"));
            assertEquals(List.of(1), contest(lane, 2, List.of(1, 2, 257)));
            var next = lane.admissions().groups().get(1);
            assertEquals(List.of(0, 1, 1), next.stream().map(Admission::misses).toList());
            assertEquals(0, lane.status().bytes());
        }
    }

    @Test public void onlyTheLosingLiveAreaInTheSameDimensionGetsCredit() {
        try (var lane = new PredictionLane(new Limits(0, 2, 100, 2, 1, Long.MAX_VALUE), 64)) {
            for (int tick = 1; tick <= 3; tick++) {
                assertEquals(List.of(2, 3), contest(lane, tick, List.of(2, 2, 3, 200, 200)));
            }
            var far = area(200).area();
            var other = new Area("elsewhere", 200, 0);
            lane.collectDue(List.of(new Priority(far, 24, 0, 1, SHADOW), new Priority(other, 24, 0, 2, LIVE),
                            new Priority(far, 24, 0, 200, LIVE), new Priority(area(2).area(), 24, 1, 999, LIVE)),
                    priority -> priority, (key, priority) -> lane.offerForecast(key, 23, priority, 1, value -> value, () -> 1));
            lane.dispatch();
            var group = lane.admissions().groups().get(3);
            assertEquals(List.of(2, 3, 1, 0), group.stream().map(Admission::arrival).toList());
            assertEquals(List.of(3, 0, 0, 0), group.stream().map(Admission::misses).toList());
            assertNotNull(group.get(0).queued());
            assertNotNull(group.get(1).queued());
            assertNull(group.get(2).queued());
        }
    }

    @Test public void invalidCapturesNeverEarnTurns() {
        try (var lane = new PredictionLane(new Limits(0, 1, 100, 64, 1, Long.MAX_VALUE), 64)) {
            for (int tick = 1; tick <= 3; tick++) {
                var denied = new Priority(area(200).area(), tick + 1, 0, 200, LIVE);
                lane.collectDue(List.of(denied), priority -> priority, (key, priority) ->
                        lane.offerForecast(key, priority.deadline() - 1, priority, 1, value -> value, () -> { throw new IllegalStateException(); }));
                lane.dispatch();
            }
            assertEquals(List.of(2), contest(lane, 4, List.of(200, 2)));
            assertEquals(0, lane.admissions().groups().get(3).get(1).misses());
            assertEquals(Long.valueOf(3), lane.status().declined().get("capture"));
        }
    }

    private static Priority shadow(int chunk) { return new Priority(area(chunk).area(), 21, 0, chunk, SHADOW); }

    @Test public void liveForecastSurvivesPressureButFinishedComparisonsYieldAcrossSites() {
        var sensor = new Priority(area(100).area(), 21, 0, 100, LIVE);
        var route = new Priority(area(5).area(), 21, 0, 5, new Source("ROUTES", Purpose.SHADOW));
        var comparison = new Priority(area(2).area(), 21, 0, 2, new Source("FORAGE", Purpose.SHADOW));
        var handles = new java.util.HashMap<Priority, Forecast<Integer, Integer>>();
        try (var lane = new PredictionLane(new Limits(0, 3, 300, 8, 3, Long.MAX_VALUE), 8)) {
            lane.collectDue(List.of(route, sensor, comparison), priority -> priority, (key, priority) -> {
                var forecast = lane.offerForecast(key, 20, priority, 100, value -> value, () -> 7);
                handles.put(key, forecast);
                return forecast;
            });
            lane.dispatch();
            assertEquals(2, lane.status().forecastHeld());
            assertEquals(200, lane.status().forecastBytes());
            assertNotNull(lane.offer(1, 21, area(7), 100, value -> value, () -> 1));
            assertNull(handles.get(route).ticket());
            assertNotNull(handles.get(comparison).ticket());
            assertNotNull(lane.offer(2, 21, area(8), 100, value -> value, () -> 2));
            assertNull(handles.get(comparison).ticket());
            assertNull(lane.offer(3, 21, area(9), 100, value -> value, () -> 3));
            assertTrue(lane.consume(sensor, handles.get(sensor).ticket()));
            assertEquals(2, lane.status().forecastYields());
            assertEquals(0, lane.status().forecastHeld());
            assertEquals(300, lane.status().bytes());
        }
        assertNull(handles.get(sensor).ticket());
    }

    @Test public void onlyImmediateLiveDemandCanTakeACompletedForecastSlot() {
        try (var lane = new PredictionLane(new Limits(0, 2, 400, 5, 2, Long.MAX_VALUE))) {
            var far = lane.offerForecast(1, 20, shadow(9), 100, value -> value, () -> 9);
            var near = lane.offerForecast(2, 20, shadow(2), 100, value -> value, () -> 2);
            var old = far.ticket();
            var timing = old.ready().timing();
            assertNull(lane.offer(1, 21, area(1), 100, value -> value, () -> 1));
            assertNull(lane.offer(3, 20, area(1), 100, value -> value, () -> 1));
            assertNull(lane.offer(3, 21, shadow(1), 100, value -> value, () -> 1));
            assertNull(lane.offer(3, 21, area(1), 401, value -> value, () -> 1));
            assertEquals(0, lane.status().forecastYields());
            assertEquals(200, lane.status().forecastBytes());
            var live = lane.offer(3, 21, area(1), 100, value -> value, () -> 1);
            assertEquals(Integer.valueOf(1), live.ready().value());
            assertNull(far.ticket());
            assertEquals(timing.end() - timing.start(), far.retiredNanos());
            assertNull(old.ready());
            assertFalse(lane.consume(1, old));
            assertEquals(Integer.valueOf(2), near.ticket().ready().value());
            assertEquals(1, lane.status().forecastYields());
            assertEquals(0, lane.status().cancelled());
            assertEquals(2, lane.status().highWater());
            assertTrue(lane.retire(3, live));
            var replacement = lane.offer(1, 21, area(9), 100, value -> value, () -> 4);
            assertFalse(lane.retire(1, old));
            assertTrue(lane.consume(1, replacement));
            lane.expire(22);
            assertNull(near.ticket());
            assertEquals(0, lane.status().held());
            assertEquals(0, lane.status().forecastHeld());
        }
    }

    @Test public void aSingleVictimMustResolveBothAreaAndBytePressure() {
        try (var lane = new PredictionLane(new Limits(0, 4, 300, 8, 1, Long.MAX_VALUE))) {
            var small = lane.offerForecast(1, 20, shadow(1), 50, value -> value, () -> 1);
            var large = lane.offerForecast(2, 20, shadow(2), 200, value -> value, () -> 2);
            assertNull(lane.offer(3, 21, area(1), 101, value -> value, () -> 3));
            assertEquals(0, lane.status().forecastYields());
            assertNotNull(lane.offer(3, 21, area(1), 25, value -> value, () -> 3));
            assertNull(small.ticket());
            assertNotNull(large.ticket());
            assertNotNull(lane.offer(4, 21, area(3), 275, value -> value, () -> 4));
            assertNull(large.ticket());
            assertEquals(300, lane.status().bytes());
            assertEquals(2, lane.status().forecastYields());
            assertNull(lane.offer(5, 21, area(4), 1, value -> value, () -> 5));
        }
    }

    @Test public void captureBudgetAndNonRevocableTicketsStayAuthoritative() {
        try (var lane = new PredictionLane(new Limits(0, 2, 200, 1, 2, Long.MAX_VALUE))) {
            var forecast = lane.offerForecast(1, 20, shadow(1), 100, value -> value, () -> 1);
            var fixed = lane.offer(2, 21, shadow(2), 100, value -> value, () -> 2);
            assertNull(lane.offer(3, 21, area(3), 100, value -> value, () -> 3));
            assertEquals(Long.valueOf(1), lane.status().declined().get("copy-budget"));
            assertTrue(lane.consume(1, forecast.ticket()));
            var due = new Priority(area(3).area(), 22, 0, 0, LIVE);
            assertNull(lane.offer(3, 22, due, 100, value -> value, () -> 3));
            assertNotNull(fixed.ready());
            assertNotNull(forecast.ticket());
            assertEquals(0, lane.status().forecastYields());
        }
    }

    @Test(timeout = 10000) public void runningAndQueuedForecastsKeepTheirReservationsUntilRetired() throws Exception {
        var started = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        var lane = new PredictionLane(Limits.defaults(1).withJobs(2));
        try {
            var running = lane.offerForecast(1, 20, shadow(1), 100, value -> hold(started, gate), () -> 1);
            var queued = lane.offerForecast(2, 20, shadow(2), 100, value -> value, () -> 2);
            lane.dispatch();
            assertTrue(started.await(3, TimeUnit.SECONDS));
            assertNull(lane.offer(3, 21, area(3), 100, value -> value, () -> { throw new AssertionError(); }));
            assertEquals(200, lane.status().forecastBytes());
            assertEquals(0, lane.status().forecastYields());
            lane.close();
            assertNull(running.ticket());
            assertNull(queued.ticket());
            assertEquals(0, lane.status().forecastHeld());
            assertEquals(100, lane.status().bytes());
        } finally {
            gate.countDown();
            lane.close();
        }
        while (lane.status().held() != 0) Thread.yield();
        assertEquals(0, lane.status().bytes());
    }

    @Test public void allFamiliesRetireBeforeTheOnlySlotGoesToLiveWork() {
        var copies = new ArrayList<String>();
        try (var lane = new PredictionLane(new Limits(0, 1, 100, 5, 1, Long.MAX_VALUE), 8)) {
            var spent = lane.offer(0, 19, new Priority(area(1).area(), 20, 0, 1, SHADOW), 100, value -> value, () -> 0);
            lane.collectDue(List.of("forecast"), name -> new Priority(area(1).area(), 21, 2, 1, SHADOW),
                    (name, priority) -> lane.offerForecast(name, 20, priority, 100, value -> value, () -> copies.add(name)));
            lane.collectDue(List.of(2, 3), chunk -> area(chunk),
                    (chunk, priority) -> lane.offerForecast(chunk, 20, priority, 100, value -> value, () -> copies.add("live" + chunk)));
            assertTrue(copies.isEmpty());
            assertTrue(lane.retire(0, spent));
            lane.dispatch();
            lane.dispatch();
            assertEquals(List.of("live2"), copies);
            assertEquals(Long.valueOf(2), lane.status().declined().get("jobs"));
            var group = lane.admissions().groups().get(0);
            assertEquals(List.of(1, 2, 0), group.stream().map(Admission::arrival).toList());
            assertEquals(List.of(LIVE, LIVE, SHADOW), group.stream().map(Admission::source).toList());
            assertNotNull(group.get(0).queued());
            assertNull(group.get(2).queued());
        }
    }

    @Test(timeout = 10000) public void mixedKernelsShareTurnsAndOnlyAdjacentPeersBatch() throws Exception {
        var order = new ArrayList<String>();
        var done = new CountDownLatch(5);
        var other = new Source("OTHER", Purpose.LIVE);
        Operations.Kernel<Integer, Boolean> first = number -> {
            order.add("first" + number);
            done.countDown();
            return true;
        };
        Operations.Kernel<String, Boolean> second = name -> {
            order.add(name);
            done.countDown();
            return true;
        };
        try (var lane = new PredictionLane(Limits.defaults(1))) {
            lane.collectDue(List.of("shadow", "near"), name -> name.equals("shadow")
                            ? new Priority(area(4).area(), 21, 0, 0, SHADOW)
                            : new Priority(area(2).area(), 21, 0, 1, other),
                    (name, priority) -> lane.offerForecast(name, 20, priority, 10, second, () -> name));
            lane.collectDue(List.of(1, 2, 3), number -> area(2),
                    (number, priority) -> lane.offerForecast(number, 20, priority, 10, first, () -> number));
            lane.dispatch();
            assertTrue(done.await(5, TimeUnit.SECONDS));
            assertEquals(List.of("near", "first1", "first2", "first3", "shadow"), order);
            assertEquals(1, lane.batches(LIVE));
            assertEquals(0, lane.batches(other));
        }
    }

    @Test(timeout = 10000) public void spentRunningWorkKeepsItsChargeAndDeclinesWithoutWaiting() throws Exception {
        var started = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        try (var lane = new PredictionLane(Limits.defaults(1).withJobs(1))) {
            var running = lane.offer(1, 19, new Priority(area(1).area(), 20, 0, 1, SHADOW), 100,
                    value -> hold(started, gate), () -> 1);
            lane.dispatch();
            assertTrue(started.await(3, TimeUnit.SECONDS));
            assertTrue(lane.retire(1, running));
            lane.collectDue(List.of(2), PredictionLaneTest::area, (chunk, priority) ->
                    lane.offerForecast(chunk, 20, priority, 10, value -> value, () -> { throw new AssertionError(); }));
            lane.dispatch();
            assertEquals(Long.valueOf(1), lane.status().declined().get("jobs"));
            assertEquals(100, lane.status().bytes());
            gate.countDown();
            while (lane.status().held() != 0) Thread.yield();
            lane.dispatch();
            assertEquals(1, lane.status().submitted());
            assertNull(running.ready());
        } finally { gate.countDown(); }
    }

    @Test public void closingDropsCollectedNoticesWithoutInvokingOwners() {
        var lane = new PredictionLane(Limits.defaults(0));
        lane.collectDue(List.of(1), PredictionLaneTest::area, (chunk, priority) -> { throw new AssertionError(); });
        lane.close();
        lane.dispatch();
        assertEquals(0, lane.status().held());
    }

    @Test public void rankBeforeChargingCopyBudgetKeepsAreaTurnsAndStableTies() {
        var limits = new Limits(0, 10, 1000, 4, 8, Long.MAX_VALUE);
        var nearby = new Area("overworld", 1, 1);
        var other = new Area("overworld", 9, 1);
        var copies = new ArrayList<Integer>();
        try (var lane = new PredictionLane(limits, 4)) {
            lane.collectDue(List.of(1, 2, 3, 4, 5, 6), index -> switch (index) {
                case 1 -> new Priority(nearby, 12, 0, 19);
                case 2, 3 -> new Priority(nearby, 12, 0, 16);
                case 4 -> new Priority(other, 12, 1, 140);
                case 5 -> new Priority(nearby, 11, 0, 22);
                default -> null;
            }, (index, priority) -> lane.offerForecast(index, 10, priority, 10, value -> value, () -> {
                copies.add(index);
                return index;
            }));
            lane.dispatch();
            assertEquals(List.of(5, 4, 2, 3), copies);
            assertEquals(Long.valueOf(1), lane.status().declined().get("copy-budget"));
            assertEquals(5, lane.admissions().dropped());
            assertTrue(lane.admissions().groups().isEmpty());
        }
    }

    @Test public void heldJobsCountTowardsTurnsAndFailedCopiesDoNotBlockFallback() {
        var limits = Limits.defaults(4).withJobs(2).withWorkers(0);
        assertEquals(2, limits.jobs());
        try (var lane = new PredictionLane(limits)) {
            var busy = new Area("nether", 0, 0);
            var quiet = new Area("overworld", 0, 0);
            assertNotNull(lane.offer(0, 10, new Priority(busy, 11, 0, 0), 1, value -> value, () -> 0));
            var calls = new ArrayList<Integer>();
            lane.collectDue(List.of(1, 2, 3), index -> new Priority(index == 1 ? busy : quiet, 11, index == 3 ? 1 : 0, index),
                    (index, priority) -> lane.offerForecast(index, 10, priority, 1, value -> value, () -> {
                        calls.add(index);
                        if (index == 3) throw new IllegalStateException();
                        return index;
                    }));
            lane.dispatch();
            assertEquals(List.of(3, 1), calls);
            assertEquals(Long.valueOf(1), lane.status().declined().get("capture"));
            assertEquals(2, lane.status().held());
            assertTrue(lane.admissions().groups().isEmpty());
            assertEquals(0, lane.admissions().dropped());
        }
    }

    @Test(timeout = 10000) public void groupedJobsRetireIndependentlyAndReleaseCapacity() throws Exception {
        var started = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        var called = new java.util.concurrent.ConcurrentLinkedQueue<Integer>();
        Operations.Kernel<Integer, Integer> kernel = input -> {
            called.add(input);
            if (input == 0) return hold(started, gate);
            if (input == 2) throw new IllegalArgumentException();
            return input;
        };
        try (var lane = new PredictionLane(new Limits(1, 8, 800, 8, 8, Long.MAX_VALUE))) {
            var tickets = new ArrayList<Ticket<Integer, Integer>>();
            for (int index = 0; index < 8; index++) {
                int value = index;
                var priority = index < 4 ? new Priority(area(1).area(), 2, 0, 1, LIVE) : area(2);
                tickets.add(lane.offer(index, 1, priority, 100, kernel, () -> value));
            }
            lane.dispatch();
            assertEquals(2, lane.batches(LIVE));
            assertTrue(started.await(3, TimeUnit.SECONDS));
            assertTrue(lane.retire(1, tickets.get(1)));
            assertTrue(lane.retire(4, tickets.get(4)));
            assertEquals(600, lane.status().bytes());
            assertEquals(6, lane.status().held());
            assertNull(tickets.get(3).ready());
            gate.countDown();
            while (tickets.get(5).ready() == null || tickets.get(7).ready() == null) Thread.yield();
            assertFalse(called.contains(1));
            assertFalse(called.contains(4));
            assertEquals("kernel-failed", tickets.get(2).ready().failure());
            assertEquals(Integer.valueOf(3), tickets.get(3).ready().value());
            assertTrue(lane.consume(5, tickets.get(5)));
            lane.expire(22);
            while (lane.status().held() != 0) Thread.yield();
            assertEquals(0, lane.status().bytes());
        } finally { gate.countDown(); }
    }

    @Test(timeout = 10000) public void expiredBatchesFreeSlotsBeforeTheWorkerCanDrainThem() throws Exception {
        var started = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        var calls = new java.util.concurrent.ConcurrentLinkedQueue<Integer>();
        Operations.Kernel<Integer, Integer> kernel = value -> {
            calls.add(value);
            return value == 0 ? hold(started, gate) : value;
        };
        try (var lane = new PredictionLane(new Limits(1, 8, 800, 8, 8, Long.MAX_VALUE))) {
            for (int index = 0; index < 8; index++) {
                int value = index;
                lane.offer(index, 1, area(1), 100, kernel, () -> value);
            }
            lane.dispatch();
            assertEquals(2, lane.batches(LIVE));
            assertTrue(started.await(3, TimeUnit.SECONDS));
            lane.expire(22);
            var state = lane.status();
            assertEquals(8, state.expired());
            assertEquals(1, state.held());
            assertEquals(100, state.bytes());
            assertEquals(0, state.queue());
            var urgent = lane.offer(0, 22, new Priority(area(2).area(), 22, 0, 0), 700, kernel, () -> 42);
            assertNotNull(urgent);
            lane.dispatch();
            gate.countDown();
            while (urgent.ready() == null) Thread.yield();
            assertEquals(List.of(0, 42), List.copyOf(calls));
            assertTrue(lane.consume(0, urgent));
            lane.retire(0, urgent);
            while (lane.status().held() != 0) Thread.yield();
            assertEquals(0, lane.status().bytes());
        } finally { gate.countDown(); }
    }

    @Test(timeout = 10000) public void groupingPreservesCrossChunkPriorityRounds() throws Exception {
        var order = new ArrayList<Integer>();
        var done = new CountDownLatch(6);
        Operations.Kernel<Integer, Integer> kernel = value -> {
            order.add(value);
            done.countDown();
            return value;
        };
        try (var lane = new PredictionLane(new Limits(1, 6, 600, 6, 6, Long.MAX_VALUE))) {
            for (int index : List.of(1, 2, 3, 4, 5, 6)) {
                lane.offer(index, 1, area(index < 5 ? 1 : 2), 100, kernel, () -> index);
            }
            lane.dispatch();
            assertTrue(done.await(5, TimeUnit.SECONDS));
            assertEquals(List.of(1, 5, 2, 6, 3, 4), order);
        }
    }

    @Test(timeout = 10000) public void cancellingBatchHeadYieldsToAnotherChunksFirstTurn() throws Exception {
        var started = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        var done = new CountDownLatch(2);
        var order = new ArrayList<Integer>();
        Operations.Kernel<Integer, Integer> kernel = value -> {
            order.add(value);
            done.countDown();
            return value;
        };
        try (var lane = new PredictionLane(new Limits(1, 4, 400, 4, 4, Long.MAX_VALUE))) {
            lane.offer(0, 1, area(3), 100, value -> hold(started, gate), () -> 0);
            lane.dispatch();
            assertTrue(started.await(3, TimeUnit.SECONDS));
            var head = lane.offer(1, 1, area(1), 100, kernel, () -> 1);
            lane.offer(2, 1, area(1), 100, kernel, () -> 2);
            lane.dispatch();
            assertEquals(1, lane.batches(LIVE));
            lane.offer(3, 1, area(2), 100, kernel, () -> 3);
            lane.dispatch();
            assertTrue(lane.retire(1, head));
            gate.countDown();
            assertTrue(done.await(3, TimeUnit.SECONDS));
            assertEquals(List.of(3, 2), order);
        } finally { gate.countDown(); }
    }

    @Test(timeout = 10000) public void closeReleasesUnclaimedMembersOfRunningAndQueuedBatches() throws Exception {
        var started = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        var calls = new java.util.concurrent.ConcurrentLinkedQueue<Integer>();
        Operations.Kernel<Integer, Integer> kernel = value -> {
            calls.add(value);
            return value == 0 ? hold(started, gate) : value;
        };
        var lane = new PredictionLane(new Limits(1, 8, 800, 8, 8, Long.MAX_VALUE));
        try {
            var first = lane.offer(0, 1, area(1), 100, kernel, () -> 0);
            for (int index = 1; index < 8; index++) {
                int value = index;
                lane.offer(index, 1, area(1), 100, kernel, () -> value);
            }
            lane.dispatch();
            assertEquals(2, lane.batches(LIVE));
            assertTrue(started.await(3, TimeUnit.SECONDS));
            lane.close();
            assertEquals(1, lane.status().held());
            assertEquals(100, lane.status().bytes());
            assertEquals(0, lane.status().queue());
            gate.countDown();
            while (lane.status().held() != 0) Thread.yield();
            assertEquals(0, lane.status().bytes());
            assertNull(first.ready());
            assertEquals(List.of(0), List.copyOf(calls));
        } finally {
            gate.countDown();
            lane.close();
        }
    }

    @Test public void cacheYieldsOnPressure() {
        try (var lane = new PredictionLane(new Limits(0, 2, 200, 10, 1, Long.MAX_VALUE))) {
            var first = lane.offer(1, 1, area(1), 100, value -> value, () -> 1);
            assertTrue(lane.consume(1, first));
            assertTrue(lane.consume(1, first));
            assertNull(lane.offer(2, 1, area(1), 100, value -> value, () -> 2));
            assertFalse(lane.retain(1, first, 41));
            lane.retire(1, first);
            var other = lane.offer(2, 1, area(1), 100, value -> value, () -> 2);
            assertTrue(lane.retain(2, other, 41));
            assertNotNull(lane.offer(3, 1, area(2), 100, value -> value, () -> 3));
            assertNull(lane.offer(4, 1, area(3), 100, value -> value, () -> 4));
            assertFalse(lane.retain(2, other, 61));
            lane.retire(2, other);
            assertNotNull(lane.offer(4, 1, area(3), 100, value -> value, () -> 4));
        }
    }

    @Test(timeout = 5000) public void workersDoNotInheritOwnerContext() {
        var context = new InheritableThreadLocal<String>();
        context.set("owner");
        try (var lane = new PredictionLane(Limits.defaults(1))) {
            var job = lane.offer(1, 1, area(1), 100, input -> context.get() == null, () -> 1);
            lane.dispatch();
            while (job.ready() == null) Thread.yield();
            assertTrue(job.ready().value());
        } finally { context.remove(); }
    }

    @Test public void cacheKeepsTheReservationButNotAnOldSlot() {
        try (var lane = new PredictionLane(Limits.defaults(0))) {
            var job = lane.offer(1, 1, area(1), 100, input -> input, () -> 123);
            assertFalse(lane.retain(2, job, 41));
            assertTrue(lane.retain(1, job, 41));
            assertFalse(lane.retain(1, job, 41));
            assertTrue(job.cached());
            lane.expire(41);
            assertEquals(100, lane.status().bytes());
            lane.expire(42);
            assertEquals(0, lane.status().bytes());
            assertFalse(lane.retain(1, job, 61));
        }
    }
    private static Priority area(int chunk) { return new Priority(new Area("test", chunk, 0), 21, 0, chunk, LIVE); }
    private static int hold(CountDownLatch entered, CountDownLatch gate) {
        entered.countDown();
        try {
            if (!gate.await(5, TimeUnit.SECONDS)) throw new IllegalStateException();
        } catch (InterruptedException exception) { throw new AssertionError(exception); }
        return 1;
    }

    @Test(timeout = 10000) public void reverseCompletionCancelAndStop() throws Exception {
        var both = new CountDownLatch(2);
        var first = new CountDownLatch(1);
        var second = new CountDownLatch(1);
        var lane = new PredictionLane(new Limits(2, 2, 200, 3, 1, Long.MAX_VALUE));
        var slow = lane.offer(1, 1, area(1), 100, input -> hold(both, first), () -> 1);
        var fast = lane.offer(2, 1, area(2), 100, input -> hold(both, second), () -> 2);
        lane.dispatch();
        assertTrue(both.await(3, TimeUnit.SECONDS));
        assertNull(lane.offer(3, 1, area(3), 50, input -> input, () -> { throw new AssertionError(); }));
        second.countDown();
        while (fast.ready() == null) Thread.yield();
        assertNull(slow.ready());
        assertTrue(lane.retire(2, fast));
        assertFalse(lane.retire(2, fast));
        lane.close();
        assertTrue(lane.status().bytes() >= 100);
        first.countDown();
        while (lane.status().held() != 0) Thread.yield();
        assertNull(slow.ready());
        assertEquals(0, lane.status().bytes());
    }

    @Test public void limitsAndFailures() {
        try (var lane = new PredictionLane(new Limits(0, 3, 100, 3, 1, Long.MAX_VALUE))) {
            assertNull(lane.offer(1, 1, area(1), 1, input -> input, () -> { throw new IllegalArgumentException(); }));
            var job = lane.offer(1, 1, area(1), 80, input -> { throw new IllegalArgumentException(); }, () -> 5);
            assertEquals("kernel-failed", job.ready().failure());
            assertNull(lane.offer(1, 1, area(1), 5, input -> input, () -> 5));
            assertNull(lane.offer(2, 1, area(1), 5, input -> input, () -> 5));
            assertNull(lane.offer(2, 1, area(2), 21, input -> input, () -> 5));
            assertNotNull(lane.offer(2, 1, area(2), 10, input -> input, () -> 5));
            assertNull(lane.offer(3, 1, area(3), 5, input -> input, () -> 5));
            assertEquals(5, lane.status().declined().size());
            lane.expire(22);
            assertEquals(0, lane.status().bytes());
            assertNull(job.ready());
        }
    }

    @Test(timeout = 10000) public void fairDispatchAndDependencyPriority() throws Exception {
        var order = new ArrayList<Integer>();
        var done = new CountDownLatch(4);
        try (var lane = new PredictionLane(new Limits(1, 4, 100, 4, 4, Long.MAX_VALUE))) {
            for (int index : List.of(1, 2, 3, 4)) {
                var priority = index == 4 ? new Priority(area(4).area(), 21, 2, 999) : area(index == 2 ? 1 : index);
                lane.offer(index, 1, priority, 10, value -> {
                    order.add(value);
                    done.countDown();
                    return value;
                }, () -> index);
            }
            lane.dispatch();
            assertTrue(done.await(5, TimeUnit.SECONDS));
            assertEquals(List.of(4, 1, 3, 2), order);
        }
    }
}
