package art.arcane.auramchronos;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;

public final class TickOrder<Entry> extends ArrayList<Entry> {
    static final class Counts {
        private long parked, skipped, writes, lifecycle, resets;

        Map<String, Long> snapshot() {
            return Map.of("parked", parked, "skipped", skipped, "writes", writes, "lifecycle", lifecycle, "resets", resets);
        }
    }

    private static final class Mask {
        final BitSet asleep = new BitSet();
        long generation;
        Counts counts;

        void reset() {
            if (!asleep.isEmpty()) {
                counts.resets++;
                asleep.clear();
            }
            generation++;
        }
    }

    public static final class Wake {
        private Mask mask;
        private long generation;
        private int index;

        public void inputChanged() { wake(true); }

        void wake(boolean write) {
            if (mask == null) return;
            if (mask.generation == generation && mask.asleep.get(index)) {
                mask.asleep.clear(index);
                if (write) mask.counts.writes++;
                else mask.counts.lifecycle++;
            }
            mask = null;
        }
    }

    private final transient Mask mask = new Mask();
    private transient int layout, current = -1;
    private transient boolean sharedRange;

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
        wake.wake(false);
        wake.index = current;
        wake.generation = mask.generation;
        wake.mask = mask;
        mask.asleep.set(current);
        counts.parked++;
        return true;
    }

    Iterator<Entry> pass(Counts counts, BooleanSupplier permitted) {
        current = -1;
        if (mask.counts != counts || layout != modCount) {
            mask.reset();
            mask.counts = counts;
            layout = modCount;
        }
        if (sharedRange || counts == null) return iterator();
        return new Iterator<>() {
            private int next, last = -1, expected = modCount;

            @Override public boolean hasNext() {
                current = -1;
                if (mask.asleep.get(next)) {
                    if (mask.counts != counts || !permitted.getAsBoolean()) mask.reset();
                    else {
                        int start = next;
                        next = mask.asleep.nextClearBit(start);
                        counts.skipped += next - start;
                    }
                }
                return next != size();
            }

            @Override public Entry next() {
                if (expected != modCount) throw new ConcurrentModificationException();
                if (!hasNext()) throw new NoSuchElementException();
                current = last = next++;
                return get(last);
            }

            @Override public void remove() {
                if (last < 0) throw new IllegalStateException();
                if (expected != modCount) throw new ConcurrentModificationException();
                TickOrder.this.remove(last);
                expected = layout = modCount;
                mask.reset();
                next = last;
                current = last = -1;
            }
        };
    }

    @Override public Entry set(int index, Entry entry) {
        mask.reset();
        return super.set(index, entry);
    }

    @Override public void sort(Comparator<? super Entry> comparator) {
        mask.reset();
        super.sort(comparator);
    }

    @Override public void replaceAll(UnaryOperator<Entry> operation) {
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
