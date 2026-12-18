package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.IdleTickers;
import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.TickOrder;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ShulkerBoxBlockEntity.class)
abstract class ChronosShulker implements IdleTickers.Lid, MachineDispatch.Sleeper {
    @Shadow private ShulkerBoxBlockEntity.AnimationStatus animationStatus;
    @Shadow private float progressOld;
    @Shadow private float progress;
    @Unique private final TickOrder.Wake auramchronos$lid = MachineDispatch.SLEEP ? new TickOrder.Wake() : null;

    @Override public IdleTickers.State auramchronos$lidState() {
        return IdleTickers.lid(animationStatus, progressOld, progress);
    }

    @Override public TickOrder.Wake auramchronos$ticket() { return auramchronos$lid; }

    @Inject(method = "triggerEvent", at = @At("HEAD"))
    private void auramchronos$openCount(int event, int value, CallbackInfoReturnable<Boolean> info) {
        if (auramchronos$lid != null && event == ShulkerBoxBlockEntity.EVENT_SET_OPEN_COUNT)
            auramchronos$lid.inputChanged();
    }
}
