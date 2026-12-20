package art.arcane.auramchronos.mixin.compat;

import art.arcane.auramchronos.MachineEngine;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "snownee.jade.addon.vanilla.BrewingStandProvider", remap = false)
abstract class ChronosBrewingDisplay {
    @WrapOperation(method = "appendServerData", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/level/block/entity/BrewingStandBlockEntity;f_58976_:I"), require = 0)
    private int auramchronos$read(BrewingStandBlockEntity stand, Operation<Integer> original) {
        MachineEngine.observe(stand);
        return original.call(stand);
    }
}
