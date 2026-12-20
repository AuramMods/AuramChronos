package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.MachineEngine;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(DaylightDetectorBlock.class)
abstract class ChronosDetector {
    @ModifyArg(method = "getTicker", index = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/DaylightDetectorBlock;createTickerHelper(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityTicker;)Lnet/minecraft/world/level/block/entity/BlockEntityTicker;"))
    private BlockEntityTicker<DaylightDetectorBlockEntity> auramchronos$clock(BlockEntityTicker<DaylightDetectorBlockEntity> original) {
        if (MachineEngine.INSTALLED) return MachineEngine.adapt(original);
        return MachineDispatch.SLEEP && (Object) this == Blocks.DAYLIGHT_DETECTOR ? new MachineDispatch.Detector(original) : original;
    }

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
        boolean sleep = state.is(Blocks.DAYLIGHT_DETECTOR) && runtime.sleep(detector, time);
        if (!sleep) original.call(world, pos, state, detector);
        long end = System.nanoTime();
        runtime.record(world, pos, detector, Chronos.Site.DETECTOR, start, end, 1,
                runtime.recording() ? Long.toString(time) : null, null, time % 20 == 0 ? "wake" : sleep ? "sleep" : "native");
    }
}
