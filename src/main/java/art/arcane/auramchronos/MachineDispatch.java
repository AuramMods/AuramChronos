package art.arcane.auramchronos;

import art.arcane.auramchronos.mixin.minecraft.ChronosTimings;
import net.minecraft.core.NonNullList;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.server.timings.TimeTracker;

import java.util.Arrays;

import static art.arcane.auramchronos.Chronos.*;

public final class MachineDispatch {
    public static final boolean ENABLED = Boolean.getBoolean("auramchronos.dispatch");

    public interface Source {
        boolean auramchronos$skipBoundTick();
    }

    static final class Slots extends NonNullList<ItemStack> {
        private Object epoch, binding;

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
            return super.set(index, stack);
        }
    }

    public static NonNullList<ItemStack> watch(NonNullList<ItemStack> initial) {
        if (initial.getClass() != NonNullList.class || initial.size() != 4) return initial;
        for (int index = 0; index < 4; index++) if (initial.get(index) != ItemStack.EMPTY) return initial;
        return new Slots();
    }

    public static boolean skip(LevelChunk chunk, BlockEntity machine, BlockEntityTicker<?> ticker) {
        if (!(ticker instanceof IdleTickers.Guard<?> guard)) return false;
        var world = chunk.getLevel();
        var runtime = Chronos.current(world, Site.DISPATCH);
        if (runtime == null || runtime.mode(guard.site()) != runtime.mode(Site.DISPATCH)
                || machine.getLevel() != world || world.getProfiler() != InactiveProfiler.INSTANCE
                || ((ChronosTimings) TimeTracker.BLOCK_ENTITY_UPDATE).auramchronos$tracking()) return false;
        long start = runtime.capturing() ? System.nanoTime() : 0;
        String operation = guard.quietOperation(runtime.idle, machine);
        if (operation == null) return false;
        var pos = machine.getBlockPos();
        var state = chunk.getBlockState(pos);
        if (state != machine.getBlockState() || !machine.getType().isValid(state)) return false;
        boolean apply = runtime.mode(Site.DISPATCH) == Mode.APPLY;
        if (start != 0) runtime.record(world, pos, machine, Site.DISPATCH, start, System.nanoTime(), 1,
                operation, "QUIET", apply ? "dispatch-skipped" : "would-skip");
        return apply;
    }
}
