package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.MachineEngine;
import net.minecraft.world.level.block.entity.BlockEntity;
import art.arcane.auramchronos.TickOrder;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$RebindableTickingBlockEntityWrapper")
abstract class ChronosDispatch implements MachineDispatch.Grouped {
    @Shadow private TickingBlockEntity ticker;

    @Override public BlockEntity auramchronos$subject() {
        return ticker instanceof MachineDispatch.Source source ? source.auramchronos$subject() : null;
    }

    @Override public LevelChunk auramchronos$group(Level world) {
        return ticker instanceof MachineDispatch.Source source ? source.auramchronos$group(world) : null;
    }

    @Override public TickOrder.Member auramchronos$member() {
        return ticker instanceof MachineDispatch.Source source ? source.auramchronos$member() : null;
    }

    @Inject(method = "rebind", at = @At("HEAD"))
    private void auramchronos$rebind(CallbackInfo info) {
        if (MachineEngine.INSTALLED) MachineEngine.change(auramchronos$subject());
        if ((MachineDispatch.SLEEP || MachineDispatch.RUNS) && ticker instanceof MachineDispatch.Source source)
            source.auramchronos$wake();
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/TickingBlockEntity;tick()V"))
    private boolean auramchronos$dispatch(TickingBlockEntity current) {
        return !MachineDispatch.ENABLED || !(current instanceof MachineDispatch.Source source)
                || !source.auramchronos$skipBoundTick(this);
    }
}
