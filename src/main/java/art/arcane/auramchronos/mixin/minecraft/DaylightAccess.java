package art.arcane.auramchronos.mixin.minecraft;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(DaylightDetectorBlock.class)
public interface DaylightAccess {
    @Invoker("updateSignalStrength")
    static void auramchronos$signal(BlockState state, Level world, BlockPos pos) { throw new AssertionError(); }
}
