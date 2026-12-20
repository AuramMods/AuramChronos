package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.api.Inputs;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(AbstractFurnaceBlock.class)
abstract class ChronosFurnaceTicker {
    @ModifyArg(method = "createFurnaceTicker", index = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/AbstractFurnaceBlock;createTickerHelper(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityTicker;)Lnet/minecraft/world/level/block/entity/BlockEntityTicker;"))
    private static BlockEntityTicker<AbstractFurnaceBlockEntity> auramchronos$bind(BlockEntityTicker<AbstractFurnaceBlockEntity> ticker) {
        return Inputs.adapt(ticker);
    }
}
