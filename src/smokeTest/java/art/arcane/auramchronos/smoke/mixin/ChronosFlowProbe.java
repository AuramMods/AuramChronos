package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosLab;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.shorts.Short2BooleanMap;
import it.unimi.dsi.fastutil.shorts.Short2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FlowingFluid.class)
abstract class ChronosFlowProbe {
    @WrapOperation(method = "getSpread", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FlowingFluid;getSlopeDistance(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;ILnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lit/unimi/dsi/fastutil/shorts/Short2ObjectMap;Lit/unimi/dsi/fastutil/shorts/Short2BooleanMap;)I"))
    private int chronosSmoke$slope(FlowingFluid fluid, LevelReader world, BlockPos start, int depth, Direction back,
                                   BlockState state, BlockPos origin, Short2ObjectMap<?> cells, Short2BooleanMap holes,
                                   Operation<Integer> original) {
        var replay = ChronosLab.flow();
        if (replay == null || (fluid != Fluids.WATER && fluid != Fluids.FLOWING_WATER) || !replay.measuring(world, origin))
            return original.call(fluid, world, start, depth, back, state, origin, cells, holes);
        long begin = System.nanoTime(), owner = replay.ownerCpu();
        int result = original.call(fluid, world, start, depth, back, state, origin, cells, holes);
        replay.record(origin, back, result, System.nanoTime() - begin, replay.ownerCpu() - owner);
        return result;
    }
}
