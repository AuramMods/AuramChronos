package art.arcane.auramchronos.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.lang.management.ManagementFactory;
import java.util.function.Supplier;

public final class PredictionLane implements AutoCloseable {
    public record Limits(int workers, int jobs, int bytes, int batch, int areaJobs, long copyNanos) {
        public Limits {
            if (workers < 0 || workers > 32 || jobs < 1 || jobs > 4096 || bytes < 1 || batch < 1
                    || areaJobs < 1 || copyNanos < 1) throw new IllegalArgumentException("Invalid prediction limits");
        }

        public static Limits defaults(int workers) {
            return new Limits(workers, 256, 16 << 20, 64, 64, 2_000_000);
        }
    }

    public record Area(String dimension, int chunkX, int chunkZ) {}
    public record Priority(Area area, int deadline, int inherited, double distance) {}
    public record Timing(int submitted, int deadline, long queued, long start, long end, String worker) {}
    public record Answer<Result>(Result value, Timing timing, String failure) {}
    public record Status(int workers, int held, int bytes, int queue, int running, long copiedNanos,
                         int highWater, long submitted, long expired, long cancelled, Map<String, Long> declined,
                         long completed, long queueNanos, long kernelNanos, Long kernelCpu, Long unusedCpu) {}

    private static final class Capacity {
        final AtomicInteger held = new AtomicInteger(), bytes = new AtomicInteger();
        final LongAdder completed = new LongAdder(), queue = new LongAdder(), elapsed = new LongAdder(),
                cpu = new LongAdder(), used = new LongAdder();
        final java.lang.management.ThreadMXBean meter = ManagementFactory.getThreadMXBean();
        final boolean metered = meter.isCurrentThreadCpuTimeSupported() && meter.isThreadCpuTimeEnabled();
    }

    public static final class Ticket<Input, Result> implements Runnable, Comparable<Ticket<?, ?>> {
        private static final Comparator<Ticket<?, ?>> ORDER = Comparator
                .comparingLong((Ticket<?, ?> job) -> Math.min((long) job.priority.deadline, job.tick + 4L))
                .thenComparingInt(job -> job.round)
                .thenComparing(Comparator.comparingInt((Ticket<?, ?> job) -> job.priority.inherited).reversed())
                .thenComparingDouble(job -> job.priority.distance).thenComparingLong(job -> job.serial);
        private final Capacity capacity;
        private final AtomicInteger shares = new AtomicInteger(2);
        private final AtomicBoolean started = new AtomicBoolean();
        private final int bytes, tick, round;
        private final long serial, queued = System.nanoTime();
        private final Priority priority;
        private int deadline;
        private final Operations.Behavior<Input, Result> kernel;
        private final Input input;
        private volatile Answer<Result> answer;
        private volatile boolean retired;
        private boolean consumed;
        private long cpu;

        private Ticket(Capacity capacity, int bytes, int tick, int round, long serial, Priority priority,
                       Operations.Behavior<Input, Result> kernel, Input input) {
            this.capacity = capacity;
            this.bytes = bytes;
            this.tick = tick;
            this.round = round;
            this.serial = serial;
            this.priority = priority;
            deadline = priority.deadline;
            this.kernel = kernel;
            this.input = input;
        }

        public Input input() { return input; }
        public Priority priority() { return priority; }
        public int deadline() { return deadline; }
        public boolean cached() { return deadline != priority.deadline; }
        public int tick() { return tick; }
        public Answer<Result> ready() { return retired ? null : answer; }
        @Override public int compareTo(Ticket<?, ?> other) { return ORDER.compare(this, other); }

        private void release() {
            if (shares.decrementAndGet() == 0) {
                capacity.bytes.addAndGet(-bytes);
                capacity.held.decrementAndGet();
            }
        }

        @Override public void run() {
            if (!started.compareAndSet(false, true)) return;
            try {
                if (retired) return;
                long before = capacity.metered ? capacity.meter.getCurrentThreadCpuTime() : 0;
                long start = System.nanoTime();
                Result value = null;
                String failure = null;
                try {
                    value = kernel.compute(input);
                    if (value == null) failure = "empty-result";
                } catch (RuntimeException exception) {
                    failure = "kernel-failed";
                }
                var timing = new Timing(tick, priority.deadline, queued, start, System.nanoTime(), Thread.currentThread().getName());
                cpu = capacity.metered ? Math.max(0, capacity.meter.getCurrentThreadCpuTime() - before) : 0;
                capacity.cpu.add(cpu);
                capacity.queue.add(start - queued);
                capacity.elapsed.add(timing.end - start);
                capacity.completed.increment();
                answer = new Answer<>(value, timing, failure);
            } finally {
                release();
            }
        }
    }

    private final Thread owner = Thread.currentThread();
    private record Group(Area area, int deadline, int inherited) {}
    private record Batch(ArrayList<Ticket<?, ?>> tickets) implements Runnable {
        @Override public void run() {
            for (int index = 0; index < tickets.size(); index++) tickets.set(index, null).run();
        }
    }

    private static Ticket<?, ?> first(Runnable task) {
        return task instanceof Batch batch ? batch.tickets.get(0) : (Ticket<?, ?>) task;
    }
    private final Limits limits;
    private final Capacity capacity = new Capacity();
    private final Map<Object, Ticket<?, ?>> held = new HashMap<>();
    private final Map<Area, Integer> areas = new HashMap<>();
    private final Map<String, Long> declined = new HashMap<>();
    private final ArrayList<Ticket<?, ?>> staged = new ArrayList<>();
    private final java.util.Set<Area> crowded = new java.util.HashSet<>();
    private final ThreadPoolExecutor executor;
    private long copied, totalCopied, submitted, expired, cancelled;
    private int frame, admitted, highWater;
    private boolean closed, saturated;

    public PredictionLane(Limits limits) {
        this.limits = limits;
        var sequence = new AtomicInteger();
        executor = limits.workers == 0 ? null : new ThreadPoolExecutor(limits.workers, limits.workers,
                0, TimeUnit.SECONDS, new PriorityBlockingQueue<>(11, Comparator.comparing(PredictionLane::first)), task -> {
                    var thread = new Thread(null, task, "Chronos-" + sequence.incrementAndGet(), 0, false);
                    thread.setDaemon(true);
                    thread.setPriority(Thread.MIN_PRIORITY);
                    return thread;
                });
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Not lane owner");
    }

    private <Input, Result> Ticket<Input, Result> decline(String reason) {
        declined.merge(reason, 1L, Long::sum);
        return null;
    }

    public <Input, Result> Ticket<Input, Result> offer(Object key, int tick, Priority priority, int bytes,
            Operations.Behavior<Input, Result> kernel, Supplier<Input> capture) {
        checkOwner();
        if (closed) return decline("closed");
        if (held.containsKey(key)) return decline("duplicate");
        if (tick != frame) {
            frame = tick;
            copied = admitted = 0;
        }
        if (priority.deadline < tick) return decline("late");
        if (admitted >= limits.batch || copied >= limits.copyNanos) return decline("copy-budget");
        if (capacity.held.get() >= limits.jobs) {
            saturated = true;
            return decline("jobs");
        }
        if (bytes < 1 || bytes > limits.bytes) return decline("bytes");
        if (bytes > limits.bytes - capacity.bytes.get()) {
            saturated = true;
            return decline("bytes");
        }
        int round = areas.getOrDefault(priority.area, 0);
        if (round >= limits.areaJobs) {
            crowded.add(priority.area);
            return decline("area");
        }
        capacity.held.incrementAndGet();
        capacity.bytes.addAndGet(bytes);
        long start = System.nanoTime();
        Input snapshot;
        try {
            snapshot = capture.get();
        } catch (RuntimeException exception) {
            capacity.held.decrementAndGet();
            capacity.bytes.addAndGet(-bytes);
            return decline("capture");
        } finally {
            long elapsed = System.nanoTime() - start;
            totalCopied += elapsed;
            copied += elapsed;
            admitted++;
        }
        var ticket = new Ticket<>(capacity, bytes, tick, round, ++submitted, priority, kernel, snapshot);
        held.put(key, ticket);
        areas.put(priority.area, round + 1);
        highWater = Math.max(highWater, capacity.held.get());
        if (executor == null) ticket.run();
        else staged.add(ticket);
        return ticket;
    }

    public void dispatch() {
        dispatch(null);
    }

    public int dispatchGrouped(Operations.Behavior<?, ?> kernel) {
        checkOwner();
        if (staged.isEmpty()) return 0;
        staged.sort(null);
        var groups = new LinkedHashMap<Group, ArrayList<Ticket<?, ?>>>();
        staged.removeIf(job -> {
            if (job.kernel != kernel) return false;
            Priority priority = job.priority;
            var key = new Group(priority.area, priority.deadline, priority.inherited);
            groups.computeIfAbsent(key, ignored -> new ArrayList<>(4)).add(job);
            return true;
        });
        int batches = 0;
        for (var group : groups.values()) {
            for (int start = 0; start < group.size(); start += 4) {
                int end = Math.min(start + 4, group.size());
                if (end == start + 1) executor.execute(group.get(start));
                else {
                    executor.execute(new Batch(new ArrayList<>(group.subList(start, end))));
                    batches++;
                }
            }
        }
        return batches;
    }

    public void dispatch(Operations.Behavior<?, ?> kernel) {
        checkOwner();
        if (staged.isEmpty()) return;
        staged.sort(null);
        staged.removeIf(job -> {
            if (kernel != null && job.kernel != kernel) return false;
            executor.execute(job);
            return true;
        });
    }

    public boolean retire(Object key, Ticket<?, ?> ticket) {
        checkOwner();
        if (!held.remove(key, ticket)) return false;
        releaseOwner(ticket);
        return true;
    }

    public boolean consume(Object key, Ticket<?, ?> ticket) {
        checkOwner();
        if (held.get(key) != ticket || ticket.ready() == null || ticket.ready().failure != null) return false;
        if (!ticket.consumed) {
            capacity.used.add(ticket.cpu);
            ticket.consumed = true;
        }
        return true;
    }

    public boolean retain(Object key, Ticket<?, ?> ticket, int deadline) {
        checkOwner();
        if (deadline <= ticket.deadline || !consume(key, ticket)) return false;
        if (saturated || crowded.contains(ticket.priority.area)) return false;
        ticket.deadline = deadline;
        return true;
    }

    private void releaseOwner(Ticket<?, ?> ticket) {
        saturated = false;
        crowded.remove(ticket.priority.area);
        ticket.retired = true;
        if (ticket.answer == null) cancelled++;
        if ((staged.remove(ticket) || executor != null && executor.remove(ticket))
                && ticket.started.compareAndSet(false, true)) ticket.release();
        ticket.release();
        areas.compute(ticket.priority.area, (area, count) -> count == 1 ? null : count - 1);
    }

    public void expire(int tick) {
        checkOwner();
        var iterator = held.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var ticket = entry.getValue();
            if (ticket.deadline >= tick) continue;
            iterator.remove();
            releaseOwner(ticket);
            expired++;
        }
    }

    public Status status() {
        checkOwner();
        return new Status(limits.workers, capacity.held.get(), capacity.bytes.get(),
                staged.size() + (executor == null ? 0 : executor.getQueue().size()), executor == null ? 0 : executor.getActiveCount(),
                totalCopied, highWater, submitted, expired, cancelled, Map.copyOf(declined),
                capacity.completed.sum(), capacity.queue.sum(), capacity.elapsed.sum(),
                capacity.metered ? capacity.cpu.sum() : null, capacity.metered ? capacity.cpu.sum() - capacity.used.sum() : null);
    }

    @Override public void close() {
        checkOwner();
        closed = true;
        held.values().forEach(this::releaseOwner);
        held.clear();
        if (executor != null) executor.shutdown();
    }
}
