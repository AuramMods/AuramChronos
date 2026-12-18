package art.arcane.auramchronos;

import art.arcane.auramchronos.mixin.minecraft.ChronosTimings;
import net.minecraft.core.NonNullList;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.server.timings.TimeTracker;

import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

import static art.arcane.auramchronos.Chronos.*;

public final class MachineDispatch {
    public static final boolean ENABLED = Boolean.getBoolean("auramchronos.dispatch");
    public static final boolean SLEEP = ENABLED && Boolean.getBoolean("auramchronos.sleep");

    public interface Order {
        List<TickingBlockEntity> auramchronos$order();
    }

    public interface Source {
        boolean auramchronos$skipBoundTick(Object wrapper);
        void auramchronos$wake();
    }

    public interface Sleeper {
        TickOrder.Wake auramchronos$ticket();
    }

    static final class Slots extends NonNullList<ItemStack> {
        private Object epoch, binding;
        private final TickOrder.Wake wake = new TickOrder.Wake();

        Slots() {
            super(Arrays.asList(ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY), ItemStack.EMPTY);
        }

        void arm(Object session, Object ticker) {
            epoch = session;
            binding = ticker;
        }

        boolean armed(Object session, Object ticker) {
            return epoch == session && binding == ticker;
        }

        @Override public ItemStack set(int index, ItemStack stack) {
            epoch = binding = null;
            wake.inputChanged();
            return super.set(index, stack);
        }
    }

    public static NonNullList<ItemStack> watch(NonNullList<ItemStack> initial) {
        if (initial.getClass() != NonNullList.class || initial.size() != 4) return initial;
        for (int index = 0; index < 4; index++) if (initial.get(index) != ItemStack.EMPTY) return initial;
        return new Slots();
    }

    public static TickOrder.Wake cookingTicket(CampfireBlockEntity fire) {
        return fire.getClass() == CampfireBlockEntity.class && fire.getItems() instanceof Slots slots ? slots.wake : null;
    }

    private static TickOrder.Wake ticket(Object machine) {
        return machine instanceof Sleeper sleeper ? sleeper.auramchronos$ticket() : null;
    }

    public static void wake(Object machine) {
        var wake = ticket(machine);
        if (wake != null) wake.wake(false);
    }

    private static boolean observed(Level world) {
        return world.getProfiler() != InactiveProfiler.INSTANCE
                || ((ChronosTimings) TimeTracker.BLOCK_ENTITY_UPDATE).auramchronos$tracking();
    }

    private static Chronos scheduler(Level world) {
        var runtime = Chronos.current(world, Site.SLEEP);
        return runtime != null && runtime.mode(Site.SLEEP) == Mode.APPLY && runtime.mode(Site.DISPATCH) == Mode.APPLY
                && !observed(world) ? runtime : null;
    }

    public static Iterator<TickingBlockEntity> pass(Level world, TickOrder<TickingBlockEntity> order) {
        var runtime = scheduler(world);
        return order.pass(runtime == null ? null : runtime.sleepCounts, () -> scheduler(world) == runtime);
    }

    public static boolean skip(LevelChunk chunk, BlockEntity machine, BlockEntityTicker<?> ticker, Object wrapper) {
        if (!(ticker instanceof IdleTickers.Guard<?> guard)) return false;
        var world = chunk.getLevel();
        var runtime = Chronos.current(world, Site.DISPATCH);
        if (runtime == null || runtime.mode(guard.site()) != runtime.mode(Site.DISPATCH)
                || machine.getLevel() != world || observed(world)) return false;
        long start = runtime.capturing() ? System.nanoTime() : 0;
        String operation = guard.quietOperation(runtime.idle, machine);
        if (operation == null) return false;
        var pos = machine.getBlockPos();
        var state = chunk.getBlockState(pos);
        if (state != machine.getBlockState() || !machine.getType().isValid(state)) return false;
        boolean apply = runtime.mode(Site.DISPATCH) == Mode.APPLY;
        if (SLEEP && apply && runtime.mode(Site.SLEEP) == Mode.APPLY
                && ((Order) world).auramchronos$order() instanceof TickOrder<?> order) {
            var wake = ticket(machine);
            if (wake != null && order.park(wrapper, runtime.sleepCounts, wake) && start != 0)
                runtime.record(world, pos, machine, Site.SLEEP, start, System.nanoTime(), 1, operation, "QUIET", "parked");
        }
        if (start != 0) runtime.record(world, pos, machine, Site.DISPATCH, start, System.nanoTime(), 1,
                operation, "QUIET", apply ? "dispatch-skipped" : "would-skip");
        return apply;
    }
}
