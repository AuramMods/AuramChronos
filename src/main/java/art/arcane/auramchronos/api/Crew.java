package art.arcane.auramchronos.api;

import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Worker threads with a seat held back for players and nearby mobs. Workers share a lock to sort what is waiting. The
 * server thread never takes it, because a worker can lose its core at any moment and would keep the lock while it waits.
 */
final class Crew {
    /** Something to run. It remembers its latest place in line, so the thread that queued it can take it back. */
    abstract static class Task implements Runnable {
        private Place place;
    }

    /** One place in line. Whoever claims it first, a worker or the thread that queued it, has the task. */
    private static final class Place extends AtomicBoolean {
        private final Task task;
        private final Runnable rank;
        private final boolean urgent;
        Place(Task task, Runnable rank, boolean urgent) {
            this.task = task;
            this.rank = rank;
            this.urgent = urgent;
        }
        private boolean claim() { return compareAndSet(false, true); }
    }

    private final ConcurrentLinkedQueue<Place> arriving = new ConcurrentLinkedQueue<>();
    private final Semaphore calls = new Semaphore(0);
    private final AtomicInteger queued = new AtomicInteger(), active = new AtomicInteger();
    private final int workers, seats;
    private volatile long taskNanos = 100_000;
    private volatile boolean closed;

    // Only workers touch these, and only with the lock.
    private final ReentrantLock lock = new ReentrantLock();
    private final PriorityQueue<Place> play, background;
    private int occupied;

    Crew(int workers, Comparator<Runnable> order) {
        this.workers = workers;
        play = new PriorityQueue<>(11, Comparator.comparing(place -> place.rank, order));
        background = new PriorityQueue<>(11, Comparator.comparing(place -> place.rank, order));
        // A lone worker takes play first and relies on short batches. Otherwise one worker never starts factory work.
        seats = Math.max(1, workers - 1);
        for (int index = 1; index <= workers; index++) {
            var thread = new Thread(null, this::work, "Chronos-" + index, 0, false);
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            thread.start();
        }
    }

    /** Queues a task. The rank decides its order and must not change while it waits. */
    void execute(Task task, Runnable rank, boolean urgent) {
        if (closed) return;
        task.place = new Place(task, rank, urgent);
        queued.incrementAndGet();
        arriving.add(task.place);
        calls.release();
    }

    /** Takes a task back. False when a worker already has it. Call this on the thread that queued it. */
    boolean remove(Task task) {
        if (task.place == null || !task.place.claim()) return false;
        queued.decrementAndGet();
        return true;
    }

    int queued() { return queued.get(); }
    int active() { return active.get(); }

    /** Background tasks to keep per worker: about two turns of work, so answers never wait behind a long line. */
    int depth() { return (int) Math.max(2, Math.min(64, 100_000_000 / taskNanos)); }

    void close() {
        closed = true;
        arriving.clear();
        queued.set(0);
        calls.release(workers);
    }

    private Place next() {
        lock.lock();
        try {
            for (var place = arriving.poll(); place != null; place = arriving.poll()) (place.urgent ? play : background).add(place);
            while (!closed) {
                boolean urgent = !play.isEmpty();
                if (!urgent && (background.isEmpty() || occupied >= seats)) return null;
                var place = (urgent ? play : background).poll();
                if (!place.claim()) continue;
                queued.decrementAndGet();
                active.incrementAndGet();
                if (!urgent) occupied++;
                return place;
            }
            return null;
        } finally {
            lock.unlock();
        }
    }

    // Every task calls one worker. A worker that finishes looks for more before it rests, so a full seat never strands work.
    private void work() {
        while (!closed) {
            var place = next();
            if (place == null) {
                calls.acquireUninterruptibly();
                continue;
            }
            long start = System.nanoTime();
            try {
                perform(place.task, place.urgent);
            } finally {
                active.decrementAndGet();
                if (!place.urgent) leave(System.nanoTime() - start);
            }
        }
    }

    private void leave(long spent) {
        lock.lock();
        try {
            occupied--;
            taskNanos = Math.max(1, taskNanos + (spent - taskNanos) / 8);
        } finally {
            lock.unlock();
        }
    }

    private void perform(Runnable task, boolean urgent) { task.run(); }
}
