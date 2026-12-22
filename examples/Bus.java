import art.arcane.auramchronos.api.Networks;

public final class Bus {
    private final Networks.PartPlan<Networks.Slots> plans = new Networks.PartPlan<>();
    private int compilations;

    int service(Networks.Seat seat, int cursor, boolean[] configured) {
        var slots = plans.lookup(seat);
        if (slots == null) {
            long mask = 0;
            for (int index = 0; index < configured.length; index++) if (configured[index]) mask |= 1L << index;
            slots = new Networks.Slots(configured.length, mask);
            plans.install(seat, slots);
            compilations++;
        }
        return slots.next(cursor);
    }

    public static void main(String[] args) {
        var bus = new Bus();
        var host = new Object();
        var node = new Object();
        var grid = new Object();
        var filter = new boolean[]{false, true, false, true};
        var seat = new Networks.Seat(host, "east", bus, node, grid, filter, 1, 8, 0);
        if (bus.service(seat, 0, filter) != 1 || bus.service(seat, 2, filter) != 3 || bus.compilations != 1)
            throw new AssertionError("Repeated filter scan");
        filter[1] = false;
        var edited = new Networks.Seat(host, "east", bus, node, grid, filter, 1, 8, 1);
        if (bus.service(edited, 0, filter) != 3 || bus.compilations != 2) throw new AssertionError("Stale filter");
        var split = new Networks.Seat(host, "east", bus, node, grid, filter, 1, 9, 1);
        if (bus.plans.lookup(split) != null) throw new AssertionError("Stale grid");
        bus.plans.invalidate();
        System.out.println("Bus: two filter compilations, no plan across the split");
    }
}
