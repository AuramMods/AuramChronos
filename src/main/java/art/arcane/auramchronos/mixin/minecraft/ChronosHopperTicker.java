package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.api.Inputs;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(HopperBlock.class)
abstract class ChronosHopperTicker {
    @ModifyArg(method = "getTicker", index = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/HopperBlock;createTickerHelper(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityTicker;)Lnet/minecraft/world/level/block/entity/BlockEntityTicker;"))
    private BlockEntityTicker<HopperBlockEntity> auramchronos$bind(BlockEntityTicker<HopperBlockEntity> ticker) {
        return Inputs.adapt(ticker);
    }
}
