package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.IdleTickers;
import art.arcane.auramchronos.MachineEngine;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(CampfireBlock.class)
abstract class ChronosCampfireTicker {
    @ModifyArg(method = "getTicker", index = 2, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/level/block/CampfireBlock;createTickerHelper(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityTicker;)Lnet/minecraft/world/level/block/entity/BlockEntityTicker;"))
    private BlockEntityTicker<CampfireBlockEntity> auramchronos$cook(BlockEntityTicker<CampfireBlockEntity> original) {
        return MachineEngine.INSTALLED ? MachineEngine.adapt(original) : IdleTickers.cooking(original);
    }

    @ModifyArg(method = "getTicker", index = 2, at = @At(value = "INVOKE", ordinal = 2,
            target = "Lnet/minecraft/world/level/block/CampfireBlock;createTickerHelper(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/block/entity/BlockEntityTicker;)Lnet/minecraft/world/level/block/entity/BlockEntityTicker;"))
    private BlockEntityTicker<CampfireBlockEntity> auramchronos$cool(BlockEntityTicker<CampfireBlockEntity> original) {
        return MachineEngine.INSTALLED ? MachineEngine.adapt(original) : IdleTickers.cooling(original);
    }
}
