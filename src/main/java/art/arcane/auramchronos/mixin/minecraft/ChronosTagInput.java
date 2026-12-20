package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CompoundTag.class)
abstract class ChronosTagInput implements MachineEngine.Input {
    @Unique private Inputs.Changes auramchronos$changes;

    @Override public void auramchronos$watch(Interval.Handle handle) {
        if (auramchronos$changes == null) auramchronos$changes = new Inputs.Changes();
        auramchronos$changes.watch(handle);
    }

    @Inject(method = {"putString", "remove", "putInt", "putLong", "putByte", "putShort", "putDouble", "putFloat",
            "putByteArray", "putIntArray", "putLongArray"}, at = @At("HEAD"))
    private void auramchronos$write(CallbackInfo info) {
        if (auramchronos$changes != null) auramchronos$changes.publish();
    }

    @Inject(method = {"put", "merge"}, at = @At("HEAD"))
    private void auramchronos$replace(CallbackInfoReturnable<?> info) {
        if (auramchronos$changes != null) auramchronos$changes.publish();
    }
}
