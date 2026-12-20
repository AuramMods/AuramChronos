package art.arcane.auramchronos.api;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.fluids.FluidStack;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class Inputs {
    private Inputs() {}
    public static <Live extends BlockEntity> BlockEntityTicker<Live> adapt(BlockEntityTicker<Live> original) {
        return MachineEngine.INSTALLED ? MachineEngine.adapt(original) : original;
    }
    public static void observe(Object machine) { MachineEngine.observe(machine); }
    public static boolean dispatch(Level world, Operations.Key key, Object input) { return MachineEngine.dispatch(world, key, input); }
    public static void change(Object machine) { MachineEngine.change(machine); }
    public static long revision(BlockEntity machine) { return ((MachineEngine.Access) machine).auramchronos$revision(); }
    public static void watch(ItemStack stack, Interval.Handle handle) { MachineEngine.watch(stack, handle); }
    public static void watch(FluidStack stack, Interval.Handle handle) {
        if (stack == FluidStack.EMPTY) return;
        ((MachineEngine.Input) stack).auramchronos$watch(handle);
        if (stack.getTag() instanceof MachineEngine.Input tag) tag.auramchronos$watch(handle);
    }
    public static void watch(BlockEntity machine, Interval.Handle handle) { ((MachineEngine.Input) machine).auramchronos$watch(handle); }
    public static void watch(Level world, BlockPos pos, Interval.Handle handle) { MachineEngine.watch(world, pos, handle); }
    public static void watchArea(Level world, AABB bounds, Class<?> kind, Interval.Handle handle) {
        MachineEngine.watchArea(world, bounds, kind, handle);
    }
    public static void watchPosition(Entity entity, Interval.Handle handle) {
        ((PositionSource) entity).auramchronos$watchPosition(handle);
    }

    public interface PositionSource {
        void auramchronos$watchPosition(Interval.Handle handle);
        void auramchronos$positionChanged();
    }

    public static final class Changes {
        private final Set<Interval.Handle> subscribers = new LinkedHashSet<>();

        public void watch(Interval.Handle handle) {
            if (subscribers.add(handle)) handle.onRelease(() -> subscribers.remove(handle));
        }

        public void publish() {
            if (!subscribers.isEmpty()) List.copyOf(subscribers).forEach(Interval.Handle::invalidate);
        }
    }
}
