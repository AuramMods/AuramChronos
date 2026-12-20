package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.VanillaHopperItemHandler;
import net.minecraftforge.items.wrapper.InvWrapper;
import net.minecraftforge.items.wrapper.SidedInvWrapper;

import java.util.List;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Transfers implements Machines.Fields<HopperBlockEntity, Transfers.State, Transfers.Action> {
    public record State(int remaining, boolean enabled, long time) {}
    public record Action(int remaining, long time, boolean attempt) {}

    public interface Fields {
        int auramchronos$remaining();
        void auramchronos$time(long time);
        void auramchronos$remaining(int turns);
        boolean auramchronos$emptyAfterTransfer();
    }

    public interface Inventory {
        List<ItemStack> auramchronos$slots();
    }

    private static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL, Set.of(
            new Port("inventory", Direction.BOTH, Scope.LOCAL),
            new Port("above", Direction.READ, Scope.NEIGHBOR),
            new Port("facing", Direction.WRITE, Scope.NEIGHBOR)),
            Set.of("sided-automation", "last-transfer", "save", "redstone", "entity-contact"),
            Set.of(Effect.WRITE_COUNTER, Effect.INVENTORY, Effect.EVENT, Effect.SIGNAL, Effect.RNG),
            Set.of(Wake.DEADLINE, Wake.INPUT, Wake.OUTPUT, Wake.REMOVE, Wake.MOVE), Set.of(Stop.CALLBACK, Stop.UNKNOWN, Stop.RNG));

    static void register(Machines machines) {
        machines.register(SCHEMA, Machines.block("minecraft:hopper"), Machines.Source.ADAPTED,
                new Family<>("transfer", State.class, Action.class, TRAITS, Transfers::step), new Transfers());
    }

    static Action step(State state) {
        int remaining = Math.max(0, state.remaining - 1);
        return new Action(remaining, state.time, state.enabled && remaining == 0);
    }

    @Override public Class<HopperBlockEntity> type() { return HopperBlockEntity.class; }
    @Override public Traits hooks() { return TRAITS; }
    @Override public State read(HopperBlockEntity live) {
        return new State(((Fields) live).auramchronos$remaining(), live.getBlockState().getValue(HopperBlock.ENABLED),
                live.getLevel().getGameTime());
    }

    @Override public Interval commit(HopperBlockEntity live, Action action) {
        var fields = (Fields) live;
        fields.auramchronos$remaining(action.remaining);
        fields.auramchronos$time(action.time);
        boolean emptyPickup = action.attempt && fields.auramchronos$emptyAfterTransfer();
        int remaining = fields.auramchronos$remaining();
        if (remaining > 1) return new Interval.Running(remaining,
                turns -> fields.auramchronos$remaining(fields.auramchronos$remaining() - turns), fields::auramchronos$time);
        if (remaining != 0 || live.isRemoved()) return Interval.Rest.NEXT_TURN;
        if (!live.getBlockState().getValue(HopperBlock.ENABLED) || blocked(live, emptyPickup, null))
            return new Interval.Waiting(fields::auramchronos$time);
        return Interval.Rest.NEXT_TURN;
    }

    @Override public void subscribe(HopperBlockEntity live, Interval.Handle handle) {
        if (((Fields) live).auramchronos$remaining() == 0 && live.getBlockState().getValue(HopperBlock.ENABLED)
                && !blocked(live, true, handle)) handle.invalidate();
    }

    private static boolean blocked(HopperBlockEntity live, boolean emptyPickup, Interval.Handle handle) {
        var slots = ((Inventory) live).auramchronos$slots();
        if (slots == null) return false;
        if (handle != null) slots.forEach(stack -> Inputs.watch(stack, handle));
        if (!slots.stream().allMatch(ItemStack::isEmpty)) {
            var facing = live.getBlockState().getValue(HopperBlock.FACING);
            if (!closed(live, live.getBlockPos().relative(facing), facing.getOpposite(), false, handle)) return false;
        }
        if (slots.stream().allMatch(stack -> !stack.isEmpty() && stack.getCount() == stack.getMaxStackSize())) return true;
        var above = live.getBlockPos().above();
        var world = live.getLevel();
        if (!emptyPickup || live.getSuckShape() != Hopper.SUCK || !world.getBlockState(above).is(Blocks.AIR))
            return closed(live, above, net.minecraft.core.Direction.DOWN, true, handle);
        if (handle != null) {
            Inputs.watch(world, above, handle);
            Inputs.watchArea(world, new AABB(above), Container.class, handle);
            Inputs.watchArea(world, Hopper.SUCK.bounds().move(live.getBlockPos()), ItemEntity.class, handle);
        }
        return true;
    }

    private static boolean closed(HopperBlockEntity live, BlockPos pos, net.minecraft.core.Direction side, boolean source, Interval.Handle handle) {
        var world = live.getLevel();
        if (!world.hasChunkAt(pos)) return false;
        var face = world.getBlockEntity(pos);
        if (face == null || face.isRemoved()) return false;
        var route = MachineEngine.route(face);
        var neighbor = route.provider();
        if (neighbor == null) return false;
        Class<?> handler;
        List<ItemStack> slots;
        if (source && neighbor instanceof AbstractFurnaceBlockEntity oven && (neighbor.getClass() == FurnaceBlockEntity.class
                || neighbor.getClass() == SmokerBlockEntity.class || neighbor.getClass() == BlastFurnaceBlockEntity.class)) {
            handler = SidedInvWrapper.class;
            slots = List.of(oven.getItem(1), oven.getItem(2));
        } else if (neighbor instanceof Inventory inventory) {
            if (neighbor.getClass() == HopperBlockEntity.class) handler = VanillaHopperItemHandler.class;
            else if (neighbor.getClass() == BarrelBlockEntity.class) handler = InvWrapper.class;
            else return false;
            slots = inventory.auramchronos$slots();
        } else return false;
        if (slots == null) return false;
        var capability = neighbor.getCapability(ForgeCapabilities.ITEM_HANDLER, side).orElse(null);
        if (capability == null || capability.getClass() != handler
                || face != neighbor && face.getCapability(ForgeCapabilities.ITEM_HANDLER, side).orElse(null) != capability) return false;
        for (var stack : slots) {
            if (source ? !stack.isEmpty() : stack.isEmpty() || stack.getCount() != 64 || stack.getMaxStackSize() != 64) return false;
        }
        if (handle != null) {
            var network = MachineEngine.network(world);
            if (network == null || !network.waitFor(live, route, source ? Direction.READ : Direction.WRITE, handle, slots)) return false;
        }
        return true;
    }
}
