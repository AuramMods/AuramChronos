package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$RebindableTickingBlockEntityWrapper")
abstract class ChronosDispatch implements MachineEngine.Binding {
    @Shadow private TickingBlockEntity ticker;

    @Override public BlockEntity auramchronos$subject() {
        return ticker instanceof MachineEngine.Binding source ? source.auramchronos$subject() : null;
    }

    @Inject(method = "rebind", at = @At("HEAD"))
    private void auramchronos$rebind(CallbackInfo info) {
        if (MachineEngine.INSTALLED) MachineEngine.change(auramchronos$subject());
    }
}
