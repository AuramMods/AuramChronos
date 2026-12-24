package art.arcane.auramchronos.api;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.Assert.*;

public class CrewTest {
    private static final class Job extends Crew.Task {
        final int age;
        final Runnable work;
        final AtomicInteger runs = new AtomicInteger();
        Job(int age, Runnable work) {
            this.age = age;
            this.work = work;
        }
        @Override public void run() {
            runs.incrementAndGet();
            work.run();
        }
    }

    private static Crew crew(int workers) { return new Crew(workers, (left, right) -> Integer.compare(((Job) left).age, ((Job) right).age)); }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue("Workers stopped picking up work", latch.await(20, TimeUnit.SECONDS));
        } catch (InterruptedException problem) {
            throw new AssertionError(problem);
        }
    }

    @Test public void everyTaskRunsOnceOrIsTakenBackOnce() {
        for (int workers = 1; workers <= 4; workers++) {
            var crew = crew(workers);
            var jobs = new ArrayList<Job>();
            int back = 0;
            for (int index = 0; index < 20_000; index++) {
                var job = new Job(index, () -> {});
                jobs.add(job);
                crew.execute(job, job, index % 5 == 0);
                if (index % 3 == 0 && crew.remove(jobs.get(index / 2))) back++;
            }
            var last = new CountDownLatch(2);
            for (boolean urgent : new boolean[]{true, false}) {
                var job = new Job(Integer.MAX_VALUE, last::countDown);
                crew.execute(job, job, urgent);
            }
            await(last);
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            while ((crew.queued() > 0 || crew.active() > 0) && System.nanoTime() < until) Thread.onSpinWait();
            int ran = 0;
            for (var job : jobs) {
                assertTrue(job.runs.get() <= 1);
                ran += job.runs.get();
            }
            assertEquals(jobs.size(), ran + back);
            assertEquals(0, crew.queued());
            crew.close();
        }
    }

    @Test public void aTaskCanGetANewPlaceAfterItWasTakenBack() {
        var crew = crew(1);
        var gate = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        var blocker = new Job(0, () -> { started.countDown(); await(gate); });
        crew.execute(blocker, blocker, false);
        await(started);
        var done = new CountDownLatch(1);
        var job = new Job(1, done::countDown);
        crew.execute(job, job, false);
        assertTrue(crew.remove(job));
        assertFalse(crew.remove(job));
        crew.execute(job, job, false);
        gate.countDown();
        await(done);
        assertEquals(1, job.runs.get());
        assertFalse(crew.remove(job));
        crew.close();
    }

    @Test public void factoryWorkNeverTakesTheLastSeat() {
        var crew = crew(3);
        var gate = new CountDownLatch(1);
        var started = new CountDownLatch(2);
        for (int index = 0; index < 8; index++) {
            var job = new Job(index, () -> { started.countDown(); await(gate); });
            crew.execute(job, job, false);
        }
        await(started);
        var played = new CountDownLatch(1);
        var play = new Job(99, played::countDown);
        crew.execute(play, play, true);
        await(played);
        assertEquals(2, crew.active());
        gate.countDown();
        crew.close();
    }

    // A worker can lose its core while it holds the lock. The server must get through everything it does regardless.
    @Test(timeout = 20_000) public void theServerNeverWaitsForAWorker() throws Exception {
        var crew = crew(2);
        var field = Crew.class.getDeclaredField("lock");
        field.setAccessible(true);
        var lock = (ReentrantLock) field.get(crew);
        var ran = new CountDownLatch(1);
        var job = new Job(0, ran::countDown);
        var dropped = new Job(1, () -> {});
        lock.lock();
        try {
            var server = new Thread(() -> {
                crew.execute(job, job, true);
                crew.execute(dropped, dropped, false);
                assertTrue(crew.remove(dropped));
                assertEquals(1, crew.queued());
                crew.active();
                crew.depth();
            });
            server.start();
            server.join(10_000);
            assertFalse("The server waited for the workers' lock", server.isAlive());
            assertEquals(List.of(0, 0), List.of(job.runs.get(), dropped.runs.get()));
        } finally {
            lock.unlock();
        }
        await(ran);
        crew.close();
        assertEquals(0, dropped.runs.get());
    }
}
