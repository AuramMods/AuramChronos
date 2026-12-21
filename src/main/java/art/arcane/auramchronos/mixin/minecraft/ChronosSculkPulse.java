package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.SculkPulses;
import art.arcane.auramchronos.api.Inputs;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.SculkCatalystBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

@Mixin({SculkSensorBlock.class, SculkCatalystBlock.class, SculkShriekerBlock.class})
abstract class ChronosSculkPulse {
    @WrapMethod(method = "tick")
    private void auramchronos$pulse(BlockState state, ServerLevel world, BlockPos pos, RandomSource random, Operation<Void> original) {
        if (!MachineEngine.INSTALLED || state.getBlock() != (Object) this || !Inputs.dispatch(world,
                SculkPulses.key(state.getBlock()), new SculkPulses.Pulse(world, pos, state))) original.call(state, world, pos, random);
    }
}
