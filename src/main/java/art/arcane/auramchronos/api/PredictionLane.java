package art.arcane.auramchronos.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.atomic.LongAdder;
import java.lang.management.ManagementFactory;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public final class PredictionLane implements AutoCloseable {
    private static final int PROMOTE_AFTER = 3, MEMORY_TICKS = 20, MAX_WAITING_AREAS = 256;
    private static final int FORECAST_PROBES = 32;
    private static final int GROUP = 16, LONE_GROUP = 4, TOGETHER = 4, FAR = 20;
    private static final long PLAY_NANOS = 4_000_000;

    private record Wait(int deadline, int misses) {}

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
    /** Play covers players and nearby mobs. It runs first and has a worker that factory batches never occupy. */
    public enum Purpose { PLAY, LIVE, SHADOW }
    public record Source(String site, Purpose purpose) {}
    private static final Source DIRECT = new Source("DIRECT", Purpose.LIVE);
    public record Priority(Area area, int deadline, int inherited, double distance, Source source) {
        public Priority(Area area, int deadline, int inherited, double distance) {
            this(area, deadline, inherited, distance, DIRECT);
        }

        private static final Comparator<Priority> WITHIN_ROUND = Comparator.comparingInt(Priority::inherited).reversed()
                .thenComparingDouble(Priority::distance);
    }
    public record Admission(int arrival, Area area, int deadline, int round, int inherited, Double distance, Long queued,
                            Source source, int misses) {}
    public record Admissions(List<List<Admission>> groups, long dropped, int promoteAfter) {}
    public record Timing(int submitted, int deadline, long queued, long start, long end, String worker) {}
    public record Answer<Result>(Result value, Timing timing, String failure) {}
    public record Status(int workers, int jobLimit, int held, int bytes, int queue, int running, long copiedNanos,
                         int highWater, long submitted, long expired, long cancelled, Map<String, Long> declined,
                         long completed, long queueNanos, long kernelNanos, Long kernelCpu, Long unusedCpu, long arbitrationNanos,
                         int forecastHeld, int forecastBytes, long forecastYields) {}

    public static final class Forecast<Input, Result> {
        private Ticket<Input, Result> ticket;
        private long retiredNanos;

        private Forecast(Ticket<Input, Result> ticket) { this.ticket = ticket; }

        public Ticket<Input, Result> ticket() { return ticket; }
        public long retiredNanos() { return retiredNanos; }

        private void clear() {
            var answer = ticket.ready();
            if (answer != null) retiredNanos = answer.timing.end - answer.timing.start;
            ticket = null;
        }
    }

    private static final class Capacity {
        final AtomicInteger held = new AtomicInteger(), bytes = new AtomicInteger();
        final LongAdder completed = new LongAdder(), queue = new LongAdder(), elapsed = new LongAdder(),
                cpu = new LongAdder(), used = new LongAdder();
        final java.lang.management.ThreadMXBean meter = ManagementFactory.getThreadMXBean();
        final boolean metered = meter.isCurrentThreadCpuTimeSupported() && meter.isThreadCpuTimeEnabled();
    }

    public static final class Ticket<Input, Result> extends Crew.Task implements Comparable<Ticket<?, ?>> {
        private static final Comparator<Ticket<?, ?>> ORDER = Comparator
                .comparing((Ticket<?, ?> job) -> job.priority.source.purpose)
                .thenComparingLong(Ticket::due)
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
        private Forecast<Input, Result> forecast;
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

        private long due() { return Math.min((long) priority.deadline, tick + 4L); }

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
                } catch (RuntimeException | LinkageError | AssertionError | StackOverflowError problem) {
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
    private static final class Batch extends Crew.Task {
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

    // A batch can lose its first ticket while it waits. It keeps the place it was given.
    private void launch(Crew.Task task) {
        crew.execute(task, task instanceof Batch batch ? batch.first() : task, purpose(task) == Purpose.PLAY);
    }

    private static Purpose purpose(Runnable task) {
        return task instanceof Bundle bundle ? bundle.first().priority.source.purpose : first(task).priority.source.purpose;
    }

    // Purpose and age come first. Tickets break ties by their own rules, bundles by the order they were asked.
    private static int order(Runnable left, Runnable right) {
        var one = left instanceof Bundle bundle ? bundle : null;
        var two = right instanceof Bundle bundle ? bundle : null;
        if (one == null && two == null) return first(left).compareTo(first(right));
        int purpose = purpose(left).compareTo(purpose(right));
        if (purpose != 0) return purpose;
        long first = one == null ? first(left).due() : one.first().rank, second = two == null ? first(right).due() : two.first().rank;
        if (first != second) return Long.compare(first, second);
        if (one == null || two == null) return one == null ? -1 : 1;
        return Long.compare(one.first().serial, two.first().serial);
    }

    private static Ticket<?, ?> first(Runnable task) {
        return task instanceof Batch batch ? batch.first() : (Ticket<?, ?>) task;
    }
    private final Limits limits;
    private final Capacity capacity = new Capacity();
    private final Map<Object, Ticket<?, ?>> held = new HashMap<>();
    private final LinkedHashMap<Object, Ticket<?, ?>> disposable = new LinkedHashMap<>();
    private long forecastYields;
    private final Map<Area, Integer> areas = new HashMap<>();
    private final LinkedHashMap<Area, Wait> waiting = new LinkedHashMap<>();
    private long budgetDeclines;
    private final Map<String, Long> declined = new HashMap<>();
    private final ArrayList<Ticket<?, ?>> staged = new ArrayList<>();
    private final ArrayList<Candidate<?>> due = new ArrayList<>();
    private final Map<Source, Long> batches = new HashMap<>();
    private long arbitrationNanos;
    private final java.util.Set<Area> crowded = new java.util.HashSet<>();
    private final Crew crew;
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
        crew = limits.workers == 0 ? null : new Crew(limits.workers, PredictionLane::order);
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Not lane owner");
    }

    public Limits limits() { return limits; }

    public Admissions admissions() {
        checkOwner();
        return new Admissions(List.copyOf(admissions), droppedAdmissions, PROMOTE_AFTER);
    }

    private static final class Candidate<Value> {
        static final Comparator<Candidate<?>> URGENCY = Comparator
                .comparing((Candidate<?> job) -> job.priority.source.purpose)
                .thenComparingInt(job -> job.priority.deadline);
        static final Comparator<Candidate<?>> ADMISSION = URGENCY
                .thenComparingInt(job -> job.misses >= PROMOTE_AFTER ? -job.misses : 0)
                .thenComparing((first, second) -> Integer.compare(second.priority.inherited, first.priority.inherited))
                .thenComparingDouble(job -> job.priority.distance);
        final Value value;
        final Priority priority;
        final int arrival, misses;
        final BiFunction<Value, Priority, Forecast<?, ?>> submit;
        int round;

        Candidate(Value value, Priority priority, int arrival, int misses, BiFunction<Value, Priority, Forecast<?, ?>> submit) {
            this.value = value;
            this.priority = priority;
            this.arrival = arrival;
            this.misses = misses;
            this.submit = submit;
        }

        Forecast<?, ?> offer() { return submit.apply(value, priority); }
    }

    public <Value> void collectDue(Collection<Value> notices, Function<Value, Priority> rank,
                                   BiFunction<Value, Priority, Forecast<?, ?>> submit) {
        checkOwner();
        if (closed) return;
        for (Value value : notices) {
            Priority priority = rank.apply(value);
            if (priority == null) continue;
            Wait wait = priority.source.purpose == Purpose.LIVE && !waiting.isEmpty() ? waiting.get(priority.area) : null;
            int misses = wait != null && priority.deadline > wait.deadline
                    && (long) priority.deadline - wait.deadline <= MEMORY_TICKS ? wait.misses : 0;
            due.add(new Candidate<>(value, priority, due.size(), misses, submit));
        }
    }

    private void recordTurn(Candidate<?> job, boolean admitted, boolean limited) {
        Priority priority = job.priority;
        if (priority.source.purpose != Purpose.LIVE) return;
        if (admitted) {
            if (!waiting.isEmpty()) waiting.remove(priority.area);
        } else if (limited && job.round == 0) {
            Wait previous = waiting.get(priority.area);
            if (previous != null && previous.deadline == priority.deadline) return;
            waiting.remove(priority.area);
            if (waiting.size() == MAX_WAITING_AREAS) waiting.remove(waiting.keySet().iterator().next());
            waiting.put(priority.area, new Wait(priority.deadline, job.misses + 1));
        }
    }

    private void admitDue() {
        if (due.size() == 1) {
            var job = due.get(0);
            job.round = areas.getOrDefault(job.priority.area, 0);
        } else if (due.size() > 1) {
            due.sort(Candidate.ADMISSION);
            var turns = new HashMap<Area, Integer>();
            for (var job : due) {
                Area area = job.priority.area;
                job.round = turns.getOrDefault(area, areas.getOrDefault(area, 0));
                turns.put(area, job.round + 1);
            }
            due.sort(Candidate.URGENCY.thenComparingInt(job -> job.round));
        }
        ArrayList<Admission> trace = null;
        if (traceRemaining >= 0 && !due.isEmpty()) {
            if (due.size() > traceRemaining) droppedAdmissions += due.size();
            else {
                traceRemaining -= due.size();
                trace = new ArrayList<>(due.size());
            }
        }
        for (var job : due) {
            long before = budgetDeclines;
            var forecast = job.offer();
            recordTurn(job, forecast != null, budgetDeclines != before);
            if (trace != null) {
                Priority priority = job.priority;
                trace.add(new Admission(job.arrival, priority.area, priority.deadline, job.round, priority.inherited,
                        Double.isFinite(priority.distance) ? priority.distance : null, forecast == null ? null : forecast.ticket.queued,
                        priority.source, job.misses));
            }
        }
        if (trace != null) admissions.add(List.copyOf(trace));
    }

    private <Input, Result> Ticket<Input, Result> decline(String reason) {
        declined.merge(reason, 1L, Long::sum);
        return null;
    }

    public <Input, Result> Forecast<Input, Result> offerForecast(Object key, int tick, Priority priority, int bytes,
            Operations.Behavior<Input, Result> kernel, Supplier<Input> capture) {
        var ticket = offer(key, tick, priority, bytes, kernel, capture);
        if (ticket == null) return null;
        ticket.forecast = new Forecast<>(ticket);
        if (priority.source.purpose == Purpose.SHADOW) disposable.put(key, ticket);
        return ticket.forecast;
    }

    private void yieldForecast(Area area, int bytes) {
        boolean local = areas.getOrDefault(area, 0) >= limits.areaJobs;
        int needed = bytes - (limits.bytes - capacity.bytes.get());
        if (!local && needed <= 0 && capacity.held.get() < limits.jobs) return;
        Map.Entry<Object, Ticket<?, ?>> victim = null;
        int probes = 0;
        for (var entry : disposable.entrySet()) {
            if (++probes > FORECAST_PROBES) break;
            var ticket = entry.getValue();
            if (ticket.bytes < needed || local && !area.equals(ticket.priority.area) || ticket.consumed
                    || ticket.shares.get() != 1 || ticket.answer == null) continue;
            if (victim == null || ticket.compareTo(victim.getValue()) > 0) victim = entry;
        }
        if (victim != null && retire(victim.getKey(), victim.getValue())) forecastYields++;
    }

    public <Input, Result> Ticket<Input, Result> offer(Object key, int tick, Priority priority, int bytes,
            Operations.Behavior<Input, Result> kernel, Supplier<Input> capture) {
        checkOwner();
        if (closed) return decline("closed");
        if (held.containsKey(key)) return decline("duplicate");
        turn(tick);
        if (priority.deadline < tick) return decline("late");
        if (admitted >= limits.batch || copied >= limits.copyNanos) {
            budgetDeclines++;
            return decline("copy-budget");
        }
        if (bytes < 1 || bytes > limits.bytes) return decline("bytes");
        if (!disposable.isEmpty() && priority.deadline == tick && priority.source.purpose == Purpose.LIVE) {
            yieldForecast(priority.area, bytes);
        }
        if (capacity.held.get() >= limits.jobs) {
            saturated = true;
            budgetDeclines++;
            return decline("jobs");
        }
        if (bytes > limits.bytes - capacity.bytes.get()) {
            saturated = true;
            budgetDeclines++;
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
        if (crew == null) ticket.run();
        else staged.add(ticket);
        return ticket;
    }

    public long batches(Source source) {
        checkOwner();
        return batches.getOrDefault(source, 0L);
    }

    public void dispatch() {
        checkOwner();
        admitRequests();
        if (due.isEmpty() && staged.isEmpty()) return;
        long before = System.nanoTime();
        try {
            admitDue();
            dispatchStaged();
        } finally {
            due.clear();
            arbitrationNanos += System.nanoTime() - before;
        }
    }

    private void dispatchStaged() {
        staged.sort(null);
        for (int start = 0; start < staged.size();) {
            var head = staged.get(start);
            Source source = head.priority.source;
            int end = start + 1;
            while (!source.equals(DIRECT) && end < staged.size() && end < start + 4) {
                var ticket = staged.get(end);
                var next = ticket.priority;
                if (head.kernel != ticket.kernel || !source.equals(next.source)
                        || !head.priority.area.equals(next.area) || head.priority.deadline != next.deadline
                        || head.priority.inherited != next.inherited) break;
                end++;
            }
            if (end == start + 1) launch(head);
            else {
                launch(new Batch(staged, start, end));
                batches.merge(source, 1L, Long::sum);
            }
            start = end;
        }
        staged.clear();
    }

    public void dispatch(Operations.Behavior<?, ?> kernel) {
        checkOwner();
        if (staged.isEmpty()) return;
        staged.sort(null);
        staged.removeIf(job -> {
            if (kernel != null && job.kernel != kernel) return false;
            launch(job);
            return true;
        });
    }

    public boolean retire(Object key, Ticket<?, ?> ticket) {
        checkOwner();
        if (!held.remove(key, ticket)) return false;
        releaseOwner(key, ticket);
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

    private void releaseOwner(Object key, Ticket<?, ?> ticket) {
        if (ticket.forecast != null) {
            if (ticket.priority.source.purpose == Purpose.SHADOW) disposable.remove(key);
            ticket.forecast.clear();
        }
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
        if (batch == null) return staged.remove(ticket) || crew != null && crew.remove(ticket);
        boolean queued = crew.remove(batch);
        boolean removed = batch.cancel(ticket);
        if (queued && !closed && batch.first() != null) launch(batch);
        return removed;
    }

    public void expire(int tick) {
        checkOwner();
        var iterator = held.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var ticket = entry.getValue();
            if (ticket.deadline >= tick) continue;
            Object key = entry.getKey();
            iterator.remove();
            releaseOwner(key, ticket);
            expired++;
        }
    }

    /** What one family cost. Capture and landing ran on the server thread, kernels on workers. */
    public static final class Cost {
        private long asked, landed, cancelled, failed, captureNanos, arriveNanos, landNanos, kernelNanos;
        public long asked() { return asked; }
        public long landed() { return landed; }
        public long cancelled() { return cancelled; }
        public long failed() { return failed; }
        public long captureNanos() { return captureNanos; }
        public long landNanos() { return landNanos; }
        /** Server time the lane itself spent on this source, reading its inputs and handing over its answers. */
        public long laneNanos() { return captureNanos + arriveNanos; }
        public long kernelNanos() { return kernelNanos; }
    }

    public record Backlog(int waiting, int out, int arrived, int oldest, int highWater, Map<String, Cost> costs) {}

    /**
     * A question whose answer stays useful until its inputs change. Nothing expires it. The asker cancels it
     * when an input changes, and otherwise receives exactly one answer on the owner thread.
     */
    public final class Request<Input, Result> {
        private final Priority priority;
        private final Operations.Behavior<Input, Result> kernel;
        private final Supplier<Input> capture;
        private final Consumer<Answer<Result>> land;
        private final Cost cost;
        private final int asked;
        private final long rank, serial = ++questions;
        private Input input;
        private long queued;
        private volatile boolean cancelled;
        private volatile Answer<Result> answer;
        private boolean finished;

        private Request(Priority priority, int tick, Operations.Behavior<Input, Result> kernel, Supplier<Input> capture,
                        Consumer<Answer<Result>> land) {
            this.priority = priority;
            this.kernel = kernel;
            this.capture = capture;
            this.land = land;
            cost = costs.computeIfAbsent(priority.source.site, ignored -> new Cost());
            asked = tick;
            // Distance only delays a question by a bounded number of turns, so far work always comes up.
            rank = tick + (priority.inherited > 0 ? 0 : (long) Math.min(FAR, priority.distance / 16));
        }

        public boolean pending() { return !finished; }
        public int asked() { return asked; }

        public void cancel() {
            checkOwner();
            if (finished) return;
            finished = cancelled = true;
            cost.cancelled++;
            open.remove(this);
        }

        private boolean admit() {
            long start = System.nanoTime();
            try {
                input = capture.get();
            } catch (RuntimeException problem) {
                report("capture", problem);
                finish(new Answer<>(null, null, "capture-failed"));
                return false;
            } finally {
                long spent = System.nanoTime() - start;
                cost.captureNanos += spent;
                if (urgent()) playCopied += spent;
                else copied += spent;
            }
            queued = System.nanoTime();
            return input != null && !finished;
        }

        private boolean urgent() { return priority.source.purpose == Purpose.PLAY; }

        private void compute() {
            Result value = null;
            String failure = null;
            long start = System.nanoTime();
            var snapshot = input;
            if (!cancelled && snapshot != null) {
                try {
                    value = kernel.compute(snapshot);
                    if (value == null) failure = "empty-result";
                } catch (RuntimeException | LinkageError | AssertionError | StackOverflowError problem) {
                    failure = "kernel-failed";
                    report("kernel", problem);
                }
            }
            answer = new Answer<>(value, new Timing(asked, priority.deadline, queued, start, System.nanoTime(),
                    Thread.currentThread().getName()), failure);
            landed.add(this);
        }

        private void finish(Answer<Result> result) {
            if (finished) return;
            finished = cancelled = true;
            input = null;
            open.remove(this);
            if (result.failure == null) cost.landed++;
            else cost.failed++;
            long start = System.nanoTime();
            try {
                land.accept(result);
            } finally {
                long spent = System.nanoTime() - start;
                cost.arriveNanos += spent;
                applied(priority.source, spent);
            }
        }

        private void report(String stage, Throwable problem) {
            if (reported.add(priority.source.site + stage + problem.getClass().getName()))
                System.getLogger("Chronos").log(System.Logger.Level.WARNING, priority.source.site + " " + stage + " failed", problem);
        }
    }

    private final class Bundle extends Crew.Task {
        final List<Request<?, ?>> requests;
        Bundle(List<Request<?, ?>> requests) { this.requests = requests; }
        Request<?, ?> first() { return requests.get(0); }
        @Override public void run() { requests.forEach(Request::compute); }
    }

    private static final Comparator<Request<?, ?>> AGE = Comparator.<Request<?, ?>>comparingLong(job -> job.rank)
            .thenComparingLong(job -> job.serial);
    private final PriorityQueue<Request<?, ?>> playQueue = new PriorityQueue<>(AGE), backlog = new PriorityQueue<>(AGE);
    private final ArrayList<Request<?, ?>> urgent = new ArrayList<>();
    private final java.util.Set<Request<?, ?>> open = new java.util.LinkedHashSet<>();
    private final ConcurrentLinkedQueue<Request<?, ?>> landed = new ConcurrentLinkedQueue<>();
    private final java.util.ArrayDeque<Request<?, ?>> arrived = new java.util.ArrayDeque<>();
    private final java.util.Set<String> reported = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Map<String, Cost> costs = new HashMap<>();
    private long questions, playCopied, landNanos = 1_000;
    private int out, deepest;

    private void turn(int tick) {
        if (tick == frame) return;
        frame = tick;
        copied = playCopied = admitted = 0;
    }

    /** Asks a worker. The capture runs when there is room, so it always reads the inputs as they are then. */
    public <Input, Result> Request<Input, Result> request(Priority priority, int tick, Operations.Behavior<Input, Result> kernel,
            Supplier<Input> capture, Consumer<Answer<Result>> land) {
        checkOwner();
        if (crew == null) throw new IllegalStateException("Inline mode has no workers");
        turn(tick);
        var request = new Request<>(priority, tick, kernel, capture, land);
        request.cost.asked++;
        if (closed) {
            request.finish(new Answer<>(null, null, "closed"));
            return request;
        }
        open.add(request);
        deepest = Math.max(deepest, open.size());
        if (!request.urgent()) backlog.add(request);
        else if (playQueue.isEmpty() && playCopied < PLAY_NANOS && request.admit()) hurry(request);
        else if (!request.finished) playQueue.add(request);
        return request;
    }

    // Waking a worker costs the server more than the note it hands over, so urgent questions leave a few at a time.
    private void hurry(Request<?, ?> request) {
        urgent.add(request);
        if (urgent.size() == TOGETHER) flush();
    }

    private void flush() {
        if (urgent.isEmpty()) return;
        launch(new Bundle(List.copyOf(urgent)));
        urgent.clear();
    }

    private void admitRequests() {
        if (crew == null || closed) return;
        var retry = new ArrayList<Request<?, ?>>();
        while (!playQueue.isEmpty() && playCopied < PLAY_NANOS) {
            var request = playQueue.poll();
            if (request.finished) continue;
            if (request.admit()) hurry(request);
            else if (!request.finished) retry.add(request);
        }
        flush();
        playQueue.addAll(retry);
        retry.clear();
        int group = limits.workers == 1 ? LONE_GROUP : GROUP;
        long room = (long) Math.max(1, limits.workers - 1) * group * crew.depth();
        var bundles = new LinkedHashMap<Operations.Behavior<?, ?>, List<Request<?, ?>>>();
        while (!backlog.isEmpty() && out < room && copied < limits.copyNanos) {
            var request = backlog.poll();
            if (request.finished) continue;
            if (!request.admit()) {
                if (!request.finished) retry.add(request);
                continue;
            }
            out++;
            var bundle = bundles.computeIfAbsent(request.kernel, ignored -> new ArrayList<>(group));
            bundle.add(request);
            if (bundle.size() == group) launch(new Bundle(bundles.remove(request.kernel)));
        }
        bundles.values().forEach(bundle -> launch(new Bundle(bundle)));
        backlog.addAll(retry);
    }

    /** Hands over answers on the owner thread. Play lands at once. The rest lands in order within the given time. */
    public void land(int tick, long budget) {
        checkOwner();
        turn(tick);
        for (var request = landed.poll(); request != null; request = landed.poll()) {
            request.cost.kernelNanos += request.answer.timing.end - request.answer.timing.start;
            if (request.urgent()) complete(request);
            else {
                out--;
                arrived.add(request);
            }
        }
        for (long quota = Math.max(1, budget / Math.max(500, landNanos)); quota > 0 && !arrived.isEmpty();) {
            var request = arrived.poll();
            if (request.finished) continue;
            complete(request);
            quota--;
        }
        admitRequests();
    }

    private static <Result> void complete(PredictionLane.Request<?, Result> request) { request.finish(request.answer); }

    /** Adds server time spent using an answer after it landed. It shapes how many answers land each turn. */
    public void applied(Source source, long nanos) {
        costs.computeIfAbsent(source.site, ignored -> new Cost()).landNanos += nanos;
        if (source.purpose != Purpose.PLAY) landNanos += (nanos - landNanos) / 64;
    }

    public Backlog backlog() {
        checkOwner();
        int waiting = 0, oldest = 0;
        for (var request : open) {
            if (request.queued == 0) waiting++;
            oldest = Math.max(oldest, frame - request.asked);
        }
        return new Backlog(waiting, open.size() - waiting, arrived.size(), oldest, deepest, Map.copyOf(costs));
    }

    public Status status() {
        checkOwner();
        return new Status(limits.workers, limits.jobs, capacity.held.get(), capacity.bytes.get(),
                staged.size() + (crew == null ? 0 : crew.queued()), crew == null ? 0 : crew.active(),
                totalCopied, highWater, submitted, expired, cancelled, Map.copyOf(declined),
                capacity.completed.sum(), capacity.queue.sum(), capacity.elapsed.sum(),
                capacity.metered ? capacity.cpu.sum() : null, capacity.metered ? capacity.cpu.sum() - capacity.used.sum() : null,
                arbitrationNanos, disposable.size(), disposable.values().stream().mapToInt(ticket -> ticket.bytes).sum(), forecastYields);
    }

    @Override public void close() {
        checkOwner();
        closed = true;
        due.clear();
        waiting.clear();
        held.forEach(this::releaseOwner);
        held.clear();
        for (var request : List.copyOf(open)) request.finish(new Answer<>(null, null, "closed"));
        playQueue.clear();
        urgent.clear();
        backlog.clear();
        arrived.clear();
        if (crew != null) crew.close();
    }
}
