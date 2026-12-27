package art.arcane.auramchronos.patch.dreamtinker;

import art.arcane.auramchronos.mods.Dreamtinker;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "org.dreamtinker.dreamtinker.tools.modifiers.events.GeneralShortEvents", remap = false)
abstract class GoldenFaces {
    @WrapMethod(method = "findBestRevealedTarget", remap = false)
    private static LivingEntity auramchronos$face(Mob mob, Operation<LivingEntity> original) {
        return Dreamtinker.find(mob, () -> original.call(mob));
    }
}
