package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineDispatch;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$RebindableTickingBlockEntityWrapper")
abstract class ChronosDispatch {
    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/TickingBlockEntity;tick()V"))
    private boolean auramchronos$dispatch(TickingBlockEntity current) {
        return !MachineDispatch.ENABLED || !(current instanceof MachineDispatch.Source source)
                || !source.auramchronos$skipBoundTick();
    }
}
