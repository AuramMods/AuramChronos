package art.arcane.auramchronos.mixin.compat;

import art.arcane.auramchronos.MachineEngine;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "mythicbotany.functionalflora.Exoblaze", remap = false)
abstract class ChronosBrewingSupply {
    @WrapOperation(method = "tickFlower", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
            target = "Lnet/minecraft/world/level/block/entity/BrewingStandBlockEntity;f_58979_:I"), require = 0)
    private void auramchronos$supply(BrewingStandBlockEntity stand, int fuel, Operation<Void> original) {
        MachineEngine.change(stand);
        original.call(stand, fuel);
    }
}
