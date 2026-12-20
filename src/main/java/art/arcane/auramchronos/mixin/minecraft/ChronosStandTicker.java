package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.IdleTickers;
import art.arcane.auramchronos.MachineEngine;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(BrewingStandBlock.class)
abstract class ChronosStandTicker {
    @ModifyArg(method = "getTicker", index = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/BrewingStandBlock;createTickerHelper(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityTicker;)Lnet/minecraft/world/level/block/entity/BlockEntityTicker;"))
    private BlockEntityTicker<BrewingStandBlockEntity> auramchronos$stand(BlockEntityTicker<BrewingStandBlockEntity> original) {
        return MachineEngine.INSTALLED ? MachineEngine.adapt(original) : IdleTickers.standby(original);
    }
}
