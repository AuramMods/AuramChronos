package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Interval;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.nbt.CompoundTag;

@Mixin(BlockEntity.class)
abstract class ChronosWake implements MachineEngine.Access {
    @Unique private Interval.Handle auramchronos$handle;
    @Unique private long auramchronos$revision;

    @Override public Interval.Handle auramchronos$interval() { return auramchronos$handle; }
    @Override public void auramchronos$interval(Interval.Handle handle) { auramchronos$handle = handle; }
    @Override public long auramchronos$revision() { return auramchronos$revision; }
    @Override public void auramchronos$edited() { auramchronos$revision++; }

    @Inject(method = "saveWithoutMetadata", at = @At("HEAD"))
    private void auramchronos$snapshot(CallbackInfoReturnable<CompoundTag> info) { MachineEngine.observe(this); }

    @Inject(method = {"load", "setLevel", "setBlockState", "setRemoved", "clearRemoved", "setChanged()V"}, at = @At("HEAD"))
    private void auramchronos$changed(CallbackInfo info) {
        if (MachineEngine.INSTALLED) MachineEngine.change(this);
        if (MachineDispatch.SLEEP || MachineDispatch.RUNS) MachineDispatch.wake(this);
    }

    @Inject(method = "onChunkUnloaded", at = @At("HEAD"), remap = false)
    private void auramchronos$unload(CallbackInfo info) {
        if (MachineEngine.INSTALLED) MachineEngine.change(this);
        if (MachineDispatch.SLEEP || MachineDispatch.RUNS) MachineDispatch.wake(this);
    }
}
