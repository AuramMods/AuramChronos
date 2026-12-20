package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemStack.class)
abstract class ChronosStackInput implements MachineEngine.Input {
    @Unique private Inputs.Changes auramchronos$changes;

    @Override public void auramchronos$watch(Interval.Handle handle) {
        if (auramchronos$changes == null) auramchronos$changes = new Inputs.Changes();
        auramchronos$changes.watch(handle);
    }

    @Inject(method = {"setCount", "setTag"}, at = @At("HEAD"))
    private void auramchronos$write(CallbackInfo info) {
        if (auramchronos$changes != null) auramchronos$changes.publish();
    }
}
