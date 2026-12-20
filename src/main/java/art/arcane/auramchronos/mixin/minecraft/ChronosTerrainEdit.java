package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.MachineEngine;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
abstract class ChronosTerrainEdit {
    @Shadow public abstract Level getLevel();

    @ModifyExpressionValue(method = "updateBlockEntityTicker", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getTicker(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/entity/BlockEntityType;)Lnet/minecraft/world/level/block/entity/BlockEntityTicker;"))
    private <Live extends BlockEntity> BlockEntityTicker<Live> auramchronos$bind(BlockEntityTicker<Live> ticker, Live machine) {
        return MachineEngine.bind(getLevel(), machine, ticker);
    }

    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void auramchronos$edited(BlockPos pos, BlockState state, boolean moving, CallbackInfoReturnable<BlockState> callback) {
        if (callback.getReturnValue() == null) return;
        if (MachineEngine.INSTALLED) MachineEngine.edited(getLevel(), pos);
        var runtime = Chronos.current(getLevel(), Chronos.Site.GROUND);
        if (runtime != null) runtime.terrainEdit(getLevel(), pos);
    }
}
