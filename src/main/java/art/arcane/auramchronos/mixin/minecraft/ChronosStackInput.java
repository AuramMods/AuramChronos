package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Interval;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemStack.class)
abstract class ChronosStackInput implements MachineEngine.Input {
    @Unique private Interval.Handle auramchronos$listener;

    @Override public void auramchronos$watch(Interval.Handle handle) {
        if (auramchronos$listener == handle) return;
        if (auramchronos$listener != null) auramchronos$listener.invalidate();
        auramchronos$listener = handle;
        handle.onRelease(() -> auramchronos$listener = null);
    }

    @Inject(method = {"setCount", "setTag"}, at = @At("HEAD"))
    private void auramchronos$write(CallbackInfo info) {
        if (auramchronos$listener != null) auramchronos$listener.invalidate();
    }
}
