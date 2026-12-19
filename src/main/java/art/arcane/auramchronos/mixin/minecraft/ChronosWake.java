package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineDispatch;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntity.class)
abstract class ChronosWake {
    @Inject(method = {"setLevel", "setBlockState", "setRemoved", "clearRemoved"}, at = @At("HEAD"))
    private void auramchronos$changed(CallbackInfo info) {
        if (MachineDispatch.SLEEP || MachineDispatch.RUNS) MachineDispatch.wake(this);
    }

    @Inject(method = "onChunkUnloaded", at = @At("HEAD"), remap = false)
    private void auramchronos$unload(CallbackInfo info) {
        if (MachineDispatch.SLEEP || MachineDispatch.RUNS) MachineDispatch.wake(this);
    }
}
