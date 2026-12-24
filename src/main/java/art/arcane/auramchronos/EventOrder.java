package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Evolution;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.TreeMap;
import java.util.function.LongPredicate;

class EventOrder<Entry> extends AbstractList<Entry> {
    private record Slot<Entry>(long order, Entry value) {}
    private final List<Slot<Entry>> all = new ArrayList<>();
    private final TreeMap<Long, Slot<Entry>> ready = new TreeMap<>();
    private final Map<Slot<Entry>, Ticket> scheduled = new IdentityHashMap<>();
    private final Map<Long, Clock> running = new HashMap<>();
    private final TreeMap<Long, LinkedHashSet<Ticket>> calendar = new TreeMap<>();
    private long lastTime = Long.MIN_VALUE;
    private long serial, pass, cursor = Long.MAX_VALUE, elapsed, transitions, visits, clockChecks, effects;
    private Slot<Entry> current;
    private List<Entry> host;

    // Switch only between passes. A command can run inside a ticker, while its iterator is live.
    List<Entry> select(List<Entry> tickers, boolean enabled) {
        if (enabled == (tickers == this)) return tickers;
        if (enabled) {
            host = tickers;
            addAll(host);
            host.clear();
            return this;
        }
        reset();
        var restored = host;
        restored.addAll(this);
        host = null;
        all.clear();
        ready.clear();
        current = null;
        modCount++;
        return restored;
    }

    interface Attempt {
        Object take();
        void cancel();
    }

    interface Listener {
        void projected(int elapsed, boolean worker);
        void released(String cause, int services);
    }

    Attempt prepare(Entry entry, Interval.Handle handle, Evolution<?, ?> evolution, int from, int through) {
        return null;
    }

    private final class Clock {
        private long time, authorizedPass, previousTime, gameTime;
        private int waiting;
        private final TreeMap<Long, LinkedHashSet<Ticket>> events = new TreeMap<>();
        boolean empty() { return waiting == 0 && events.isEmpty(); }
    }

    private final class Ticket implements Interval.Handle {
        private final Slot<Entry> slot;
        private final long chunk;
        private final Clock clock;
        private final Long alarm;
        private final long due;
        private long applied;
        private Interval.Running model;
        private Attempt attempt;
        private Interval.Waiting wait;
        private List<Runnable> cleanup;
        private Runnable effect;
        private Listener listener;
        private int services;
        private boolean pending = true, answered;

        Ticket(long chunk, Interval interval) {
            this.slot = current;
            this.chunk = chunk;
            if (interval instanceof Interval.Earlier earlier) {
                alarm = earlier.gameTime();
                interval = earlier.eligible();
            } else alarm = interval instanceof Interval.AtTime at ? Long.valueOf(at.gameTime()) : null;
            if (alarm != null) calendar.computeIfAbsent(alarm, ignored -> new LinkedHashSet<>()).add(this);
            if (interval instanceof Interval.Running || interval instanceof Interval.Ordered) {
                int deadline;
                if (interval instanceof Interval.Ordered ordered) {
                    effect = ordered.effect();
                    deadline = ordered.deadline();
                } else {
                    model = (Interval.Running) interval;
                    deadline = model.deadline();
                }
                clock = running.computeIfAbsent(chunk, ignored -> new Clock());
                applied = clock.time;
                due = applied + deadline;
                clock.events.computeIfAbsent(due, ignored -> new LinkedHashSet<>()).add(this);
            } else if (interval instanceof Interval.Waiting || interval instanceof Interval.AtTime at && at.ordered() != null) {
                if (interval instanceof Interval.Waiting blocked) wait = blocked;
                else effect = ((Interval.AtTime) interval).ordered();
                clock = running.computeIfAbsent(chunk, ignored -> new Clock());
                clock.waiting++;
                applied = clock.time;
                due = Long.MAX_VALUE;
            } else {
                clock = null;
                due = 0;
            }
        }

        @Override public boolean pending() { return pending; }

        void prepareLastSpan() {
            if (model != null && model.advance() instanceof Evolution<?, ?> evolution && due - 1 - applied > 1) {
                int through = model.deadline() - 1;
                int from = through - Math.toIntExact(due - 1 - applied);
                attempt = prepare(slot.value(), this, evolution, from, through);
            }
        }

        @Override public void eachTurn(Runnable action) {
            if (!pending) return;
            if (model == null && wait == null || effect != null) throw new IllegalStateException("Expected one running service");
            effect = java.util.Objects.requireNonNull(action);
            ready.put(slot.order(), slot);
        }

        @Override public void onRelease(Runnable action) {
            if (!pending) {
                action.run();
                return;
            }
            if (cleanup == null) cleanup = new ArrayList<>();
            cleanup.add(action);
        }

        @Override public void observe() {
            if (!pending || model == null && wait == null) return;
            long visible = clock.time;
            if (clock.authorizedPass == pass && cursor < slot.order()) visible--;
            long through = Math.min(visible, due - 1);
            if (through <= applied) return;
            long timestamp = through == clock.time ? clock.gameTime : clock.previousTime;
            if (wait != null) {
                long turns = through - applied;
                applied = through;
                wait.elapsed().accept(turns);
                wait.timestamp().accept(timestamp);
                return;
            }
            int turns = Math.toIntExact(through - applied);
            applied = through;
            elapsed += turns;
            int end = model.deadline() - Math.toIntExact(due - through);
            var prepared = attempt;
            attempt = null;
            if (prepared != null && through != due - 1) prepared.cancel();
            var answer = prepared != null && through == due - 1 ? prepared.take() : null;
            if (answer != null) ((Evolution<?, ?>) model.advance()).accept(answer);
            else model.advance().apply(end - turns, end);
            model.timestamp().accept(timestamp);
            if (listener != null) listener.projected(turns, answer != null);
        }

        @Override public void invalidate() { invalidate("input"); }

        void invalidate(String cause) {
            if (!pending) return;
            observe();
            if (!pending) return;
            if (clock != null) {
                if (due == Long.MAX_VALUE) clock.waiting--;
                else {
                    var bucket = clock.events.get(due);
                    bucket.remove(this);
                    if (bucket.isEmpty()) clock.events.remove(due);
                }
                if (clock.empty()) running.remove(chunk);
            }
            if (alarm != null) {
                var bucket = calendar.get(alarm);
                bucket.remove(this);
                if (bucket.isEmpty()) calendar.remove(alarm);
            }
            release(cause);
        }

        void release(String cause) {
            pending = false;
            if (listener != null) listener.released(cause, services);
            if (attempt != null) attempt.cancel();
            attempt = null;
            model = null;
            wait = null;
            effect = null;
            scheduled.remove(slot);
            ready.put(slot.order(), slot);
            if (cleanup != null) {
                cleanup.forEach(Runnable::run);
                cleanup = null;
            }
        }
    }

    @Override public Entry get(int index) { return all.get(index).value(); }
    @Override public int size() { return all.size(); }

    @Override public void add(int index, Entry entry) {
        if (index != size()) {
            rebuild(index, entry);
            return;
        }
        var slot = new Slot<>(++serial, entry);
        all.add(slot);
        ready.put(serial, slot);
        modCount++;
    }

    @Override public Entry set(int index, Entry entry) {
        var previous = all.get(index);
        resume(previous);
        var replacement = new Slot<>(previous.order(), entry);
        all.set(index, replacement);
        ready.put(replacement.order(), replacement);
        return previous.value();
    }

    private void rebuild(int index, Entry entry) {
        var tail = new ArrayList<>(subList(index, size()));
        while (size() > index) remove(size() - 1);
        add(entry);
        addAll(tail);
    }

    @Override public Entry remove(int index) {
        var slot = all.remove(index);
        resume(slot);
        ready.remove(slot.order());
        modCount++;
        return slot.value();
    }

    private void resume(Slot<Entry> slot) {
        var ticket = scheduled.get(slot);
        if (ticket != null) ticket.invalidate("removed");
    }

    void reset() {
        for (var ticket : List.copyOf(scheduled.values())) ticket.invalidate("reset");
    }

    /** Returns a waiting slot to the pass because its answer arrived. The slot keeps watching its inputs until its turn. */
    void answer(Interval.Handle handle) {
        var ticket = (Ticket) handle;
        if (!ticket.pending) return;
        ticket.answered = true;
        ready.put(ticket.slot.order(), ticket.slot);
    }

    /** Ends the current slot's wait. False when an input changed first, or nothing was waiting. */
    @SuppressWarnings("unchecked") boolean collect(Interval.Handle handle) {
        var ticket = (Ticket) handle;
        if (ticket == null || !ticket.pending || !ticket.answered || ticket.slot != current) return false;
        ticket.invalidate("answer");
        return true;
    }

    void listen(Listener listener) { scheduled.get(current).listener = listener; }

    Entry current() { return current == null ? null : current.value(); }

    Interval.Handle schedule(long chunk, Interval interval) {
        if (current == null || ready.get(current.order()) != current) throw new IllegalStateException("No live slot");
        if (interval == Interval.Rest.NEXT_TURN) return null;
        var ticket = new Ticket(chunk, interval);
        if (ticket.effect == null) ready.remove(current.order());
        scheduled.put(current, ticket);
        return ticket;
    }

    private void advance(LongPredicate eligible, boolean discontinuity) {
        var deadlines = new ArrayList<Ticket>();
        var dates = discontinuity ? calendar : calendar.headMap(lastTime, true);
        dates.values().forEach(deadlines::addAll);
        for (var group : running.entrySet()) {
            clockChecks++;
            if (!eligible.test(group.getKey())) continue;
            var clock = group.getValue();
            clock.authorizedPass = pass;
            clock.previousTime = clock.gameTime;
            clock.gameTime = lastTime;
            var due = clock.events.get(++clock.time);
            var upcoming = clock.events.get(clock.time + 1);
            if (upcoming != null) upcoming.forEach(Ticket::prepareLastSpan);
            if (due != null) deadlines.addAll(due);
        }
        deadlines.sort(java.util.Comparator.comparingLong(ticket -> ticket.slot.order()));
        for (var ticket : deadlines) {
            if (!ticket.pending) continue;
            boolean alarm = ticket.alarm != null && (discontinuity || ticket.alarm <= lastTime);
            ticket.invalidate(!alarm ? "deadline" : discontinuity ? "clock-change" : "game-time");
            transitions++;
        }
    }

    Iterator<Entry> dispatch(LongPredicate eligible) {
        return dispatch(eligible, lastTime + 1);
    }

    Iterator<Entry> dispatch(LongPredicate eligible, long gameTime) {
        pass++;
        cursor = 0;
        current = null;
        boolean discontinuity = gameTime != lastTime + 1;
        lastTime = gameTime;
        advance(eligible, discontinuity);
        return new Iterator<>() {
            private int expected = modCount;
            private Slot<Entry> next;

            @Override public boolean hasNext() {
                while (true) {
                    if (expected != modCount) throw new ConcurrentModificationException();
                    var candidate = ready.higherEntry(cursor);
                    next = candidate == null ? null : candidate.getValue();
                    if (next == null) {
                        cursor = Long.MAX_VALUE;
                        current = null;
                        return false;
                    }
                    var service = scheduled.get(next);
                    if (service == null || service.answered) return true;
                    cursor = next.order();
                    next = null;
                    current = null;
                    if (service.clock.authorizedPass == pass) {
                        effects++;
                        if (service.listener != null) service.services++;
                        service.effect.run();
                    }
                }
            }

            @Override public Entry next() {
                if (next == null && !hasNext()) throw new NoSuchElementException();
                current = next;
                next = null;
                cursor = current.order();
                visits++;
                return current.value();
            }

            @Override public void remove() {
                if (current == null) throw new IllegalStateException();
                if (expected != modCount) throw new ConcurrentModificationException();
                int index = java.util.Collections.binarySearch(all, current, java.util.Comparator.comparingLong(Slot::order));
                EventOrder.this.remove(index);
                current = null;
                expected = modCount;
            }
        };
    }

    Map<String, Long> counts() {
        return Map.of("passes", pass, "visits", visits, "transitions", transitions, "elapsed", elapsed,
                "scheduled", (long) scheduled.size(), "advancingChunks", (long) running.size(), "clockChecks", clockChecks,
                "services", effects);
    }
}
