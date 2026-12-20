package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.IdleTickers;
import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.MachineEngine;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ShulkerBoxBlock.class)
abstract class ChronosShulkerTicker {
    @ModifyArg(method = "getTicker", index = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/ShulkerBoxBlock;createTickerHelper(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityTicker;)Lnet/minecraft/world/level/block/entity/BlockEntityTicker;"))
    private BlockEntityTicker<ShulkerBoxBlockEntity> auramchronos$lid(BlockEntityTicker<ShulkerBoxBlockEntity> original,
            @Local(argsOnly = true) Level world) {
        if (MachineEngine.INSTALLED && !world.isClientSide) return MachineEngine.adapt(original);
        return MachineDispatch.ENABLED && (Object) this == Blocks.SHULKER_BOX && !world.isClientSide
                ? IdleTickers.lid(original) : original;
    }
}
