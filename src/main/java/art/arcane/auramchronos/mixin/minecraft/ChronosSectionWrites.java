package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.api.Inputs;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunkSection.class)
abstract class ChronosSectionWrites implements Inputs.SectionSource {
    @Unique private long auramchronos$writes;
    public long auramchronos$writes() { return auramchronos$writes; }

    @Inject(method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("RETURN"))
    private void auramchronos$write(CallbackInfoReturnable<BlockState> info) { auramchronos$writes++; }

    @Inject(method = "read", at = @At("RETURN"))
    private void auramchronos$replace(CallbackInfo info) { auramchronos$writes++; }
}
