package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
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
    @Unique private Interval.Handle auramchronos$listener;

    @Override public void auramchronos$watch(Interval.Handle handle) {
        if (auramchronos$listener == handle) return;
        if (auramchronos$listener != null) auramchronos$listener.invalidate();
        auramchronos$listener = handle;
        handle.onRelease(() -> auramchronos$listener = null);
    }

    @Inject(method = {"putString", "remove", "putInt", "putLong", "putByte", "putShort", "putDouble", "putFloat",
            "putByteArray", "putIntArray", "putLongArray"}, at = @At("HEAD"))
    private void auramchronos$write(CallbackInfo info) {
        if (auramchronos$listener != null) auramchronos$listener.invalidate();
    }

    @Inject(method = {"put", "merge"}, at = @At("HEAD"))
    private void auramchronos$replace(CallbackInfoReturnable<?> info) {
        if (auramchronos$listener != null) auramchronos$listener.invalidate();
    }
}
