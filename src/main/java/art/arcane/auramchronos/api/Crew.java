package art.arcane.auramchronos.api;

import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/** Worker threads with a seat held back for players and nearby mobs. */
final class Crew {
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition ready = lock.newCondition();
    private final PriorityQueue<Runnable> play, background;
    private final int seats;
    private int occupied, active;
    private long taskNanos = 100_000;
    private boolean closed;

    Crew(int workers, Comparator<Runnable> order) {
        play = new PriorityQueue<>(11, order);
        background = new PriorityQueue<>(11, order);
        // A lone worker takes play first and relies on short batches. Otherwise one worker never starts factory work.
        seats = Math.max(1, workers - 1);
        for (int index = 1; index <= workers; index++) {
            var thread = new Thread(null, this::work, "Chronos-" + index, 0, false);
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            thread.start();
        }
    }

    void execute(Runnable task, boolean urgent) {
        lock.lock();
        try {
            if (closed) return;
            (urgent ? play : background).add(task);
            ready.signal();
        } finally {
            lock.unlock();
        }
    }

    boolean remove(Runnable task) {
        lock.lock();
        try {
            return play.remove(task) || background.remove(task);
        } finally {
            lock.unlock();
        }
    }

    int queued() {
        lock.lock();
        try {
            return play.size() + background.size();
        } finally {
            lock.unlock();
        }
    }

    int active() {
        lock.lock();
        try {
            return active;
        } finally {
            lock.unlock();
        }
    }

    /** Background tasks to keep per worker: about two turns of work, so answers never wait behind a long line. */
    int depth() {
        lock.lock();
        try {
            return (int) Math.max(2, Math.min(64, 100_000_000 / taskNanos));
        } finally {
            lock.unlock();
        }
    }

    void close() {
        lock.lock();
        try {
            closed = true;
            play.clear();
            background.clear();
            ready.signalAll();
        } finally {
            lock.unlock();
        }
    }

    private void work() {
        while (true) {
            Runnable task;
            boolean urgent;
            lock.lock();
            try {
                while (play.isEmpty() && (background.isEmpty() || occupied >= seats)) {
                    if (closed) return;
                    ready.awaitUninterruptibly();
                }
                urgent = !play.isEmpty();
                task = (urgent ? play : background).poll();
                active++;
                if (!urgent) occupied++;
            } finally {
                lock.unlock();
            }
            long start = System.nanoTime();
            try {
                perform(task, urgent);
            } finally {
                long spent = System.nanoTime() - start;
                lock.lock();
                try {
                    active--;
                    if (!urgent) {
                        occupied--;
                        taskNanos = Math.max(1, taskNanos + (spent - taskNanos) / 8);
                        if (!background.isEmpty()) ready.signal();
                    }
                } finally {
                    lock.unlock();
                }
            }
        }
    }

    private void perform(Runnable task, boolean urgent) { task.run(); }
}
