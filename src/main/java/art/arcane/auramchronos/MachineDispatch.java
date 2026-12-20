package art.arcane.auramchronos;

import art.arcane.auramchronos.mixin.minecraft.ChronosTimings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.server.timings.TimeTracker;

import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

import static art.arcane.auramchronos.Chronos.*;

public final class MachineDispatch {
    public static final boolean ENABLED = !MachineEngine.INSTALLED && Boolean.getBoolean("auramchronos.dispatch");
    public static final boolean SLEEP = ENABLED && Boolean.getBoolean("auramchronos.sleep");
    public static final boolean RANGE = !MachineEngine.INSTALLED && Boolean.getBoolean("auramchronos.range");
    public static final boolean RUNS = RANGE && Boolean.getBoolean("auramchronos.runs");

    public interface Order {
        List<TickingBlockEntity> auramchronos$order();
    }

    public interface Grouped {
        BlockEntity auramchronos$subject();
        LevelChunk auramchronos$group(Level world);
        TickOrder.Member auramchronos$member();
    }

    public interface Source extends Grouped {
        boolean auramchronos$skipBoundTick(Object wrapper);
        void auramchronos$wake();
    }

    public interface Sleeper {
        TickOrder.Wake auramchronos$ticket();
    }

    public static TickOrder.Wake sleeper(boolean clocked) {
        if (!SLEEP) return null;
        return clocked ? TickOrder.Wake.onClock() : new TickOrder.Wake();
    }

    public record Detector(BlockEntityTicker<DaylightDetectorBlockEntity> original)
            implements BlockEntityTicker<DaylightDetectorBlockEntity> {
        @Override public void tick(Level world, BlockPos pos, BlockState state, DaylightDetectorBlockEntity detector) {
            original.tick(world, pos, state, detector);
        }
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
        if (RUNS && machine instanceof TickOrder.Member member) member.auramchronos$join(null);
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
        var runtime = SLEEP ? scheduler(world) : null;
        var grouping = RANGE && world.getClass() == ServerLevel.class ? Chronos.current(world, Site.RANGE) : null;
        TickOrder.Range<TickingBlockEntity> range = grouping == null ? null : new TickOrder.Range<>(
                entry -> group(world, entry),
                () -> Chronos.current(world, Site.RANGE) == grouping && !observed(world),
                grouping.mode(Site.RANGE) == Mode.APPLY, grouping.rangeCounts,
                RUNS ? entry -> entry instanceof Grouped grouped ? grouped.auramchronos$member() : null : null);
        return order.pass(runtime == null ? null : runtime.sleepCounts, () -> scheduler(world) == runtime,
                () -> runtime.clockQuiet(world), range);
    }

    public static void deniedOnNativePass(Level world, TickOrder<TickingBlockEntity> order, TickingBlockEntity entry) {
        if (!observed(world)) order.deniedOnNativePass(world, entry, MachineDispatch::group);
    }

    private static LevelChunk group(Level world, TickingBlockEntity entry) {
        return entry instanceof Grouped grouped ? grouped.auramchronos$group(world) : null;
    }

    public static LevelChunk group(Level world, LevelChunk chunk, BlockEntity machine) {
        var type = machine.getClass();
        if (type != HopperBlockEntity.class && type != FurnaceBlockEntity.class && type != SmokerBlockEntity.class)
            return null;
        if (machine.isRemoved() || machine.getLevel() != world || chunk.getLevel() != world) return null;
        var pos = machine.getBlockPos();
        if (pos.getClass() != BlockPos.class || pos.getX() >> 4 != chunk.getPos().x || pos.getZ() >> 4 != chunk.getPos().z)
            return null;
        var block = machine.getBlockState().getBlock();
        if (type == HopperBlockEntity.class) return block == Blocks.HOPPER ? chunk : null;
        if (type == FurnaceBlockEntity.class) return block == Blocks.FURNACE ? chunk : null;
        return block == Blocks.SMOKER ? chunk : null;
    }

    public static boolean skip(LevelChunk chunk, BlockEntity machine, BlockEntityTicker<?> ticker, Object wrapper) {
        if (SLEEP && ticker instanceof Detector && machine instanceof DaylightDetectorBlockEntity detector)
            return scheduleDetector(chunk, detector, wrapper);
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
        if (SLEEP && apply && runtime.sleepSites().contains(guard.site())
                && ((Order) world).auramchronos$order() instanceof TickOrder<?> order) {
            var wake = ticket(machine);
            if (wake != null && order.park(wrapper, runtime.sleepCounts, wake) && start != 0)
                runtime.recordPark(world, pos, machine, wake, start, operation, "QUIET");
        }
        if (start != 0) runtime.record(world, pos, machine, Site.DISPATCH, start, System.nanoTime(), 1,
                operation, "QUIET", apply ? "dispatch-skipped" : "would-skip");
        return apply;
    }

    private static boolean scheduleDetector(LevelChunk chunk, DaylightDetectorBlockEntity detector, Object wrapper) {
        var world = chunk.getLevel();
        var runtime = scheduler(world);
        if (runtime == null || !runtime.sleepSites().contains(Site.DETECTOR)) return false;
        long start = runtime.capturing() ? System.nanoTime() : 0;
        if (detector.getLevel() != world || detector.getType() != BlockEntityType.DAYLIGHT_DETECTOR
                || !runtime.sleep(detector, world.getGameTime())) return false;
        var pos = detector.getBlockPos();
        var state = detector.getBlockState();
        if (!state.is(Blocks.DAYLIGHT_DETECTOR) || state != chunk.getBlockState(pos) || !detector.getType().isValid(state)
                || !(((Order) world).auramchronos$order() instanceof TickOrder<?> order)) return false;
        var wake = ticket(detector);
        if (wake == null || !order.park(wrapper, runtime.sleepCounts, wake)) return false;
        if (start != 0) runtime.recordPark(world, pos, detector, wake, start, "cadence", "GAME_TIME_AT_CALL");
        return true;
    }
}
