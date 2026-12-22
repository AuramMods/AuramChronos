package art.arcane.auramchronos.api;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Set;
import java.util.function.Function;

import static art.arcane.auramchronos.api.Operations.*;

public final class Networks {
    private Networks() {}
    private static final Traits PROXY = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("remote", Direction.BOTH, Scope.NETWORK)), Set.of("capability", "alias"), Set.of(),
            Set.of(Wake.RELINK, Wake.REMOVE, Wake.INPUT), Set.of(Stop.UNKNOWN, Stop.CONFLICT));
    private static final Family<Target, Target> ALIAS = new Family<>("alias", Target.class, Target.class, PROXY, target -> target);
    public record Target(GlobalPos location) {}

    public static Key aliasKey(String block) { return new Key(Kind.BLOCK, block, "alias"); }
    public static Key serviceKey(String block) { return new Key(Kind.SERVICE, block, "membership"); }

    public record Attachment(Object controller, BlockEntity peer) {}

    public record Slots(int limit, long occupied) {
        public Slots {
            if (limit < 0 || limit > Long.SIZE) throw new IllegalArgumentException("Unsupported slot count");
        }
        public int next(int cursor) {
            return cursor >= limit ? limit : Math.min(limit, Long.numberOfTrailingZeros(occupied & (-1L << cursor)));
        }
    }

    public record Seat(Object host, Object side, Object part, Object node, Object controller, Object configuration,
                       long session, long generation, long revision) {
        public Seat {
            java.util.Objects.requireNonNull(host);
            java.util.Objects.requireNonNull(side);
            java.util.Objects.requireNonNull(part);
            java.util.Objects.requireNonNull(node);
            java.util.Objects.requireNonNull(controller);
            java.util.Objects.requireNonNull(configuration);
        }

        public boolean current(Seat other) {
            return other != null && host == other.host && side == other.side && part == other.part && node == other.node
                    && controller == other.controller && configuration == other.configuration
                    && session == other.session && generation == other.generation
                    && revision == other.revision;
        }
    }

    public static final class PartPlan<Plan> {
        private Seat seat;
        private Plan plan;

        public boolean installed() { return plan != null; }
        public Plan lookup(Seat current) { return seat != null && seat.current(current) ? plan : null; }
        public void install(Seat current, Plan result) {
            java.util.Objects.requireNonNull(current);
            java.util.Objects.requireNonNull(result);
            seat = current;
            plan = result;
        }
        public void invalidate() { seat = null; plan = null; }
    }
    private static final Family<Attachment, Attachment> SERVICE = new Family<>("shared-service", Attachment.class,
            Attachment.class, new Traits(Clock.ELIGIBLE_CALL, Set.of(new Port("manager", Direction.BOTH, Scope.NETWORK)),
            Set.of("membership", "controller"), Set.of(), Set.of(Wake.RELINK, Wake.REMOVE, Wake.INPUT),
            Set.of(Stop.UNKNOWN, Stop.CONFLICT)), attachment -> attachment);

    public static <Live extends BlockEntity> void shared(Machines machines, int schema, String block, Class<Live> type,
                                                        String provider, Function<Live, Attachment> membership) {
        machines.register(schema, serviceKey(block), Machines.Source.TOPOLOGY, SERVICE, new Shared<>(type, provider, membership));
    }

    public record Shared<Live extends BlockEntity>(Class<Live> type, String provider, Function<Live, Attachment> membership)
            implements Machines.Fields<Live, Attachment, Attachment> {
        public Traits hooks() { return SERVICE.minimum(); }
        public Attachment read(Live live) { return membership.apply(live); }
        public Attachment resolve(BlockEntity owner) { return read(type.cast(owner)); }
        public Interval commit(Live live, Attachment action) { throw new UnsupportedOperationException("The service owns its clock"); }
    }

    public static void refresh(BlockEntity owner) { MachineEngine.refresh(owner); }
    public static void detach(BlockEntity owner) {
        var network = MachineEngine.network(owner.getLevel());
        if (network != null) network.detach(owner);
    }
    public static void demand(BlockEntity owner) {
        var network = MachineEngine.network(owner.getLevel());
        if (network != null) network.demand(owner);
    }
    public static void watch(BlockEntity owner, Interval.Handle handle) {
        var network = MachineEngine.network(owner.getLevel());
        if (network != null) network.watch(owner, handle);
    }

    public static <Live extends BlockEntity> void alias(Machines machines, int schema, String id, Class<Live> type,
                                                       Function<Live, GlobalPos> address) {
        machines.register(schema, aliasKey(id), Machines.Source.TOPOLOGY, ALIAS, new Alias<>(type, address));
    }

    public record Alias<Live extends BlockEntity>(Class<Live> type, Function<Live, GlobalPos> address)
            implements Machines.Fields<Live, Target, Target> {
        public Traits hooks() { return PROXY; }
        public Target read(Live live) { return new Target(address.apply(live)); }
        public GlobalPos resolve(BlockEntity owner) { return read(type.cast(owner)).location(); }
        public Interval commit(Live live, Target action) { throw new UnsupportedOperationException("An alias has no clock"); }
    }
}
