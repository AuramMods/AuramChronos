package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(DaylightDetectorBlock.class)
abstract class ChronosDetector {
    @WrapMethod(method = "tickEntity")
    private static void auramchronos$trace(Level world, BlockPos pos, BlockState state, DaylightDetectorBlockEntity detector,
                                    Operation<Void> original) {
        var runtime = Chronos.current(world, Chronos.Site.DETECTOR);
        if (runtime == null) {
            original.call(world, pos, state, detector);
            return;
        }
        long time = world.getGameTime();
        long start = System.nanoTime();
        boolean sleep = state.is(net.minecraft.world.level.block.Blocks.DAYLIGHT_DETECTOR) && runtime.sleep(detector, time);
        if (!sleep) original.call(world, pos, state, detector);
        long end = System.nanoTime();
        runtime.record(world, pos, detector, Chronos.Site.DETECTOR, start, end, 1,
                runtime.recording() ? Long.toString(time) : null, null, time % 20 == 0 ? "wake" : sleep ? "sleep" : "native");
    }
}
