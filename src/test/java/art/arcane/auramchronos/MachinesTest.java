package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import org.junit.Test;

import java.util.Set;

import static art.arcane.auramchronos.api.Machines.Source.AUTHORED;
import static art.arcane.auramchronos.api.Machines.block;
import static art.arcane.auramchronos.api.Operations.*;
import static org.junit.Assert.*;

public class MachinesTest {
    private static final Traits BASIC = new Traits(Clock.ELIGIBLE_CALL, Set.of(), Set.of("save"),
            Set.of(Effect.WRITE_COUNTER), Set.of(Wake.INPUT), Set.of());
    private static final Traits POWER = new Traits(Clock.ELIGIBLE_CALL, Set.of(new Port("fe", Direction.BOTH, Scope.LOCAL)),
            Set.of("handler"), Set.of(), Set.of(Wake.RELINK), Set.of(Stop.FUEL));
    private static final Family<Integer, Integer> FAMILY = new Family<>("charge", Integer.class, Integer.class,
            BASIC, input -> input + 1);
    private record Storage(Traits hooks) implements Machines.Fields<int[], Integer, Integer> {
        public Class<int[]> type() { return int[].class; }
        public Integer read(int[] live) { return live[0]; }
        public Interval commit(int[] live, Integer action) {
            live[0] = action;
            return Interval.Rest.UNTIL_INPUT;
        }
    }

    @Test public void variantsOnlyAddRequirementsAndUseExactTypes() {
        var builder = new Machines();
        var base = block("example:base");
        var powered = block("example:powered");
        var broken = block("example:missing");
        builder.variant(SCHEMA, powered, base, AUTHORED, FAMILY, POWER, new Storage(BASIC.plus(POWER)));
        builder.register(SCHEMA, base, AUTHORED, FAMILY, new Storage(BASIC));
        builder.variant(SCHEMA, broken, powered, AUTHORED, FAMILY, BASIC, new Storage(BASIC));
        var catalog = builder.resolve(7);
        assertEquals(7, catalog.generation());
        assertEquals(Set.of(base, powered), catalog.ports().keySet());
        assertTrue(catalog.rejected().get(broken).contains("missing hooks"));
        var machine = catalog.ports().get(powered);
        assertEquals(BASIC.plus(POWER), machine.traits());
        assertEquals("runtime-type", machine.reject(new long[1]));
        int[] storage = {11};
        assertEquals(Interval.Rest.UNTIL_INPUT, machine.transition(storage));
        assertEquals(12, storage[0]);
        builder.register(SCHEMA, base, AUTHORED, FAMILY, new Storage(BASIC));
        assertTrue(builder.resolve(8).ports().isEmpty());
        assertEquals(2, catalog.ports().size());
    }

    @Test public void rejectCyclesAndBadSchemaLocally() {
        var builder = new Machines();
        var fields = new Storage(BASIC);
        builder.variant(SCHEMA, block("demo:first"), block("demo:last"), AUTHORED, FAMILY, BASIC, fields);
        builder.variant(SCHEMA, block("demo:last"), block("demo:first"), AUTHORED, FAMILY, BASIC, fields);
        builder.register(SCHEMA + 1, block("demo:future"), AUTHORED, FAMILY, fields);
        builder.register(SCHEMA, block("demo:working"), AUTHORED, FAMILY, fields);
        var catalog = builder.resolve(1);
        assertEquals(Set.of(block("demo:working")), catalog.ports().keySet());
        assertTrue(catalog.rejected().get(block("demo:first")).contains("cycle"));
        assertTrue(catalog.rejected().get(block("demo:future")).contains("schema"));
    }

    @Test public void sharedVariantsAreExactIndependentKeys() {
        var builder = new Machines();
        var keys = java.util.List.of(block("demo:oak"), block("demo:birch"));
        builder.variants(SCHEMA, keys, AUTHORED, FAMILY, new Storage(BASIC));
        var catalog = builder.resolve(1);
        assertEquals(Set.copyOf(keys), catalog.ports().keySet());
        for (var port : catalog.ports().values()) {
            assertSame(FAMILY, port.family());
            assertNull(port.transition(new long[1]));
            assertEquals(Interval.Rest.UNTIL_INPUT, port.transition(new int[1]));
        }
    }
}
