package art.arcane.auramchronos.api;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

public final class Operations {
    public static final int SCHEMA = 1;
    public enum Kind { BLOCK, MACHINE, ENTITY, SERVICE }
    public enum Clock { GAME_TIME_AT_CALL, ELIGIBLE_CALL }
    public enum Direction { READ, WRITE, BOTH }
    public enum Scope { LOCAL, NEIGHBOR, NETWORK, GLOBAL }
    public enum Wake { DEADLINE, INPUT, OUTPUT, RELOAD, REMOVE, OBSERVE, MOVE, RELINK }
    public enum Stop { CALLBACK, RNG, FUEL, COMPLETION, CONFLICT, UNKNOWN, LIMIT }
    public enum Effect { ORDER_LIST, WRITE_COUNTER, SIGNAL, INVENTORY, EVENT, RNG, MOVE_CURSOR }
    public record Key(Kind kind, String target, String operation) {}
    public record Port(String name, Direction direction, Scope scope) {}
    public record Traits(Clock clock, Set<Port> ports, Set<String> observers, Set<Effect> effects,
                         Set<Wake> wakes, Set<Stop> stops) {
        public Traits {
            ports = Set.copyOf(ports);
            observers = Set.copyOf(observers);
            effects = Set.copyOf(effects);
            wakes = Set.copyOf(wakes);
            stops = Set.copyOf(stops);
        }

        public Traits plus(Traits extra) {
            if (clock != extra.clock) throw new IllegalArgumentException("Incompatible clocks");
            return new Traits(clock, union(ports, extra.ports), union(observers, extra.observers),
                    union(effects, extra.effects), union(wakes, extra.wakes), union(stops, extra.stops));
        }

        private static <Value> Set<Value> union(Set<Value> first, Set<Value> second) {
            var combined = new HashSet<>(first);
            combined.addAll(second);
            return combined;
        }
    }

    public record Stamp(long session, long lifetime, long resource, long topology, long slot) {}
    public static final class Progress {
        private long eligibleThrough, appliedThrough, revision;
        public long enter() { return ++eligibleThrough; }
        public long remaining() { return eligibleThrough - appliedThrough; }
        public long revision() { return revision; }
        public void commit(long count) {
            if (count < 0 || count > remaining()) throw new IllegalStateException("Unauthorized progress");
            appliedThrough += count;
        }
        public void invalidate() {
            if (remaining() != 0) throw new IllegalStateException("Unsettled input");
            revision++;
        }
    }

    public interface Behavior<Input, Result> { Result compute(Input input); }
    public interface Sleep<Input> extends Behavior<Input, Boolean> {}
    public interface Advance<Input, Delta> extends Behavior<Input, Delta> {}
    public interface Kernel<Input, Result> extends Behavior<Input, Result> {}
    /**
     * PROMPT behaviors are cheap exact arithmetic and run where they are asked. PATIENT ones are heavy. Workers
     * answer them, the asker waits, and an answer still counts when it is late as long as its inputs did not change.
     */
    public enum Pace { PROMPT, PATIENT }
    public record Family<Input, Result>(String name, Class<Input> input, Class<Result> result,
                                        Traits minimum, Behavior<Input, Result> behavior, Pace pace) {
        public Family(String name, Class<Input> input, Class<Result> result, Traits minimum, Behavior<Input, Result> behavior) {
            this(name, input, result, minimum, behavior, Pace.PROMPT);
        }
        public boolean patient() { return pace == Pace.PATIENT; }
    }
    public interface Binding<Live, Input, Result> {
        Class<Live> type();
        String reject(Live live);
        Input capture(Live live);
        boolean valid(Live live, Input snapshot, Result result);
        void apply(Live live, Result result);
    }

    public record Bound<Live, Input, Result>(Key key, Family<Input, Result> family, Traits traits,
                                             Binding<Live, Input, Result> binding) {
        public Result compute(Input input) { return family.behavior.compute(input); }
        public String inspect(Object live) {
            return live == null || live.getClass() != binding.type() ? "runtime-type" : binding.reject(binding.type().cast(live));
        }
    }

    private final Map<Key, Bound<?, ?, ?>> entries = new HashMap<>();
    private final Map<Key, String> rejected = new HashMap<>();

    public <Live, Input, Result> Bound<Live, Input, Result> register(int version, Key key,
            Family<Input, Result> family, Traits extra, Binding<Live, Input, Result> binding,
            Predicate<Traits> covered) {
        if (rejected.containsKey(key)) return null;
        if (entries.containsKey(key)) return decline(key, "conflict");
        if (version != SCHEMA) return decline(key, "schema");
        if (family.minimum.clock != extra.clock) return decline(key, "clock");
        Traits effective = family.minimum.plus(extra);
        if (!covered.test(effective)) return decline(key, "missing-hooks");
        var entry = new Bound<>(key, family, effective, binding);
        entries.put(key, entry);
        return entry;
    }

    private <Live, Input, Result> Bound<Live, Input, Result> decline(Key key, String reason) {
        entries.remove(key);
        rejected.put(key, reason);
        return null;
    }

    public boolean active(Bound<?, ?, ?> entry) { return entry != null && entries.get(entry.key) == entry; }
    public String rejection(Key key) { return entries.containsKey(key) ? null : rejected.getOrDefault(key, "unknown"); }
}
