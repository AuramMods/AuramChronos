package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SpawnerBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class ChronosSpawnerSignal {
    @Inject(method = "neighborChanged", at = @At("HEAD"))
    private void auramchronos$signal(Level world, BlockPos pos, Block source, BlockPos from, boolean moving, CallbackInfo info) {
        if (MachineEngine.INSTALLED && !world.isClientSide && ((BlockState) (Object) this).getBlock() instanceof SpawnerBlock)
            MachineEngine.edited(world, pos);
    }
}
