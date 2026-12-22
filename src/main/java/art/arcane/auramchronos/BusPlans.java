package art.arcane.auramchronos;

import appeng.api.config.SchedulingMode;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.stacks.AEKeyType;
import appeng.api.networking.IGrid;
import appeng.parts.automation.ExportBusPart;
import appeng.parts.automation.IOBusPart;
import appeng.parts.automation.ImportBusPart;
import appeng.util.prioritylist.IPartitionList;
import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.api.Networks;

import java.util.HashSet;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class BusPlans {
    private static final ThreadLocal<Integer> OWNED_CALL = ThreadLocal.withInitial(() -> 0);
    private static final Key IMPORT = new Key(Kind.SERVICE, "ae2:import_bus", "filter-types");
    private static final Key EXPORT = new Key(Kind.SERVICE, "ae2:export_bus", "export-slots");
    private static final Key IMPORT_WORK = new Key(Kind.SERVICE, "ae2:import_bus", "work");
    private static final Key EXPORT_WORK = new Key(Kind.SERVICE, "ae2:export_bus", "work");
    private static final Traits HOOKS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("configuration", Direction.READ, Scope.LOCAL), new Port("grid", Direction.BOTH, Scope.NETWORK)),
            Set.of("part", "upgrades", "filter", "endpoint"), Set.of(Effect.MOVE_CURSOR),
            Set.of(Wake.INPUT, Wake.RELINK, Wake.REMOVE, Wake.RELOAD), Set.of(Stop.CONFLICT, Stop.CALLBACK));

    public interface Controller { long auramchronos$generation(); }
    public interface Config {
        long auramchronos$revision();
        long auramchronos$occupied(int limit);
    }
    public interface Part {
        Networks.PartPlan<Plan> auramchronos$plans();
        int auramchronos$capacity();
    }

    public interface Worker {
        boolean auramchronos$eligible();
        void auramchronos$begin(IGrid grid);
        boolean auramchronos$moved();
    }

    public static boolean engineOwnedCall() { return OWNED_CALL.get() > 0; }

    public static void enterOwnedCall() { OWNED_CALL.set(OWNED_CALL.get() + 1); }

    public static void leaveOwnedCall() {
        int depth = OWNED_CALL.get() - 1;
        if (depth <= 0) OWNED_CALL.remove();
        else OWNED_CALL.set(depth);
    }

    public record Plan(Networks.Slots slots, Set<AEKeyType> types) {}

    private record Request(IOBusPart part, Networks.Seat seat, IPartitionList filter, SchedulingMode mode) {}
    private record Selection(int limit, long occupied, Set<AEKeyType> types) {
        Plan compile() { return new Plan(new Networks.Slots(limit, occupied), Set.copyOf(types)); }
    }

    static void register(Machines machines) {
        var family = new Family<>("grid-automation", Selection.class, Plan.class, HOOKS, Selection::compile);
        machines.variants(SCHEMA, java.util.List.of(IMPORT, EXPORT), Machines.Source.ADAPTED, family, new Planner());
        var work = new Family<>("grid-automation-work", Boolean.class, Boolean.class, HOOKS, ready -> ready);
        machines.register(SCHEMA, IMPORT_WORK, Machines.Source.ADAPTED, work,
                Machines.Event.of(ImportBusPart.class, HOOKS, BusPlans::ready, BusPlans::run));
        machines.register(SCHEMA, EXPORT_WORK, Machines.Source.ADAPTED, work,
                Machines.Event.of(ExportBusPart.class, HOOKS, BusPlans::ready, BusPlans::run));
    }

    private static boolean ready(IOBusPart part) { return ((Worker) part).auramchronos$eligible(); }

    private static void run(IOBusPart part, Boolean ready) {
        if (ready) ((Worker) part).auramchronos$begin(part.getMainNode().getNode().getGrid());
    }

    public static TickRateModulation work(IOBusPart part) {
        var worker = (Worker) part;
        if (!worker.auramchronos$eligible()) return null;
        var key = part instanceof ImportBusPart ? IMPORT_WORK : EXPORT_WORK;
        if (!MachineEngine.dispatch(part.getLevel(), key, part)) return null;
        return worker.auramchronos$moved() ? TickRateModulation.FASTER : TickRateModulation.SLOWER;
    }

    public static Plan select(IOBusPart part, IPartitionList filter, SchedulingMode mode) {
        boolean importing = filter != null;
        if (part.getClass() != (importing ? ImportBusPart.class : ExportBusPart.class)) return null;
        var key = importing ? IMPORT : EXPORT;
        var network = MachineEngine.network(part.getLevel(), key);
        if (network == null) return null;
        var node = part.getMainNode().getNode();
        var host = part.getHost();
        var side = part.getSide();
        if (node == null || host == null || side == null || host.getPart(side) != part || host.getBlockEntity().isRemoved()) return null;
        var manager = node.getGrid().getTickManager();
        var config = (Config) part.getConfig();
        var seat = new Networks.Seat(host, side, part, node, manager, importing ? filter : config, network.planSession(),
                ((Controller) manager).auramchronos$generation(), config.auramchronos$revision());
        var plans = ((Part) part).auramchronos$plans();
        var cached = plans.lookup(seat);
        if (cached != null && (importing || mode == SchedulingMode.DEFAULT)) return cached;
        var request = new Request(part, seat, filter, mode);
        if (!MachineEngine.dispatch(part.getLevel(), key, request)) return null;
        return plans.lookup(seat);
    }

    private static final class Planner implements Machines.Event<Request, Selection, Plan> {
        public Class<Request> type() { return Request.class; }
        public Traits hooks() { return HOOKS; }
        public String reject(Request request) {
            if (request.filter != null) return null;
            if (request.mode != SchedulingMode.DEFAULT) return "native-slot-order";
            return request.part.getConfig().size() > Long.SIZE ? "wide-configuration" : null;
        }
        public Selection read(Request request) {
            var part = (Part) request.part;
            if (request.filter != null) {
                var types = new HashSet<AEKeyType>();
                for (var key : request.filter.getItems()) types.add(key.getType());
                return new Selection(0, 0, types);
            }
            int limit = part.auramchronos$capacity();
            return new Selection(limit, ((Config) request.part.getConfig()).auramchronos$occupied(limit), Set.of());
        }
        public void apply(Request request, Plan plan) {
            ((Part) request.part).auramchronos$plans().install(request.seat, plan);
        }
    }
}
