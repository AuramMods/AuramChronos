package art.arcane.auramchronos;

import art.arcane.auramchronos.api.DistanceOrder;
import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.Topology;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Random;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;
import static art.arcane.auramchronos.api.Topology.*;
import static org.junit.Assert.*;

public class OperationsTest {
    static final class Buffer implements Binding<Buffer, Integer, Integer> {
        int amount = 100;
        public Class<Buffer> type() { return Buffer.class; }
        public String reject(Buffer live) { return live.amount < 10 ? "empty" : null; }
        public Integer capture(Buffer live) { return live.amount; }
        public boolean valid(Buffer live, Integer snapshot, Integer result) {
            return live.amount == snapshot && result == snapshot - 10;
        }
        public void apply(Buffer live, Integer result) { live.amount = result; }
        int offer(int amount, boolean simulate) {
            int accepted = Math.min(amount, 100 - this.amount);
            if (!simulate) this.amount += accepted;
            return accepted;
        }
    }

    @Test public void snapshotsTrackOnlyConnectedResourcesAndIncomingRelinks() {
        var graph = new Topology();
        var actor = new Endpoint(1, "overworld", 1, 1);
        var spare = new Endpoint(1, "nether", 2, 2);
        var source = new Resource("inventory", "barrel", 1);
        var other = new Resource("inventory", "hopper", 2);
        graph.publish(actor, new Node(source, 1, Set.of()), () -> {});
        var isolated = graph.resolve(actor, 32);
        graph.publish(spare, new Node(other, 2, Set.of()), () -> {});
        graph.changed(spare);
        assertTrue(graph.current(isolated));
        graph.publish(spare, new Node(other, 2, Set.of(new Link(Relation.LOCAL, actor, Direction.READ))), () -> {});
        assertFalse(graph.current(isolated));
        var joined = graph.resolve(actor, 32);
        graph.changed(spare);
        assertFalse(graph.current(joined));
        var edited = graph.resolve(spare, 32);
        graph.publish(spare, null, () -> assertTrue(graph.current(edited)));
        assertFalse(graph.current(edited));
        var fresh = graph.resolve(actor, 32);
        graph.publish(spare, new Node(source, 2, Set.of()), () -> {});
        assertFalse(graph.current(fresh));
    }

    @Test public void additiveVariantAndInterruptibleBuffer() {
        var catalog = new Operations();
        var base = new Traits(Clock.ELIGIBLE_CALL, Set.of(new Port("FE", Direction.BOTH, Scope.LOCAL)),
                Set.of("handler"), Set.of(Effect.WRITE_COUNTER), Set.of(Wake.INPUT), Set.of(Stop.FUEL));
        var family = new Family<>("consume-ten", Integer.class, Integer.class, base, current -> current - 10);
        var extra = new Traits(Clock.ELIGIBLE_CALL, Set.of(), Set.of("screen"), Set.of(), Set.of(Wake.OBSERVE), Set.of());
        var key = new Key(Kind.MACHINE, "fixture:example", "consume");
        Buffer buffer = new Buffer();
        var operation = catalog.register(1, key, family, extra, buffer, traits -> traits.stops().contains(Stop.FUEL));
        assertEquals(Set.of("screen", "handler"), operation.traits().observers());
        assertEquals("runtime-type", operation.inspect(new Object()));
        var progress = new Progress();
        for (int step = 1; step <= 4; step++) {
            progress.enter();
            if (step == 4) assertEquals(30, buffer.offer(40, true));
            int before = buffer.capture(buffer);
            int result = operation.compute(before);
            assertTrue(buffer.valid(buffer, before, result));
            buffer.apply(buffer, result);
            progress.commit(1);
        }
        assertEquals(40, buffer.offer(40, false));
        assertFalse(buffer.valid(buffer, 70, 60));
        assertThrows(IllegalStateException.class, () -> progress.commit(1));
        progress.invalidate();
        assertEquals(1, progress.revision());
        progress.enter();
        assertThrows(IllegalStateException.class, progress::invalidate);
        var other = new Key(Kind.MACHINE, "fixture:other", "consume");
        assertNull(catalog.register(2, other, family, base, buffer, traits -> true));
        assertEquals("schema", catalog.rejection(other));
        assertTrue(catalog.active(operation));
        assertNull(catalog.register(1, key, family, base, buffer, traits -> true));
        assertFalse(catalog.active(operation));
        assertEquals("conflict", catalog.rejection(key));
    }

    @Test public void aliasesAndBridgesAreOneConflictGroupNotTransferPermission() {
        var graph = new Topology();
        var near = new Endpoint(1, "overworld", 0, 1);
        var remote = new Endpoint(1, "nether", 0, 1);
        var alias = new Endpoint(1, "nether", 2, 1);
        var shared = new Resource("fixture", "grid", 9);
        var local = new Resource("fixture", "local", 9);
        Runnable settled = () -> {};
        var first = new Node(local, 99, Set.of(new Link(Relation.BRIDGE, remote, Direction.READ)));
        graph.publish(near, first, settled);
        assertEquals("missing-endpoint", graph.resolve(near, 32).rejection());
        graph.publish(remote, new Node(shared, 1, Set.of(new Link(Relation.SERVICE, alias, Direction.BOTH))), settled);
        graph.publish(alias, new Node(shared, 2, Set.of(new Link(Relation.ALIAS, near, Direction.READ))), settled);
        graph.changed(alias);
        assertEquals(1, graph.revision(remote));
        var group = graph.resolve(remote, 32);
        assertEquals(99, group.priority());
        assertEquals(3, group.members().size());
        assertEquals(2, group.resources().size());
        assertTrue(graph.permits(near, remote, Direction.READ));
        assertFalse(graph.permits(remote, near, Direction.READ));
        assertFalse(graph.permits(near, remote, Direction.WRITE));
        assertEquals("traversal-limit", graph.resolve(near, 2).rejection());
        graph.publish(near, first, () -> assertTrue(graph.current(group)));
        assertFalse(graph.current(group));
        graph.publish(remote, null, settled);
        graph.publish(new Endpoint(1, "nether", 0, 2), new Node(shared, 1, Set.of()), settled);
        assertEquals("missing-endpoint", graph.resolve(near, 32).rejection());
    }

    @Test public void relinkRemovesOneReverseEdgeForMultiplePorts() {
        var graph = new Topology();
        var source = new Endpoint(1, "overworld", 1, 1);
        var target = new Endpoint(1, "nether", 2, 1);
        var grid = new Resource("fixture", "grid", 1);
        var store = new Resource("fixture", "store", 1);
        Runnable settled = () -> {};
        graph.publish(target, new Node(grid, 1, Set.of()), settled);
        graph.publish(source, new Node(store, 42, Set.of(new Link(Relation.BRIDGE, target, Direction.READ),
                new Link(Relation.SERVICE, target, Direction.WRITE))), settled);
        assertEquals(42, graph.resolve(target, 32).priority());
        graph.changed(source);
        graph.publish(source, new Node(store, 42, Set.of()), settled);
        assertEquals(Set.of(target), graph.resolve(target, 32).members());
        assertEquals(1, graph.revision(source));
        assertFalse(graph.permits(source, target, Direction.READ));
    }

    @Test public void stableAndDetached() {
        var random = new Random(104729);
        for (int size = 0; size < 260; size++) {
            var points = new ArrayList<DistanceOrder.Point>();
            var expected = new ArrayList<Integer>();
            for (int index = 0; index < size; index++) {
                points.add(new DistanceOrder.Point(size - index, random.nextInt(11) - 5, 0, 0));
                expected.add(index);
            }
            var input = new DistanceOrder.Input(new DistanceOrder.Point(0, 0, 0, 0), points);
            expected.sort(Comparator.comparingDouble(index -> Math.abs(points.get(index).x())));
            points.clear();
            var order = new DistanceOrder().compute(input);
            assertEquals(size, order.size());
            for (int rank = 0; rank < size; rank++) assertEquals((int) expected.get(rank), order.index(rank));
        }
    }
}
