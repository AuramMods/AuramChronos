package art.arcane.auramchronos.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.atomic.LongAdder;
import java.lang.management.ManagementFactory;
import java.util.function.BiFunction;
import java.util.function.Function;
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

        public Limits withJobs(int count) { return new Limits(workers, count, bytes, batch, areaJobs, copyNanos); }
        public Limits withWorkers(int count) { return new Limits(count, jobs, bytes, batch, areaJobs, copyNanos); }
    }

    public record Area(String dimension, int chunkX, int chunkZ) {}
    public record Priority(Area area, int deadline, int inherited, double distance) {
        private static final Comparator<Priority> WITHIN_ROUND = Comparator.comparingInt(Priority::inherited).reversed()
                .thenComparingDouble(Priority::distance);
    }
    public record Admission(int arrival, Area area, int deadline, int round, int inherited, Double distance, Long queued) {}
    public record Admissions(List<List<Admission>> groups, long dropped) {}
    public record Timing(int submitted, int deadline, long queued, long start, long end, String worker) {}
    public record Answer<Result>(Result value, Timing timing, String failure) {}
    public record Status(int workers, int jobLimit, int held, int bytes, int queue, int running, long copiedNanos,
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
                .thenComparing(job -> job.priority, Priority.WITHIN_ROUND).thenComparingLong(job -> job.serial);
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
        private Batch batch;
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
    private static final class Batch implements Runnable {
        private final AtomicReferenceArray<Ticket<?, ?>> tickets;

        Batch(ArrayList<Ticket<?, ?>> jobs, int start, int end) {
            tickets = new AtomicReferenceArray<>(end - start);
            for (int index = start; index < end; index++) {
                var ticket = jobs.get(index);
                ticket.batch = this;
                tickets.set(index - start, ticket);
            }
        }

        Ticket<?, ?> first() {
            for (int index = 0; index < tickets.length(); index++) {
                var ticket = tickets.get(index);
                if (ticket != null) return ticket;
            }
            return null;
        }

        boolean cancel(Ticket<?, ?> ticket) {
            for (int index = 0; index < tickets.length(); index++) {
                if (tickets.compareAndSet(index, ticket, null)) return true;
            }
            return false;
        }

        @Override public void run() {
            for (int index = 0; index < tickets.length(); index++) {
                var ticket = tickets.getAndSet(index, null);
                if (ticket != null) ticket.run();
            }
        }
    }

    private static Ticket<?, ?> first(Runnable task) {
        return task instanceof Batch batch ? batch.first() : (Ticket<?, ?>) task;
    }
    private final Limits limits;
    private final Capacity capacity = new Capacity();
    private final Map<Object, Ticket<?, ?>> held = new HashMap<>();
    private final Map<Area, Integer> areas = new HashMap<>();
    private final Map<String, Long> declined = new HashMap<>();
    private final ArrayList<Ticket<?, ?>> staged = new ArrayList<>();
    private final java.util.Set<Area> crowded = new java.util.HashSet<>();
    private final ThreadPoolExecutor executor;
    private final ArrayList<List<Admission>> admissions = new ArrayList<>();
    private int traceRemaining;
    private long droppedAdmissions;
    private long copied, totalCopied, submitted, expired, cancelled;
    private int frame, admitted, highWater;
    private boolean closed, saturated;

    public PredictionLane(Limits limits) {
        this(limits, 0);
    }

    public PredictionLane(Limits limits, int capture) {
        this.limits = limits;
        traceRemaining = capture > 0 ? Math.min(4096, capture) : -1;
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

    public Limits limits() { return limits; }

    public Admissions admissions() {
        checkOwner();
        return new Admissions(List.copyOf(admissions), droppedAdmissions);
    }

    private static final class Candidate<Value> {
        final Value value;
        final Priority priority;
        final int arrival;
        int round;

        Candidate(Value value, Priority priority, int arrival) {
            this.value = value;
            this.priority = priority;
            this.arrival = arrival;
        }
    }

    public <Value> void admitDue(Collection<Value> due, Function<Value, Priority> rank,
                                 BiFunction<Value, Priority, Ticket<?, ?>> submit) {
        checkOwner();
        if (closed || due.isEmpty()) return;
        if (due.size() == 1) {
            Value value = due.iterator().next();
            Priority priority = rank.apply(value);
            if (priority != null) submit.apply(value, priority);
            return;
        }
        var candidates = new ArrayList<Candidate<Value>>(due.size());
        for (Value value : due) {
            Priority priority = rank.apply(value);
            if (priority != null) candidates.add(new Candidate<>(value, priority, candidates.size()));
        }
        if (candidates.size() > 1) {
            candidates.sort(Comparator.comparingInt((Candidate<Value> job) -> job.priority.deadline)
                    .thenComparing(job -> job.priority, Priority.WITHIN_ROUND));
            var turns = new HashMap<Area, Integer>();
            for (var job : candidates) {
                Area area = job.priority.area;
                job.round = turns.getOrDefault(area, areas.getOrDefault(area, 0));
                turns.put(area, job.round + 1);
            }
            candidates.sort(Comparator.comparingInt((Candidate<Value> job) -> job.priority.deadline)
                    .thenComparingInt(job -> job.round));
        }
        ArrayList<Admission> trace = null;
        if (traceRemaining >= 0 && candidates.size() > 1) {
            if (candidates.size() > traceRemaining) droppedAdmissions += candidates.size();
            else {
                traceRemaining -= candidates.size();
                trace = new ArrayList<>(candidates.size());
            }
        }
        for (var job : candidates) {
            var ticket = submit.apply(job.value, job.priority);
            if (trace != null) {
                Priority priority = job.priority;
                trace.add(new Admission(job.arrival, priority.area, priority.deadline, job.round, priority.inherited,
                        Double.isFinite(priority.distance) ? priority.distance : null, ticket == null ? null : ticket.queued));
            }
        }
        if (trace != null) admissions.add(List.copyOf(trace));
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
        var jobs = new ArrayList<Ticket<?, ?>>();
        staged.removeIf(job -> job.kernel == kernel && jobs.add(job));
        jobs.sort(null);
        int batches = 0;
        for (int start = 0; start < jobs.size();) {
            var head = jobs.get(start);
            int end = start + 1;
            while (end < jobs.size() && end < start + 4) {
                var next = jobs.get(end).priority;
                if (!head.priority.area.equals(next.area) || head.priority.deadline != next.deadline
                        || head.priority.inherited != next.inherited) break;
                end++;
            }
            if (end == start + 1) executor.execute(head);
            else {
                executor.execute(new Batch(jobs, start, end));
                batches++;
            }
            start = end;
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
        if (!ticket.started.get() && unschedule(ticket) && ticket.started.compareAndSet(false, true)) ticket.release();
        ticket.release();
        areas.compute(ticket.priority.area, (area, count) -> count == 1 ? null : count - 1);
    }

    private boolean unschedule(Ticket<?, ?> ticket) {
        var batch = ticket.batch;
        if (batch == null) return staged.remove(ticket) || executor != null && executor.remove(ticket);
        boolean queued = executor.remove(batch);
        boolean removed = batch.cancel(ticket);
        if (queued && !closed && batch.first() != null) executor.execute(batch);
        return removed;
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
        return new Status(limits.workers, limits.jobs, capacity.held.get(), capacity.bytes.get(),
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
