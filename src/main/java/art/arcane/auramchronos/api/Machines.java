package art.arcane.auramchronos.api;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

import static art.arcane.auramchronos.api.Operations.*;

public final class Machines {
    public enum Source { AUTHORED, ADAPTED, TOPOLOGY }

    public interface Fields<Live, State, Action> {
        Class<Live> type();
        Traits hooks();
        default String reject(Live live) { return null; }
        State read(Live live);
        Interval commit(Live live, Action action);
        default void subscribe(Live live, Interval.Handle handle) {}
    }

    public interface Event<Live, State, Action> extends Fields<Live, State, Action> {
        static <Live, State, Action> Event<Live, State, Action> of(Class<Live> type, Traits hooks,
                Function<Live, State> capture, BiConsumer<Live, Action> effect) {
            return new Event<>() {
                public Class<Live> type() { return type; }
                public Traits hooks() { return hooks; }
                public State read(Live live) { return capture.apply(live); }
                public void apply(Live live, Action action) { effect.accept(live, action); }
            };
        }

        void apply(Live live, Action action);
        @Override default Interval commit(Live live, Action action) {
            apply(live, action);
            return Interval.Rest.NEXT_TURN;
        }
    }

    public record Product<Live, State, Action>(Bound<Live, State, Action> operation) implements Event<Live, State, Action> {
        public Class<Live> type() { return operation.binding().type(); }
        public Traits hooks() { return operation.traits(); }
        public String reject(Live live) { return operation.inspect(live); }
        public State read(Live live) { return operation.binding().capture(live); }
        public void apply(Live live, Action result) { operation.binding().apply(live, result); }
    }

    public <Live, State, Action> void product(int schema, Bound<Live, State, Action> operation) {
        variant(schema, operation.key(), null, Source.ADAPTED, operation.family(), operation.traits(), new Product<>(operation));
    }

    public record Port<Live, State, Action>(Key key, Source source, Family<State, Action> family,
                                             Traits traits, Fields<Live, State, Action> fields) {
        public String reject(Object live) {
            if (live == null || live.getClass() != fields.type()) return "runtime-type";
            return fields.reject(fields.type().cast(live));
        }

        public Interval transition(Object target) {
            return transition(target, null);
        }

        public Interval transition(Object target, BiConsumer<Key, String> refusal) {
            String reason = source == Source.TOPOLOGY ? "topology-only" : reject(target);
            if (reason != null) {
                if (refusal != null) refusal.accept(key, reason);
                return null;
            }
            Live live = fields.type().cast(target);
            var state = family.input().cast(fields.read(live));
            var action = family.result().cast(family.behavior().compute(state));
            return java.util.Objects.requireNonNull(fields.commit(live, action), "Missing interval for " + key);
        }

        public void subscribe(Object live, Interval.Handle handle) {
            fields.subscribe(fields.type().cast(live), handle);
        }
    }

    public record Catalog(long generation, Map<Key, Port<?, ?, ?>> ports, Map<Key, String> rejected) {
        public Catalog {
            ports = Map.copyOf(ports);
            rejected = Map.copyOf(rejected);
        }
    }

    private record Declaration<Live, State, Action>(int schema, Key key, Key parent, Source source,
            Family<State, Action> family, Traits extra, Fields<Live, State, Action> fields) {
        Port<Live, State, Action> resolve(Traits required) {
            return new Port<>(key, source, family, required, fields);
        }
    }

    public static Key block(String id) { return new Key(Kind.MACHINE, id, "server"); }
    private final Map<Key, Declaration<?, ?, ?>> definitions = new LinkedHashMap<>();
    private final Set<Key> conflicts = new HashSet<>();

    public <Live, State, Action> void register(int schema, Key key, Source source, Family<State, Action> family,
                                               Fields<Live, State, Action> fields) {
        variant(schema, key, null, source, family, family.minimum(), fields);
    }

    public <Live, State, Action> void variants(int schema, Iterable<Key> keys, Source source,
                                               Family<State, Action> family, Fields<Live, State, Action> fields) {
        Key parent = null;
        for (var key : keys) {
            variant(schema, key, parent, source, family, family.minimum(), fields);
            if (parent == null) parent = key;
        }
    }

    public <Live, State, Action> void variant(int schema, Key key, Key parent, Source source,
            Family<State, Action> family, Traits extra, Fields<Live, State, Action> fields) {
        var declaration = new Declaration<>(schema, key, parent, source, family, extra, fields);
        if (definitions.putIfAbsent(key, declaration) != null) conflicts.add(key);
    }

    public Catalog resolve(long generation) {
        var ports = new LinkedHashMap<Key, Port<?, ?, ?>>();
        var rejected = new HashMap<Key, String>();
        for (Key key : definitions.keySet()) {
            try {
                resolve(key, ports, new HashSet<>());
            } catch (IllegalArgumentException invalid) {
                rejected.put(key, invalid.getMessage());
            }
        }
        return new Catalog(generation, ports, rejected);
    }

    private Port<?, ?, ?> resolve(Key key, Map<Key, Port<?, ?, ?>> ports, Set<Key> path) {
        if (ports.containsKey(key)) return ports.get(key);
        if (!path.add(key)) throw new IllegalArgumentException("variant cycle at " + key);
        var definition = definitions.get(key);
        if (definition == null) throw new IllegalArgumentException("missing parent " + key);
        if (conflicts.contains(key)) throw new IllegalArgumentException("conflicting bindings for " + key);
        if (definition.schema != SCHEMA) throw new IllegalArgumentException("unsupported schema " + definition.schema);
        var traits = definition.family.minimum().plus(definition.extra);
        if (definition.parent != null) {
            var parent = resolve(definition.parent, ports, path);
            if (parent.family() != definition.family || parent.source() != definition.source
                    || parent.key().kind() != key.kind() || !parent.key().operation().equals(key.operation()))
                throw new IllegalArgumentException("incompatible parent " + definition.parent);
            traits = parent.traits().plus(traits);
        }
        Traits hooks = definition.fields.hooks();
        if (!hooks.plus(traits).equals(hooks)) throw new IllegalArgumentException("missing hooks for " + key + ": " + traits);
        var port = definition.resolve(traits);
        ports.put(key, port);
        return port;
    }
}
