package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.api.Networks;
import org.junit.Test;

import static org.junit.Assert.*;

public class PartPlanTest {
    @Test public void bothDirectionsResolveAsDistinctServices() {
        var machines = new Machines();
        BusPlans.register(machines);
        var catalog = machines.resolve(1);
        assertTrue(catalog.rejected().toString(), catalog.rejected().isEmpty());
        assertEquals(java.util.Set.of("filter-types", "export-slots", "transfer"), catalog.ports().keySet().stream()
                .map(key -> key.operation()).collect(java.util.stream.Collectors.toSet()));
    }

    private static Networks.Seat seat(Object[] owners, long session, long grid, long revision) {
        return new Networks.Seat(owners[0], owners[1], owners[2], owners[3], owners[4], owners[5], session, grid, revision);
    }

    @Test public void handoffAndNetworkReplacementCannotReviveOldPlans() {
        var network = new MachineNetwork();
        var owners = new Object[]{"block", "south", "part", "node", "manager", "filter"};
        var plan = new Networks.PartPlan<Integer>();
        plan.install(seat(owners, network.planSession(), 3, 1), 5);
        network.handoff();
        assertNull(plan.lookup(seat(owners, network.planSession(), 3, 1)));
        plan.install(seat(owners, network.planSession(), 3, 1), 6);
        assertNull(plan.lookup(seat(owners, new MachineNetwork().planSession(), 3, 1)));
    }

    @Test public void everyBindingHasReferenceIdentityAndEveryEpochMustMatch() {
        var owners = new Object[]{"block", "south", "part", "node", "manager", "filter"};
        var plan = new Networks.PartPlan<Integer>();
        plan.install(seat(owners, 1, 2, 3), 17);
        assertEquals(Integer.valueOf(17), plan.lookup(seat(owners, 1, 2, 3)));
        for (int index = 0; index < owners.length; index++) {
            var replacement = owners.clone();
            replacement[index] = new String(owners[index].toString());
            assertNull(plan.lookup(seat(replacement, 1, 2, 3)));
        }
        assertNull(plan.lookup(seat(owners, 2, 2, 3)));
        assertNull(plan.lookup(seat(owners, 1, 3, 3)));
        assertNull(plan.lookup(seat(owners, 1, 2, 4)));
        plan.invalidate();
        assertNull(plan.lookup(seat(owners, 1, 2, 3)));
    }

    @Test public void sparseCursorDoesNotWrapOrRevisitFinalSlot() {
        var plan = new Networks.Slots(63, 1L << 16 | 1L << 62);
        assertEquals(16, plan.next(0));
        assertEquals(16, plan.next(16));
        assertEquals(62, plan.next(17));
        assertEquals(63, plan.next(63));
        assertEquals(18, new Networks.Slots(18, 0).next(0));
        assertEquals(64, new Networks.Slots(64, -1L).next(64));
        assertThrows(IllegalArgumentException.class, () -> new Networks.Slots(65, -1L));
    }
}
