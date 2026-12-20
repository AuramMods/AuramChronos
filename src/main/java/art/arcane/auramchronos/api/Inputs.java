package art.arcane.auramchronos.api;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;

public final class Inputs {
    private Inputs() {}
    public static <Live extends BlockEntity> BlockEntityTicker<Live> adapt(BlockEntityTicker<Live> original) {
        return MachineEngine.INSTALLED ? MachineEngine.adapt(original) : original;
    }
    public static void observe(Object machine) { MachineEngine.observe(machine); }
    public static void change(Object machine) { MachineEngine.change(machine); }
    public static long revision(BlockEntity machine) { return ((MachineEngine.Access) machine).auramchronos$revision(); }
    public static void watch(ItemStack stack, Interval.Handle handle) { MachineEngine.watch(stack, handle); }
    public static void watch(Level world, BlockPos pos, Interval.Handle handle) { MachineEngine.watch(world, pos, handle); }
}
