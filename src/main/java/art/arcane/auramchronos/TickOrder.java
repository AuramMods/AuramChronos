package art.arcane.auramchronos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.UnaryOperator;

public final class TickOrder<Entry> extends ArrayList<Entry> {
    public interface Cursor<Entry> extends Iterator<Entry> {
        void denied(Object entry);
    }

    static final class RangeCounts {
        private long denied, adjacent, skipped, built, reused, nativePasses;

        Map<String, Long> snapshot() {
            return Map.of("denied", denied, "adjacent", adjacent, "skipped", skipped, "built", built, "reused", reused,
                    "nativePasses", nativePasses);
        }
    }

    public interface Member {
        Run auramchronos$run();
        void auramchronos$join(Run run);
    }

    public static final class Run {
        private Object epoch;
        private final int start, end;

        private Run(Object epoch, int start, int end) {
            this.epoch = epoch;
            this.start = start;
            this.end = end;
        }

        public void invalidate() { epoch = null; }
    }

    record Range<Entry>(Function<Entry, Object> chunk, BooleanSupplier permitted, boolean apply, RangeCounts counts,
                        Function<Entry, Member> member) {}

    enum End { PARKED, INPUT, LIFECYCLE, RESET }
    record Activity(int span, int skipped, long clockVisits, End end) {}

    static final class Park {
        private final int span;
        private int skipped;
        private long clockVisits;
        private End end = End.PARKED;

        Park(int span) { this.span = span; }
        Activity snapshot() { return new Activity(span, skipped, clockVisits, end); }
    }

    static final class Counts {
        static final int DETAIL_LIMIT = 1 << 20;
        private long parked, clockParks, skipped, writes, lifecycle, resets, shifted;
        private boolean tracing;

        Map<String, Long> snapshot() {
            return Map.of("parked", parked, "skipped", skipped, "writes", writes, "lifecycle", lifecycle,
                    "resets", resets, "shifted", shifted, "clockParks", clockParks);
        }
    }

    private static final class Mask {
        private static final Wake[] EMPTY = new Wake[0];
        final BitSet asleep = new BitSet();
        private BitSet eventOnly;
        private final BitSet removed = new BitSet();
        private Wake[] tickets = EMPTY;
        private int offset;
        Counts counts;

        void park(int index, Wake wake) {
            int slot = index + offset;
            if (slot >= tickets.length) tickets = Arrays.copyOf(tickets, Math.max(slot + 16, tickets.length * 2));
            if (tickets[slot] != null) tickets[slot].wake(false);
            wake.wake(false);
            tickets[slot] = wake;
            wake.index = slot;
            wake.mask = this;
            if (wake.clocked) {
                if (eventOnly == null) eventOnly = (BitSet) asleep.clone();
                counts.clockParks++;
            } else if (eventOnly != null) eventOnly.set(slot);
            asleep.set(slot);
            counts.parked++;
        }

        int nextAwake(int slot, BooleanSupplier clockQuiet) {
            BitSet skipped = eventOnly == null || clockQuiet.getAsBoolean() ? asleep : eventOnly;
            int next = skipped.nextClearBit(slot);
            if (counts.tracing && counts.skipped < Counts.DETAIL_LIMIT) {
                int length = (int) Math.min(next - slot, Counts.DETAIL_LIMIT - counts.skipped);
                for (int index = slot; index < slot + length; index++) {
                    Park park = tickets[index].park;
                    if (park != null) park.skipped++;
                }
            }
            return next;
        }

        void remove(int index) {
            int slot = index + offset;
            if (asleep.get(slot)) tickets[slot].wake(false);
            if (slot < asleep.length()) {
                removed.set(slot);
                offset++;
            }
        }

        void compact() {
            if (offset == 0) return;
            int gap = removed.nextSetBit(0);
            int shift = 0;
            for (int slot = asleep.nextSetBit(gap); slot >= 0; slot = asleep.nextSetBit(slot + 1)) {
                while (gap >= 0 && gap < slot) {
                    shift++;
                    gap = removed.nextSetBit(gap + 1);
                }
                int destination = slot - shift;
                Wake wake = tickets[slot];
                tickets[slot] = null;
                tickets[destination] = wake;
                wake.index = destination;
                asleep.clear(slot);
                asleep.set(destination);
                if (eventOnly != null) {
                    eventOnly.clear(slot);
                    eventOnly.set(destination, !wake.clocked);
                }
                counts.shifted++;
            }
            removed.clear();
            offset = 0;
        }

        void reset() {
            if (!asleep.isEmpty()) {
                counts.resets++;
                if (counts.tracing) {
                    for (int slot = asleep.nextSetBit(0); slot >= 0; slot = asleep.nextSetBit(slot + 1))
                        tickets[slot].finish(End.RESET);
                }
                asleep.clear();
            }
            removed.clear();
            offset = 0;
            tickets = EMPTY;
            eventOnly = null;
        }
    }

    public static final class Wake {
        private final boolean clocked;
        private Mask mask;
        private Park park;
        private int index;

        public Wake() { this(false); }
        private Wake(boolean clocked) { this.clocked = clocked; }
        public static Wake onClock() { return new Wake(true); }

        public void inputChanged() { wake(true); }

        Park trace(int span) {
            mask.counts.tracing = true;
            park = new Park(span);
            return park;
        }

        private void finish(End end) {
            if (park != null) park.end = end;
            park = null;
        }

        void wake(boolean write) {
            if (mask == null) return;
            if (index < mask.tickets.length && mask.tickets[index] == this) {
                mask.tickets[index] = null;
                mask.asleep.clear(index);
                if (mask.eventOnly != null) mask.eventOnly.clear(index);
                if (write) mask.counts.writes++;
                else mask.counts.lifecycle++;
                finish(write ? End.INPUT : End.LIFECYCLE);
            }
            mask = null;
        }
    }

    private final transient Mask mask = new Mask();
    private transient int layout, current = -1;
    private transient boolean sharedRange;
    private transient RangeCounts runSession;
    private transient boolean groupingRequested;
    private transient Object runEpoch;

    @Override public boolean add(Entry entry) {
        int before = modCount;
        boolean added = super.add(entry);
        if (layout == before) layout = modCount;
        return added;
    }

    @Override public boolean addAll(Collection<? extends Entry> entries) {
        int before = modCount;
        boolean added = super.addAll(entries);
        if (layout == before) layout = modCount;
        return added;
    }

    boolean park(Object entry, Counts counts, Wake wake) {
        if (sharedRange || mask.counts != counts || layout != modCount || current < 0 || get(current) != entry) return false;
        mask.park(current, wake);
        return true;
    }

    Iterator<Entry> pass(Counts counts, BooleanSupplier permitted, BooleanSupplier clockQuiet) {
        return pass(counts, permitted, clockQuiet, null);
    }

    <Context> void deniedOnNativePass(Context context, Entry entry, BiFunction<Context, Entry, ?> chunk) {
        if (runSession != null && !sharedRange && !groupingRequested && chunk.apply(context, entry) != null)
            groupingRequested = true;
    }

    Iterator<Entry> pass(Counts counts, BooleanSupplier permitted, BooleanSupplier clockQuiet, Range<Entry> range) {
        current = -1;
        RangeCounts session = range != null && range.apply && range.member != null ? range.counts : null;
        boolean bypass = counts == null && session != null && session == runSession && !groupingRequested;
        groupingRequested = false;
        if (runSession != session || layout != modCount) {
            runEpoch = null;
            runSession = session;
        }
        if (mask.counts != counts || layout != modCount) {
            mask.reset();
            mask.counts = counts;
            layout = modCount;
        } else mask.compact();
        if (sharedRange || counts == null && range == null) return iterator();
        if (bypass) {
            session.nativePasses++;
            return iterator();
        }
        return new Cursor<>() {
            private int next, last = -1, expected = modCount;

            @Override public void denied(Object entry) {
                if (range == null || current != last || last < 0 || expected != modCount || sharedRange
                        || get(last) != entry || !range.permitted.getAsBoolean()) return;
                current = -1;
                Object chunk = range.chunk.apply(get(last));
                if (chunk == null) return;
                groupingRequested = true;
                range.counts.denied++;
                if (session != null && session == runSession && runEpoch != null && next == last + 1) {
                    Member head = range.member.apply(get(last));
                    Run run = head == null ? null : head.auramchronos$run();
                    if (run != null && run.epoch == runEpoch && run.start == last) {
                        int followers = run.end - next;
                        next = run.end;
                        range.counts.reused += followers;
                        range.counts.adjacent += followers;
                        range.counts.skipped += followers;
                    }
                }
                int checked = next;
                while (next < size() && range.chunk.apply(get(next)) == chunk) {
                    range.counts.adjacent++;
                    if (!range.apply) break;
                    next++;
                    range.counts.skipped++;
                }
                if (session != null && session == runSession && next > checked && next - last >= 8) remember(range, last, next);
            }

            @Override public boolean hasNext() {
                current = -1;
                int slot = next + mask.offset;
                if (counts != null && mask.asleep.get(slot)) {
                    if (mask.counts != counts || !permitted.getAsBoolean()) mask.reset();
                    else {
                        int skipped = mask.nextAwake(slot, clockQuiet) - slot;
                        next += skipped;
                        counts.skipped += skipped;
                    }
                }
                return next != size();
            }

            @Override public Entry next() {
                if (expected != modCount) throw new ConcurrentModificationException();
                if (!hasNext()) throw new NoSuchElementException();
                current = last = next++;
                if (counts != null && counts.tracing && mask.asleep.get(last + mask.offset)) {
                    Park park = mask.tickets[last + mask.offset].park;
                    if (park != null) park.clockVisits++;
                }
                return get(last);
            }

            @Override public void remove() {
                if (last < 0) throw new IllegalStateException();
                if (expected != modCount) throw new ConcurrentModificationException();
                TickOrder.this.remove(last);
                runEpoch = null;
                expected = layout = modCount;
                mask.remove(last);
                next--;
                current = last = -1;
            }
        };
    }

    private void remember(Range<Entry> range, int start, int end) {
        if (runEpoch == null) runEpoch = new Object();
        Run run = new Run(runEpoch, start, end);
        for (int index = start; index < end; index++) {
            Member member = range.member.apply(get(index));
            if (member == null) {
                run.invalidate();
                return;
            }
            member.auramchronos$join(run);
        }
        range.counts.built++;
    }

    @Override public Entry set(int index, Entry entry) {
        runEpoch = null;
        mask.reset();
        return super.set(index, entry);
    }

    @Override public void sort(Comparator<? super Entry> comparator) {
        runEpoch = null;
        mask.reset();
        super.sort(comparator);
    }

    @Override public void replaceAll(UnaryOperator<Entry> operation) {
        runEpoch = null;
        mask.reset();
        super.replaceAll(operation);
    }

    @Override public List<Entry> subList(int from, int to) {
        sharedRange = true;
        mask.reset();
        return super.subList(from, to);
    }

    @Override public Object clone() { return new ArrayList<>(this); }
}
