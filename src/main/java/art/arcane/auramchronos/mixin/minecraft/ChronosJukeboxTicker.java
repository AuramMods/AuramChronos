package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.api.Inputs;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.JukeboxBlock;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(JukeboxBlock.class)
abstract class ChronosJukeboxTicker {
    @ModifyArg(method = "getTicker", index = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/JukeboxBlock;createTickerHelper(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityTicker;)Lnet/minecraft/world/level/block/entity/BlockEntityTicker;"))
    private BlockEntityTicker<JukeboxBlockEntity> auramchronos$record(BlockEntityTicker<JukeboxBlockEntity> original,
            @Local(argsOnly = true) Level world) {
        return world.isClientSide ? original : Inputs.adapt(original);
    }
}
