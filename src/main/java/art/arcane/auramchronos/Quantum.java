package art.arcane.auramchronos;

import appeng.api.networking.IGridNode;
import appeng.blockentity.misc.ChargerBlockEntity;
import appeng.blockentity.qnb.QuantumBridgeBlockEntity;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.api.Networks;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Quantum implements Machines.Fields<QuantumBridgeBlockEntity, Boolean, Boolean> {
    private static final String PROVIDER = "ae2:tick_manager";
    private static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL, Set.of(new Port("grid", Direction.BOTH, Scope.NETWORK)),
            Set.of("grid-state", "cluster", "packets"), Set.of(Effect.SIGNAL, Effect.EVENT),
            Set.of(Wake.INPUT, Wake.RELINK, Wake.REMOVE), Set.of(Stop.CALLBACK, Stop.CONFLICT));
    private static final Key CHARGE = new Key(Kind.SERVICE, "ae2:charger", "charge");

    public interface State {
        boolean auramchronos$pending();
        void auramchronos$clear();
    }

    public interface Charger { void auramchronos$charge(int elapsed); }

    static void register(Machines machines) {
        BusPlans.register(machines);
        var bridge = new Family<>("quantum", Boolean.class, Boolean.class, TRAITS, pending -> pending);
        for (var id : new String[]{"ae2:quantum_link", "ae2:quantum_ring"}) {
            machines.register(SCHEMA, Machines.block(id), Machines.Source.ADAPTED, bridge, new Quantum());
            Networks.shared(machines, SCHEMA, id, QuantumBridgeBlockEntity.class, PROVIDER, Quantum::attachment);
        }
        Networks.shared(machines, SCHEMA, "ae2:charger", ChargerBlockEntity.class, PROVIDER,
                charger -> membership(charger.getMainNode().getNode(), null));
        machines.register(SCHEMA, CHARGE, Machines.Source.ADAPTED,
                new Family<>("grid-charge", Request.class, Boolean.class, Charging.HOOKS,
                        request -> request.working || request.occupied || request.charge < 1599), new Charging());
    }

    private static Networks.Attachment membership(IGridNode node, BlockEntity peer) {
        return node == null ? null : new Networks.Attachment(node.getGrid().getTickManager(), peer);
    }

    private static Networks.Attachment attachment(QuantumBridgeBlockEntity owner) {
        var node = owner.getMainNode().getNode();
        var cluster = owner.getCluster();
        if (node != null && cluster != null && !cluster.isDestroyed() && cluster.getCenter() == owner) {
            for (var connection : node.getConnections()) {
                if (connection.isInWorld()) continue;
                var other = connection.getOtherSide(node);
                if (other.getOwner() instanceof QuantumBridgeBlockEntity peer && !peer.isRemoved() && peer.getCluster() != null
                        && peer.getCluster().getCenter() == peer && !peer.getCluster().isDestroyed()) return membership(node, peer);
            }
        }
        return membership(node, null);
    }

    public static BlockEntity actor(IGridNode node) {
        var owner = node.getOwner();
        return owner instanceof QuantumBridgeBlockEntity || owner instanceof ChargerBlockEntity ? (BlockEntity) owner : null;
    }

    @Override public Class<QuantumBridgeBlockEntity> type() { return QuantumBridgeBlockEntity.class; }
    @Override public Traits hooks() { return TRAITS; }
    @Override public Boolean read(QuantumBridgeBlockEntity owner) { return ((State) owner).auramchronos$pending(); }
    @Override public Interval commit(QuantumBridgeBlockEntity owner, Boolean pending) {
        if (pending) {
            ((State) owner).auramchronos$clear();
            var cluster = owner.getCluster();
            if (cluster != null) cluster.updateStatus(true);
            owner.markForUpdate();
            owner.neighborUpdate(owner.getBlockPos());
        }
        Networks.refresh(owner);
        return read(owner) ? Interval.Rest.NEXT_TURN : Interval.Rest.UNTIL_INPUT;
    }
    @Override public void subscribe(QuantumBridgeBlockEntity owner, Interval.Handle handle) { Networks.watch(owner, handle); }

    private record Request(boolean working, boolean occupied, double charge) {}
    private record Slot(ChargerBlockEntity owner, int elapsed) {}

    public static boolean charge(ChargerBlockEntity owner, int elapsed) {
        return MachineEngine.dispatch(owner.getLevel(), CHARGE, new Slot(owner, elapsed));
    }

    private static final class Charging implements Machines.Event<Slot, Request, Boolean> {
        static final Traits HOOKS = TRAITS.plus(new Traits(Clock.ELIGIBLE_CALL, Set.of(), Set.of("inventory", "stored-power"),
                Set.of(Effect.INVENTORY, Effect.RNG), Set.of(Wake.DEADLINE), Set.of(Stop.RNG)));
        public Class<Slot> type() { return Slot.class; }
        public Traits hooks() { return HOOKS; }
        public Request read(Slot slot) {
            var owner = slot.owner;
            Networks.refresh(owner);
            return new Request(owner.isWorking(), !owner.getInternalInventory().getStackInSlot(0).isEmpty(), owner.getInternalCurrentPower());
        }
        public void apply(Slot slot, Boolean required) {
            if (required) ((Charger) slot.owner).auramchronos$charge(slot.elapsed);
        }
    }
}
